import java.sql.Connection;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Relay đọc outbox theo seq bỏ sót event; đọc theo xid8 thì không, nhưng có thể đứng. */
class Lab1OutboxGap {
    static final String BY_SEQ = "SELECT seq FROM outbox WHERE seq > ? ORDER BY seq LIMIT 500";
    static final String BY_XID = """
        SELECT seq, txid::text AS txid_text FROM outbox
         WHERE (txid, seq) > (CAST(? AS xid8), ?) AND txid < pg_snapshot_xmin(pg_current_snapshot())
         ORDER BY txid, seq LIMIT 500""";

    public static void main(String[] a) throws Exception {
        try (Lab lab = new Lab("CREATE TABLE outbox (seq bigserial PRIMARY KEY, txid xid8 NOT NULL DEFAULT pg_current_xact_id())",
                "CREATE TABLE report (n int)")) {
            load(lab);
            stall(lab);
            textTrap(lab);
        }
    }

    /** ORDER BY ưu tiên tên cột kết quả: "txid::text" vẫn mang tên txid, nên sắp theo chuỗi. */
    static void textTrap(Lab lab) throws Exception {
        try (Connection c = lab.open()) {
            String from = " FROM (VALUES ('999'::xid8), ('1000'::xid8)) t(txid) ORDER BY txid";
            System.out.printf("ORDER BY txid: SELECT txid::text -> %s trước; SELECT txid::text AS txid_text -> %s trước%n",
                Lab.rows(c, "SELECT txid::text" + from).get(0)[0], Lab.rows(c, "SELECT txid::text AS txid_text" + from).get(0)[0]);
        }
    }

    static void load(Lab lab) throws Exception {
        Set<Long> seqSeen = ConcurrentHashMap.newKeySet(), xidSeen = ConcurrentHashMap.newKeySet();
        AtomicInteger duplicates = new AtomicInteger();
        AtomicBoolean writing = new AtomicBoolean(true);
        Thread poller = Thread.ofPlatform().start(() -> {
            try (Connection c = lab.open()) {
                long last = 0, lastSeq = 0; String lastTx = "0"; int idle = 0;
                while (idle < 50) {
                    var bySeq = Lab.rows(c, BY_SEQ, last);
                    for (var r : bySeq) { last = (long) r[0]; seqSeen.add(last); }
                    var byXid = Lab.rows(c, BY_XID, lastTx, lastSeq);
                    for (var r : byXid) {
                        lastSeq = (long) r[0]; lastTx = (String) r[1];
                        if (!xidSeen.add(lastSeq)) duplicates.incrementAndGet();
                    }
                    idle = !writing.get() && bySeq.isEmpty() && byXid.isEmpty() ? idle + 1 : 0;
                    Thread.sleep(2);
                }
            } catch (Exception e) { throw new RuntimeException(e); }
        });
        Lab.parallel(8, w -> {
            var rnd = new Random(w);
            try (Connection c = lab.tx()) {
                for (int i = 0; i < 500; i++) {
                    Lab.exec(c, "INSERT INTO outbox DEFAULT VALUES");
                    Thread.sleep(rnd.nextInt(8));                 // phần việc còn lại của transaction
                    c.commit();
                }
            }
        });
        writing.set(false);
        poller.join();
        try (Connection c = lab.open()) {
            long total = Lab.num(c, "SELECT count(*) FROM outbox");
            System.out.printf("8 worker, %d event đã commit%n", total);
            System.out.printf("  đọc theo seq : thấy %d, BỎ SÓT %d%n", seqSeen.size(), total - seqSeen.size());
            System.out.printf("  đọc theo xid8: thấy %d, bỏ sót %d, trùng %d%n", xidSeen.size(), total - xidSeen.size(), duplicates.get());
        }
    }

    static void stall(Lab lab) throws Exception {
        try (Connection c = lab.open()) { Lab.exec(c, "CREATE DATABASE other"); }
        System.out.println("Một event mới có hiện ra không, khi đang có transaction khác mở:");
        try (Connection t = lab.tx()) {
            t.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            Lab.num(t, "SELECT count(*) FROM outbox");
            System.out.println("  báo cáo chỉ đọc, REPEATABLE READ      : " + visible(lab));
        }
        try (Connection t = lab.tx()) {
            Lab.exec(t, "INSERT INTO report VALUES (1)");
            System.out.println("  transaction đã ghi, cùng database     : " + visible(lab));
        }
        try (Connection t = lab.open("other")) {
            t.setAutoCommit(false);
            Lab.exec(t, "CREATE TABLE x (n int)");
            System.out.println("  transaction đã ghi, database khác     : " + visible(lab));
        }
        System.out.println("  không còn transaction nào mở          : " + visible(lab));
    }

    static String visible(Lab lab) throws Exception {
        try (Connection c = lab.open()) {
            long seq = (long) Lab.rows(c, "INSERT INTO outbox DEFAULT VALUES RETURNING seq").get(0)[0];
            Thread.sleep(500);
            return Lab.num(c, "SELECT count(*) FROM outbox WHERE seq = ? AND txid < pg_snapshot_xmin(pg_current_snapshot())", seq) == 1 ? "có" : "KHÔNG, relay đứng";
        }
    }
}
