import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/**
 * Một khóa nóng hết hạn: bao nhiêu request rơi xuống database cùng lúc?
 * Cần container "a" đang chạy (docker compose up -d a). Chạy: java Stampede.java
 */
public class Stampede {
    static final int READERS = 200, LOAD_MS = 200, TTL_MS = 1000, RUN_MS = 6000;
    static final AtomicInteger dbCalls = new AtomicInteger(), dbNow = new AtomicInteger(), dbPeak = new AtomicInteger();

    /** Client RESP2 tối thiểu, mỗi luồng một kết nối. Chỉ để học, không dùng cho production. */
    static final class Redis implements AutoCloseable {
        final Socket s; final InputStream in; final OutputStream out;
        Redis() throws IOException {
            s = new Socket("127.0.0.1", 16379); s.setTcpNoDelay(true);
            in = new BufferedInputStream(s.getInputStream()); out = s.getOutputStream();
        }
        String cmd(Object... a) throws IOException {
            var b = new ByteArrayOutputStream(); b.writeBytes(("*" + a.length + "\r\n").getBytes());
            for (var x : a) { var v = x.toString().getBytes(StandardCharsets.UTF_8);
                b.writeBytes(("$" + v.length + "\r\n").getBytes()); b.writeBytes(v); b.writeBytes("\r\n".getBytes()); }
            out.write(b.toByteArray()); out.flush();
            String l = line();
            if (l.charAt(0) == '-') throw new IOException(l);
            if (l.charAt(0) != '$') return l.substring(1);
            int n = Integer.parseInt(l.substring(1)); if (n < 0) return null;
            var v = new String(in.readNBytes(n), StandardCharsets.UTF_8); in.readNBytes(2); return v;
        }
        String line() throws IOException {
            var sb = new StringBuilder(); int c;
            while ((c = in.read()) != '\r') { if (c < 0) throw new EOFException(); sb.append((char) c); }
            in.read(); return sb.toString();
        }
        public void close() throws IOException { s.close(); }
    }

    static String loadFromDb() throws InterruptedException {
        dbCalls.incrementAndGet(); dbPeak.accumulateAndGet(dbNow.incrementAndGet(), Math::max);
        try { Thread.sleep(LOAD_MS); return "v" + System.currentTimeMillis(); } finally { dbNow.decrementAndGet(); }
    }

    interface Reader { void read(Redis r) throws Exception; }

    /** Cache-aside thường. */
    static void naive(Redis r) throws Exception {
        if (r.cmd("GET", "hot") == null) r.cmd("SET", "hot", loadFromDb(), "PX", TTL_MS);
    }

    /** Chỉ một người nạp, người khác chờ rồi đọc lại. */
    static void singleFlight(Redis r) throws Exception {
        while (r.cmd("GET", "hot") == null) {
            var token = UUID.randomUUID().toString();
            if (r.cmd("SET", "hot:lock", token, "NX", "PX", 3000) != null) {
                try { if (r.cmd("GET", "hot") == null) r.cmd("SET", "hot", loadFromDb(), "PX", TTL_MS); }
                finally { r.cmd("DELEX", "hot:lock", "IFEQ", token); }
                return;
            }
            Thread.sleep(20);
        }
    }

    /** Hết hạn mềm: dữ liệu cũ vẫn trả được, một người đi làm mới. */
    static void softTtl(Redis r) throws Exception {
        String v = r.cmd("GET", "hot");
        if (v == null) { singleFlight(r); return; }
        long left = Long.parseLong(r.cmd("PTTL", "hot"));
        if (left < 9000 && r.cmd("SET", "hot:lock", "1", "NX", "PX", 3000) != null) {   // cũ hơn 1 giây
            Thread.startVirtualThread(() -> {
                try (var c = new Redis()) { c.cmd("SET", "hot", loadFromDb(), "PX", 10_000); c.cmd("DEL", "hot:lock"); }
                catch (Exception e) { throw new IllegalStateException(e); }
            });
        }
    }

    static void run(String name, int ttl, Reader reader) throws Exception {
        try (var r = new Redis()) { r.cmd("DEL", "hot"); r.cmd("DEL", "hot:lock"); r.cmd("SET", "hot", "v0", "PX", ttl); }
        dbCalls.set(0); dbPeak.set(0);
        var lat = new ConcurrentLinkedQueue<Long>();
        long end = System.nanoTime() + RUN_MS * 1_000_000L;
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < READERS; i++) pool.submit(() -> {
                try (var r = new Redis()) {
                    while (System.nanoTime() < end) {
                        long t = System.nanoTime(); reader.read(r); lat.add(System.nanoTime() - t);
                        Thread.sleep(10);
                    }
                }
                return null;
            });
        }
        var s = lat.stream().mapToLong(Long::longValue).sorted().toArray();
        System.out.printf("%-34s gọi DB %5d lần, cùng lúc nhiều nhất %4d, p99 %6.1f ms, lâu nhất %6.1f ms%n",
                name, dbCalls.get(), dbPeak.get(), s[(int) (s.length * 0.99)] / 1e6, s[s.length - 1] / 1e6);
    }

    public static void main(String[] a) throws Exception {
        System.out.printf("%d luồng đọc một khóa, nạp từ DB mất %d ms, chạy %d giây%n", READERS, LOAD_MS, RUN_MS / 1000);
        run("1. cache-aside thường", TTL_MS, Stampede::naive);
        run("2. một người nạp, còn lại chờ", TTL_MS, Stampede::singleFlight);
        run("3. trả bản cũ, làm mới ở nền", 10_000, Stampede::softTtl);
    }
}
