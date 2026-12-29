import java.sql.*;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.atomic.*;

/** Event store tối thiểu: ghi đồng thời, và khoản trừ rơi vào tháng đã đóng sổ. */
class Lab4EventStore {
    public static void main(String[] a) throws Exception {
        try (Lab lab = new Lab("""
                CREATE TABLE events (global_position bigserial PRIMARY KEY, stream_id text NOT NULL, stream_version int NOT NULL,
                  event_type text NOT NULL, amount bigint NOT NULL, UNIQUE (stream_id, stream_version))""")) {
            concurrentPay(lab);
            lateWrite(lab, false);
            lateWrite(lab, true);
        }
    }

    record Wallet(long balance, int version, boolean closed) {}

    static Wallet load(Connection c, String stream) throws SQLException {
        long balance = 0; int version = 0; boolean closed = false;
        for (var e : Lab.rows(c, "SELECT event_type, amount FROM events WHERE stream_id = ? ORDER BY stream_version", stream)) {
            switch ((String) e[0]) {
                case "Opened", "Credited" -> balance += (long) e[1];
                case "Debited" -> balance -= (long) e[1];
                case "MonthClosed" -> closed = true;
            }
            version++;
        }
        return new Wallet(balance, version, closed);
    }

    static boolean append(Connection c, String stream, int expected, String type, long amount) throws SQLException {
        try {
            Lab.exec(c, "INSERT INTO events (stream_id, stream_version, event_type, amount) VALUES (?, ?, ?, ?)", stream, expected + 1, type, amount);
            return true;
        } catch (SQLException e) {
            if ("23505".equals(e.getSQLState())) return false;      // người khác đã ghi version này
            throw e;
        }
    }

    static void concurrentPay(Lab lab) throws Exception {
        try (Connection c = lab.open()) { append(c, "w1", 0, "Opened", 1_000); }
        AtomicInteger paid = new AtomicInteger(), rejected = new AtomicInteger(), conflicts = new AtomicInteger();
        CyclicBarrier together = new CyclicBarrier(20);
        Lab.parallel(20, w -> {
            try (Connection c = lab.open()) {
                together.await();
                while (true) {
                    Wallet wallet = load(c, "w1");
                    if (wallet.balance() < 100) { rejected.incrementAndGet(); return; }
                    if (append(c, "w1", wallet.version(), "Debited", 100)) { paid.incrementAndGet(); return; }
                    conflicts.incrementAndGet();                    // đọc lại, quyết định lại
                }
            }
        });
        try (Connection c = lab.open()) {
            System.out.printf("Ví 1.000, 20 lệnh trừ 100 cùng lúc: thành công %d, từ chối %d, xung đột phải đọc lại %d, số dư %d%n",
                paid.get(), rejected.get(), conflicts.get(), load(c, "w1").balance());
        }
    }

    static void lateWrite(Lab lab, boolean checkClosed) throws Exception {
        String old = "w2-2026-10-" + checkClosed, next = "w2-2026-11-" + checkClosed;
        try (Connection c = lab.open()) {
            append(c, old, 0, "Opened", 1_000);
            Wallet w = load(c, old);
            append(c, old, w.version(), "MonthClosed", w.balance());
            append(c, next, 0, "Opened", w.balance());
            // Node có đồng hồ chậm vẫn nghĩ đang là tháng 10. Nó đọc được cả MonthClosed nên version khớp.
            Wallet late = load(c, old);
            String result = checkClosed && late.closed() ? "từ chối, đọc lại tháng mới"
                : append(c, old, late.version(), "Debited", 300) ? "ghi được" : "xung đột";
            System.out.printf("Trừ 300 vào tháng đã đóng, %s: %s; số dư tháng mới %d%n",
                checkClosed ? "có kiểm tra closed   " : "không kiểm tra closed", result, load(c, next).balance());
        }
    }
}
