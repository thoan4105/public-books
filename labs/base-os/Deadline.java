import java.io.*;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.concurrent.*;

/** Server nhỏ giọt 1 byte mỗi 400 ms, tổng 6 giây. Timeout nào cắt được? */
public class Deadline {
    static final int BYTES = 15, GAP_MS = 400;

    static void serve(Socket s) {
        try (s) {
            s.getInputStream().read(new byte[4096]);
            OutputStream o = s.getOutputStream();
            o.write(("HTTP/1.1 200 OK\r\nContent-Length: " + BYTES + "\r\n\r\n").getBytes()); o.flush();
            for (int i = 0; i < BYTES; i++) { Thread.sleep(GAP_MS); o.write('x'); o.flush(); }
        } catch (Exception e) { /* client bỏ đi */ }
    }

    static void time(String name, Callable<?> c) {
        long t0 = System.nanoTime(); String r;
        try { r = "nhận đủ " + c.call() + " byte"; } catch (Exception e) { r = "bị cắt: " + e.getClass().getSimpleName(); }
        System.out.printf("  %-46s %5.1f s  %s%n", name, (System.nanoTime() - t0) / 1e9, r);
    }

    public static void main(String[] a) throws Exception {
        ServerSocket ss = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        Thread.ofPlatform().daemon().start(() -> {
            try { while (true) { Socket s = ss.accept(); Thread.ofVirtual().start(() -> serve(s)); } } catch (IOException e) { }
        });
        URI uri = URI.create("http://127.0.0.1:" + ss.getLocalPort() + "/");
        HttpClient hc = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(300)).version(HttpClient.Version.HTTP_1_1).build();
        System.out.printf("Java %s. Server trả %d byte, cách nhau %d ms%n", Runtime.version(), BYTES, GAP_MS);

        time("HttpURLConnection, read timeout 1 s", () -> {
            var c = (HttpURLConnection) uri.toURL().openConnection();
            c.setConnectTimeout(300); c.setReadTimeout(1000);
            try (InputStream in = c.getInputStream()) { return in.readAllBytes().length; }
        });
        var req = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(1)).build();
        time("HttpClient, HttpRequest.timeout 1 s", () -> hc.send(req, HttpResponse.BodyHandlers.ofByteArray()).body().length);
        time("HttpClient.sendAsync + future.get(1 s)", () -> {
            var f = hc.sendAsync(req, HttpResponse.BodyHandlers.ofByteArray());
            try { return f.get(1, TimeUnit.SECONDS).body().length; } finally { f.cancel(true); }
        });
        System.exit(0);
    }
}
