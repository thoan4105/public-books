import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.locks.LockSupport;

/** Cùng một service, đứng 1 giây một lần. Bộ đo chờ-xong-mới-gửi và bộ đo gửi-theo-lịch báo p99 khác nhau. */
public class Omission {
    static final int RATE = 200, SECONDS = 10;                    // 200 request/giây
    static volatile long t0;

    /** Service: 2 ms, nhưng từ giây 4 tới giây 5 thì đứng hẳn. */
    static void call() throws InterruptedException {
        long now = (System.nanoTime() - t0) / 1_000_000;
        if (now >= 4000 && now < 5000) Thread.sleep(5000 - now);
        Thread.sleep(2);
    }

    static void report(String name, Collection<Long> x) {
        long[] v = x.stream().mapToLong(Long::longValue).sorted().toArray();
        long slow = Arrays.stream(v).filter(u -> u > 100_000_000).count();
        System.out.printf("  %-34s %5d mẫu, %4d mẫu trên 100 ms, p50 %6.1f  p99 %6.1f  p99,9 %6.1f ms%n", name, v.length, slow,
                v[v.length / 2] / 1e6, v[(int) (v.length * .99)] / 1e6, v[(int) (v.length * .999)] / 1e6);
    }

    public static void main(String[] a) throws Exception {
        long gap = 1_000_000_000L / RATE;
        var closed = new ConcurrentLinkedQueue<Long>(); var open = new ConcurrentLinkedQueue<Long>();
        t0 = System.nanoTime();
        Thread c = new Thread(() -> {                              // một thread: gửi, chờ xong, rồi mới gửi tiếp
            try {
                for (long next = t0; next < t0 + SECONDS * 1_000_000_000L; ) {
                    long s = System.nanoTime(); call(); closed.add(System.nanoTime() - s);
                    next = Math.max(next + gap, System.nanoTime()); LockSupport.parkNanos(next - System.nanoTime());
                }
            } catch (InterruptedException e) { }
        });
        c.start();
        try (var ex = Executors.newVirtualThreadPerTaskExecutor()) { // đúng lịch, bất kể service nhanh hay chậm
            for (int i = 0; i < RATE * SECONDS; i++) {
                long due = t0 + i * gap; long w; while ((w = due - System.nanoTime()) > 0) LockSupport.parkNanos(w);
                ex.submit(() -> { call(); open.add(System.nanoTime() - due); return null; });
            }
        }
        c.join();
        System.out.printf("%d request/giây trong %d giây, service đứng 1 giây%n", RATE, SECONDS);
        report("chờ xong mới gửi (closed-loop)", closed); report("gửi theo lịch (open-loop)", open);
    }
}
