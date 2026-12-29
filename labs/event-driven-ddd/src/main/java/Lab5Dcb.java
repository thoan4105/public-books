import java.sql.*;
import java.util.concurrent.atomic.*;

/** Append condition của DCB trên PostgreSQL: câu lệnh giống nhau, isolation khác nhau. */
class Lab5Dcb {
    static final int LIMIT = 100, WORKERS = 16, ATTEMPTS = 400;
    static final String TAG = "voucher:TET2027";
    static final String APPEND = """
        INSERT INTO events (type, tags) SELECT 'VoucherRedeemed', ARRAY[?, ?]::text[]
         WHERE NOT EXISTS (SELECT 1 FROM events WHERE type = 'VoucherRedeemed' AND tags @> ARRAY[?]::text[] AND position > ?)""";

    public static void main(String[] a) throws Exception {
        try (Lab lab = new Lab("CREATE TABLE events (position bigserial PRIMARY KEY, type text NOT NULL, tags text[] NOT NULL)",
                "CREATE INDEX ON events USING gin (tags)")) {
            twoSessions(lab, "READ COMMITTED", Connection.TRANSACTION_READ_COMMITTED);
            twoSessions(lab, "SERIALIZABLE", Connection.TRANSACTION_SERIALIZABLE);
            System.out.printf("Voucher tối đa %d lượt, %d worker, %d yêu cầu%n", LIMIT, WORKERS, ATTEMPTS);
            for (int holdMs : new int[] {0, 3}) {
                System.out.printf(" giữ transaction thêm %d ms sau INSERT%n", holdMs);
                run(lab, "READ COMMITTED", Connection.TRANSACTION_READ_COMMITTED, false, holdMs);
                run(lab, "SERIALIZABLE", Connection.TRANSACTION_SERIALIZABLE, false, holdMs);
                run(lab, "READ COMMITTED + khoá theo tag", Connection.TRANSACTION_READ_COMMITTED, true, holdMs);
            }
        }
    }

    /** Thứ tự cố định: cả hai phiên INSERT trước khi phiên nào commit. Còn đúng 1 lượt. */
    static void twoSessions(Lab lab, String name, int isolation) throws Exception {
        try (Connection a = lab.tx(); Connection b = lab.tx()) {
            Lab.exec(a, "TRUNCATE events"); a.commit();
            a.setTransactionIsolation(isolation); b.setTransactionIsolation(isolation);
            int rowsA = Lab.exec(a, APPEND, TAG, "customer:A", TAG, 0);
            int rowsB = Lab.exec(b, APPEND, TAG, "customer:B", TAG, 0);
            a.commit();
            String end = "commit được";
            try { b.commit(); } catch (SQLException e) { end = "bị huỷ, SQLSTATE " + e.getSQLState(); }
            System.out.printf("Hai phiên tranh lượt cuối, %-14s: A ghi %d dòng, B ghi %d dòng, B %s%n", name, rowsA, rowsB, end);
        }
    }

    static void run(Lab lab, String name, int isolation, boolean lock, int holdMs) throws Exception {
        try (Connection c = lab.open()) { Lab.exec(c, "TRUNCATE events"); }
        AtomicInteger next = new AtomicInteger(), retries = new AtomicInteger();
        long t0 = System.nanoTime();
        Lab.parallel(WORKERS, w -> {
            try (Connection c = lab.tx()) {
                c.setTransactionIsolation(isolation);
                for (int customer; (customer = next.getAndIncrement()) < ATTEMPTS; )
                    while (!redeem(c, "customer:" + customer, lock, holdMs)) retries.incrementAndGet();
            }
        });
        try (Connection c = lab.open()) {
            long used = Lab.num(c, "SELECT count(*) FROM events");
            System.out.printf("  %-31s đã dùng %d%s, thử lại %d, %d ms%n", name, used, used > LIMIT ? " (VƯỢT)" : "",
                retries.get(), (System.nanoTime() - t0) / 1_000_000);
        }
    }

    /** true: đã quyết định xong (ghi hoặc hết lượt). false: append condition thất bại, phải đọc lại. */
    static boolean redeem(Connection c, String customer, boolean lock, int holdMs) throws Exception {
        try {
            if (lock) Lab.exec(c, "SELECT pg_advisory_xact_lock(hashtext(?))", TAG);
            var state = Lab.rows(c, "SELECT count(*), coalesce(max(position), 0) FROM events WHERE type = 'VoucherRedeemed' AND tags @> ARRAY[?]::text[]", TAG).get(0);
            if ((long) state[0] >= LIMIT) { c.commit(); return true; }
            int inserted = Lab.exec(c, APPEND, TAG, customer, TAG, state[1]);
            if (holdMs > 0) Thread.sleep(holdMs);                   // phần còn lại của transaction: outbox, bảng khác
            c.commit();
            return inserted == 1;
        } catch (SQLException e) {
            c.rollback();
            if (Lab.retryable(e)) return false;
            throw e;
        }
    }
}
