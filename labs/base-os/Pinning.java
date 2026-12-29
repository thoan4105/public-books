import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.locks.ReentrantLock;

/** Virtual thread chờ bên trong synchronized. Chạy với một và nhiều carrier để thấy carrier bị giữ. */
public class Pinning {
    static final int TASKS = 200, WAIT_MS = 50;

    static long time(boolean sync) throws Exception {
        long t0 = System.nanoTime();
        try (var ex = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < TASKS; i++) {
                Object monitor = new Object();          // mỗi task một khóa riêng: không ai tranh ai
                ReentrantLock lock = new ReentrantLock();
                ex.submit(() -> {
                    if (sync) synchronized (monitor) { Thread.sleep(WAIT_MS); }
                    else { lock.lock(); try { Thread.sleep(WAIT_MS); } finally { lock.unlock(); } }
                    return null;
                });
            }
        }
        return (System.nanoTime() - t0) / 1_000_000;
    }

    /** Mọi carrier bị ghim để chờ một lock; người đang giữ lock cần carrier mới chạy tiếp được. */
    static boolean deadlock(int carriers) throws Exception {
        ReentrantLock lock = new ReentrantLock();
        CountDownLatch held = new CountDownLatch(1), done = new CountDownLatch(carriers + 1);
        Thread.ofVirtual().start(() -> {
            lock.lock();
            try { held.countDown(); Thread.sleep(300); } catch (InterruptedException e) { } finally { lock.unlock(); }
            done.countDown();
        });
        held.await();
        for (int i = 0; i < carriers; i++) Thread.ofVirtual().start(() -> {
            synchronized (new Object()) { lock.lock(); lock.unlock(); }
            done.countDown();
        });
        return !done.await(3, TimeUnit.SECONDS);
    }

    public static void main(String[] a) throws Exception {
        int p = Integer.getInteger("jdk.virtualThreadScheduler.parallelism", Runtime.getRuntime().availableProcessors());
        System.out.printf("Java %s, %d carrier, %d task, mỗi task chờ %d ms%n", Runtime.version(), p, TASKS, WAIT_MS);
        System.out.printf("  chờ trong ReentrantLock : %5d ms%n", time(false));
        System.out.printf("  chờ trong synchronized  : %5d ms%n", time(true));
        System.out.printf("  mọi carrier bị ghim, chờ lock của một virtual thread khác: %s%n",
                deadlock(p) ? "KẸT (sau 3 giây vẫn chưa xong)" : "chạy xong");
        System.exit(0);
    }
}
