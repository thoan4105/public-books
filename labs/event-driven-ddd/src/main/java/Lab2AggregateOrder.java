import java.sql.Connection;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Nhiều relay song song: cách nào giữ được thứ tự trong một aggregate? */
class Lab2AggregateOrder {
    static final int AGGREGATES = 20, EVENTS = 20, WORKERS = 4;

    public static void main(String[] a) throws Exception {
        try (Lab lab = new Lab("CREATE TABLE outbox (seq bigint PRIMARY KEY, agg text NOT NULL, sent boolean NOT NULL DEFAULT false)")) {
            System.out.printf("%d worker, %d aggregate, mỗi aggregate %d event%n", WORKERS, AGGREGATES, EVENTS);
            run(lab, "SKIP LOCKED", false, "");
            run(lab, "SKIP LOCKED, rồi khoá aggregate", true, "");
            run(lab, "SKIP LOCKED, chỉ dòng cũ nhất", false,
                "AND NOT EXISTS (SELECT 1 FROM outbox p WHERE p.agg = o.agg AND NOT p.sent AND p.seq < o.seq)");
        }
    }

    static void run(Lab lab, String name, boolean lockAfterSelect, String extra) throws Exception {
        try (Connection c = lab.open()) {
            Lab.exec(c, "TRUNCATE outbox");
            Lab.exec(c, "INSERT INTO outbox SELECT e * 1000 + g, 'order-' || g FROM generate_series(1, ?) g, generate_series(1, ?) e", AGGREGATES, EVENTS);
        }
        Map<String, List<Long>> topic = new ConcurrentHashMap<>();
        AtomicInteger sent = new AtomicInteger();
        long t0 = System.nanoTime();
        Lab.parallel(WORKERS, w -> {
            try (Connection c = lab.tx()) {
                while (sent.get() < AGGREGATES * EVENTS) {
                    // Quét theo aggregate để các event cùng đơn nằm cạnh nhau, như một đơn đổi trạng thái liên tục.
                    var batch = Lab.rows(c, "SELECT seq, agg FROM outbox o WHERE NOT sent " + extra
                        + " ORDER BY agg, seq LIMIT 1 FOR UPDATE OF o SKIP LOCKED");
                    if (batch.isEmpty()) { c.rollback(); Thread.sleep(1); continue; }
                    long seq = (long) batch.get(0)[0]; String agg = (String) batch.get(0)[1];
                    if (lockAfterSelect) Lab.exec(c, "SELECT pg_advisory_xact_lock(hashtext(?))", agg);
                    Thread.sleep(ThreadLocalRandom.current().nextInt(1, 6));        // gửi, chờ broker ack
                    topic.computeIfAbsent(agg, k -> Collections.synchronizedList(new ArrayList<>())).add(seq);
                    Lab.exec(c, "UPDATE outbox SET sent = true WHERE seq = ?", seq);
                    c.commit();
                    sent.incrementAndGet();
                }
            }
        });
        int inverted = 0;
        for (var log : topic.values())
            for (int i = 1; i < log.size(); i++) if (log.get(i) < log.get(i - 1)) inverted++;
        System.out.printf("  %-34s gửi %d, sai thứ tự %3d lần, %d ms%n", name, sent.get(), inverted, (System.nanoTime() - t0) / 1_000_000);
    }
}
