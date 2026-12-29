import java.sql.Connection;

/** Job quét deadline chết giữa batch: deadline đã xoá mà chưa xử lý thì đi đâu? */
class Lab3Deadline {
    static final String TAKE = """
        DELETE FROM deadlines WHERE order_id IN (
          SELECT order_id FROM deadlines WHERE due_at <= now() ORDER BY due_at LIMIT ? FOR UPDATE SKIP LOCKED)
        RETURNING order_id""";

    public static void main(String[] a) throws Exception {
        try (Lab lab = new Lab("CREATE TABLE deadlines (order_id int PRIMARY KEY, due_at timestamptz NOT NULL)",
                "CREATE TABLE orders (id int PRIMARY KEY, status text NOT NULL)")) {
            System.out.println("100 đơn quá hạn; job chết khi đang xử lý đơn thứ 31, rồi khởi động lại");
            seed(lab);
            batchThenHandle(lab, 30);
            batchThenHandle(lab, Integer.MAX_VALUE);
            report(lab, "xoá cả batch, commit, rồi xử lý");
            seed(lab);
            oneByOne(lab, 30);
            oneByOne(lab, Integer.MAX_VALUE);
            report(lab, "xoá và xử lý trong cùng transaction");
        }
    }

    static void seed(Lab lab) throws Exception {
        try (Connection c = lab.open()) {
            Lab.exec(c, "TRUNCATE deadlines, orders");
            Lab.exec(c, "INSERT INTO orders SELECT g, 'WAITING' FROM generate_series(1, 100) g");
            Lab.exec(c, "INSERT INTO deadlines SELECT g, now() - interval '1 minute' FROM generate_series(1, 100) g");
        }
    }

    static void batchThenHandle(Lab lab, int crashAfter) throws Exception {
        try (Connection c = lab.tx()) {
            var batch = Lab.rows(c, TAKE, 100);
            c.commit();                                             // deadline biến mất từ đây
            int done = 0;
            for (var row : batch) {
                if (done++ == crashAfter) return;                   // process chết
                cancel(c, row[0]);
                c.commit();
            }
        }
    }

    static void oneByOne(Lab lab, int crashAfter) throws Exception {
        try (Connection c = lab.tx()) {
            for (int done = 0; ; done++) {
                var one = Lab.rows(c, TAKE, 1);
                if (one.isEmpty()) return;
                if (done == crashAfter) return;                     // đóng connection => rollback, deadline còn nguyên
                cancel(c, one.get(0)[0]);
                c.commit();
            }
        }
    }

    static void cancel(Connection c, Object id) throws Exception {
        Lab.exec(c, "UPDATE orders SET status = 'CANCELLED' WHERE id = ? AND status = 'WAITING'", id);
    }

    static void report(Lab lab, String name) throws Exception {
        try (Connection c = lab.open()) {
            System.out.printf("  %-38s đã huỷ %d, deadline còn %d, đơn TREO MÃI %d%n", name,
                Lab.num(c, "SELECT count(*) FROM orders WHERE status = 'CANCELLED'"), Lab.num(c, "SELECT count(*) FROM deadlines"),
                Lab.num(c, "SELECT count(*) FROM orders o WHERE status = 'WAITING' AND NOT EXISTS (SELECT 1 FROM deadlines d WHERE d.order_id = o.id)"));
        }
    }
}
