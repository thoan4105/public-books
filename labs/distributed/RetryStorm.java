import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/**
 * Hệ thống còn hỏng sau khi nguyên nhân đã hết.
 *
 *   client --> service A --> service B --> database (8 luồng, 20 ms mỗi truy vấn)
 *
 * Database treo từ giây 3 tới giây 6 rồi khỏe lại. Các kịch bản chỉ khác nhau ở cách retry.
 * Mọi kịch bản chạy song song, mỗi cái có database riêng. Chạy: java RetryStorm.java [tải mỗi giây]
 */
public class RetryStorm {
    static final int WORKERS = 8, QUERY_MS = 20, TIMEOUT_MS = 200;
    static final int FAULT_FROM = 3, FAULT_TO = 6, SECONDS = 20;

    static final int KEEP_ALL = Integer.MIN_VALUE, NO_LIMIT = Integer.MAX_VALUE;

    /**
     * triesA, triesB: tổng số lần gọi ở mỗi tầng. budget: tỉ lệ retry tối đa (0 = không giới hạn).
     * needMs: database bỏ việc nếu thời gian còn lại ít hơn số này. queueLimit: hàng đợi dài hơn thì từ chối.
     */
    record Scenario(String name, int triesA, int triesB, double budget, int needMs, int queueLimit) {}

    static final class Database {
        final BlockingQueue<Runnable> queue;
        final AtomicInteger received = new AtomicInteger();
        final int needMs;
        final long start;

        Database(int needMs, int queueLimit, long start) {
            this.needMs = needMs;
            this.queue = new LinkedBlockingQueue<>(queueLimit);
            this.start = start;
            for (int i = 0; i < WORKERS; i++) Thread.ofPlatform().daemon().start(() -> {
                while (true) {
                    try { queue.take().run(); } catch (InterruptedException e) { return; }
                }
            });
        }

        CompletableFuture<Void> query() {
            received.incrementAndGet();
            var f = new CompletableFuture<Void>();
            long deadline = System.nanoTime() + TIMEOUT_MS * 1_000_000L;
            boolean accepted = queue.offer(() -> {
                sleepUntilFaultEnds(start);
                long leftMs = (deadline - System.nanoTime()) / 1_000_000L;
                if (needMs != KEEP_ALL && leftMs < needMs) return;           // làm cũng không kịp
                sleep(QUERY_MS);
                f.complete(null);                                            // có khi không còn ai chờ
            });
            if (!accepted) f.completeExceptionally(new RejectedExecutionException());
            return f;
        }
    }

    /** Mỗi lần gọi mới nạp thêm 'ratio' token, mỗi lần retry tiêu 1 token. */
    static final class Budget {
        final double ratio; double tokens = 10;
        Budget(double ratio) { this.ratio = ratio; }
        synchronized void onRequest() { tokens = Math.min(10, tokens + ratio); }
        synchronized boolean allowRetry() {
            if (ratio == 0) return true;
            if (tokens < 1) return false;
            tokens--; return true;
        }
    }

    static boolean serviceB(Database db, int tries, Budget budget) {
        budget.onRequest();
        for (int i = 0; i < tries; i++) {
            if (i > 0 && !budget.allowRetry()) return false;
            try { db.query().get(TIMEOUT_MS, TimeUnit.MILLISECONDS); return true; }
            catch (TimeoutException e) { /* thử lại; truy vấn cũ vẫn nằm trong hàng đợi */ }
            catch (ExecutionException e) { /* bị từ chối ngay, thử lại */ }
            catch (InterruptedException e) { return false; }
        }
        return false;
    }

    static boolean serviceA(Database db, int triesA, int triesB, Budget budget) {
        for (int i = 0; i < triesA; i++) if (serviceB(db, triesB, budget)) return true;
        return false;
    }

    static int[][] run(Scenario s, int rps) throws Exception {
        long start = System.nanoTime();
        var db = new Database(s.needMs, s.queueLimit, start);
        var budget = new Budget(s.budget);
        var ok = new AtomicIntegerArray(SECONDS + 1);
        int[] load = new int[SECONDS];
        int last = 0;
        try (var pool = new CloseableScope()) {
            for (int n = 0; n < rps * SECONDS; n++) {
                sleepUntil(start + n * 1_000_000_000L / rps);                // tải đến đều, không chờ kết quả
                int sec = n / rps;
                pool.exec.submit(() -> {
                    if (serviceA(db, s.triesA, s.triesB, budget)) ok.incrementAndGet(sec);
                });
                if ((n + 1) % rps == 0) { int now = db.received.get(); load[sec] = now - last; last = now; }
            }
            sleep(TIMEOUT_MS * s.triesA * s.triesB + 100);
        }
        int[] good = new int[SECONDS];
        for (int i = 0; i < SECONDS; i++) good[i] = ok.get(i);
        return new int[][]{good, load};
    }

    public static void main(String[] a) throws Exception {
        int rps = a.length > 0 ? Integer.parseInt(a[0]) : 200;
        var list = List.of(
            new Scenario("1. không retry", 1, 1, 0, KEEP_ALL, NO_LIMIT),
            new Scenario("2. retry ở một tầng (3 lần gọi)", 1, 3, 0, KEEP_ALL, NO_LIMIT),
            new Scenario("3. retry ở cả hai tầng (3 x 3)", 3, 3, 0, KEEP_ALL, NO_LIMIT),
            new Scenario("4. như 2, retry tối đa 10%", 1, 3, 0.1, KEEP_ALL, NO_LIMIT),
            new Scenario("5. như 3, bỏ việc đã quá hạn", 3, 3, 0, 0, NO_LIMIT),
            new Scenario("6. như 3, bỏ việc không còn kịp làm", 3, 3, 0, QUERY_MS * 3, NO_LIMIT),
            new Scenario("7. như 3, hàng đợi tối đa 40", 3, 3, 0, KEEP_ALL, 40));
        System.out.printf("Tải %d yêu cầu/giây, sức chứa lý thuyết của database %d truy vấn/giây%n",
            rps, WORKERS * 1000 / QUERY_MS);
        System.out.printf("Database treo từ giây %d tới giây %d%n%n", FAULT_FROM, FAULT_TO);
        var ex = Executors.newFixedThreadPool(list.size());
        var fs = new ArrayList<Future<int[][]>>();
        for (var s : list) fs.add(ex.submit(() -> run(s, rps)));
        for (int i = 0; i < list.size(); i++) {
            int[][] r = fs.get(i).get();
            System.out.println(list.get(i).name);
            System.out.println("   thành công/giây : " + row(r[0]));
            System.out.println("   truy vấn vào DB : " + row(r[1]));
        }
        System.exit(0);
    }

    static String row(int[] v) {
        var sb = new StringBuilder();
        for (int i = 0; i < v.length; i++) {
            if (i == FAULT_FROM) sb.append(" [");
            if (i == FAULT_TO) sb.append(" ]");
            sb.append(String.format("%5d", v[i]));
        }
        return sb.toString();
    }

    static final class CloseableScope implements AutoCloseable {
        final ExecutorService exec = Executors.newVirtualThreadPerTaskExecutor();
        public void close() { exec.shutdownNow(); }
    }
    static void sleepUntilFaultEnds(long start) {
        double t = (System.nanoTime() - start) / 1e9;
        if (t >= FAULT_FROM && t < FAULT_TO) sleepUntil(start + FAULT_TO * 1_000_000_000L);
    }
    static void sleepUntil(long at) {
        long d = at - System.nanoTime();
        if (d > 0) try { Thread.sleep(Duration.ofNanos(d)); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
    static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
