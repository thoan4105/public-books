import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.concurrent.locks.ReentrantLock;
import static java.nio.file.StandardOpenOption.*;

/** Đo force() trên ổ của bạn: theo kích thước ghi, rồi theo cách gom commit. */
public class Fsync {
    static double median(double[] x) { Arrays.sort(x); return x[x.length / 2]; }

    public static void main(String[] a) throws Exception {
        Path f = Files.createTempFile(Path.of(a.length > 0 ? a[0] : "."), "fsync", ".tmp");
        try (FileChannel ch = FileChannel.open(f, WRITE)) {
            ch.write(ByteBuffer.allocateDirect(64 << 20)); ch.force(true);
            measure(ch, 4);                                              // làm nóng
            System.out.println("Kích thước    write()        force(false)   (trung vị)");
            for (int kb : new int[]{4, 64, 1024, 4096, 16384}) {
                double[] r = measure(ch, kb); System.out.printf("%6d KB  %9.0f µs   %9.0f µs%n", kb, r[0], r[1]);
            }
            System.out.println("\n32 luồng commit bản ghi 200 byte trong 3 giây");
            commits(ch, false); commits(ch, true);
        } finally { Files.deleteIfExists(f); }
    }

    static double[] measure(FileChannel ch, int kb) throws Exception {
        ByteBuffer b = ByteBuffer.allocateDirect(kb << 10);
        int n = kb >= 4096 ? 30 : 150; double[] w = new double[n], s = new double[n];
        for (int i = 0; i < n; i++) {
            b.clear(); long t0 = System.nanoTime(); ch.write(b, 0);
            long t1 = System.nanoTime(); ch.force(false); long t2 = System.nanoTime();
            w[i] = (t1 - t0) / 1e3; s[i] = (t2 - t1) / 1e3;
        }
        return new double[]{median(w), median(s)};
    }

    /** group=false: mỗi commit tự ghi rồi tự force(). group=true: một luồng ghi gom mọi commit đang chờ rồi force() một lần. */
    static void commits(FileChannel ch, boolean group) throws Exception {
        LongAdder done = new LongAdder(), syncs = new LongAdder(); AtomicLong pos = new AtomicLong();
        ReentrantLock one = new ReentrantLock(true);
        var queue = new LinkedBlockingQueue<CompletableFuture<Void>>(); var lat = new ConcurrentLinkedQueue<Long>();
        Thread writer = Thread.ofPlatform().daemon().start(() -> {
            try {
                while (true) {
                    var batch = new ArrayList<CompletableFuture<Void>>(); batch.add(queue.take()); queue.drainTo(batch);
                    ch.write(ByteBuffer.allocateDirect(200 * batch.size()), pos.getAndAdd(200L * batch.size()) % (32 << 20));
                    ch.force(false); syncs.increment(); batch.forEach(f -> f.complete(null));
                }
            } catch (Exception e) { /* hết giờ */ }
        });
        long end = System.nanoTime() + 3_000_000_000L;
        try (var ex = Executors.newFixedThreadPool(32)) {
            for (int t = 0; t < 32; t++) ex.submit(() -> {
                while (System.nanoTime() < end) {
                    long t0 = System.nanoTime();
                    if (group) { var f = new CompletableFuture<Void>(); queue.add(f); f.get(); }
                    else {
                        one.lock();
                        try { ch.write(ByteBuffer.allocateDirect(200), pos.getAndAdd(200) % (32 << 20)); ch.force(false); syncs.increment(); }
                        finally { one.unlock(); }
                    }
                    lat.add(System.nanoTime() - t0); done.increment();
                }
                return null;
            });
        }
        writer.interrupt();
        long[] l = lat.stream().mapToLong(x -> x).sorted().toArray();
        System.out.printf("  %-22s %7d commit/s, %5d force/s, p50 %.1f ms, p99 %.1f ms%n", group ? "gom chung force()" : "mỗi commit một force()",
                done.sum() / 3, syncs.sum() / 3, l[l.length / 2] / 1e6, l[(int) (l.length * .99)] / 1e6);
    }
}
