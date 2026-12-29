import java.sql.Connection;
import java.util.concurrent.CyclicBarrier;

/** Mỗi event hoàn tiền đến hai lần cùng lúc; và process chết giữa inbox với việc thật. */
class Lab6Inbox {
    static final int EVENTS = 200;

    public static void main(String[] a) throws Exception {
        try (Lab lab = new Lab("CREATE TABLE seen (event_id int)", "CREATE TABLE inbox (event_id int PRIMARY KEY)",
                "CREATE TABLE refunds (event_id int NOT NULL)")) {
            System.out.printf("%d event, mỗi event giao cho 2 consumer cùng lúc%n", EVENTS);
            run(lab, "SELECT rồi INSERT, không có unique", (c, id) -> {
                if (Lab.num(c, "SELECT count(*) FROM seen WHERE event_id = ?", id) > 0) return;
                Lab.exec(c, "INSERT INTO seen VALUES (?)", id);
                Lab.exec(c, "INSERT INTO refunds VALUES (?)", id);
            });
            run(lab, "INSERT ... ON CONFLICT, cùng transaction", (c, id) -> {
                if (Lab.exec(c, "INSERT INTO inbox VALUES (?) ON CONFLICT DO NOTHING", id) == 0) return;
                Lab.exec(c, "INSERT INTO refunds VALUES (?)", id);
            });
            crash(lab, true);
            crash(lab, false);
        }
    }

    interface Handler { void on(Connection c, int eventId) throws Exception; }

    static void run(Lab lab, String name, Handler h) throws Exception {
        clean(lab);
        CyclicBarrier together = new CyclicBarrier(2);
        Lab.parallel(2, w -> {
            try (Connection c = lab.tx()) {
                for (int id = 1; id <= EVENTS; id++) { together.await(); h.on(c, id); c.commit(); }
            }
        });
        report(lab, name);
    }

    static void crash(Lab lab, boolean separate) throws Exception {
        clean(lab);
        for (int delivery = 1; delivery <= 2; delivery++) {
            try (Connection c = lab.tx()) {                         // mỗi lần giao là một process
                if (Lab.exec(c, "INSERT INTO inbox VALUES (1) ON CONFLICT DO NOTHING") == 0) continue;
                if (separate) c.commit();
                if (delivery == 1) continue;                        // chết ở đây; broker sẽ giao lại
                Lab.exec(c, "INSERT INTO refunds VALUES (1)");
                c.commit();
            }
        }
        report(lab, separate ? "chết sau inbox, inbox commit riêng" : "chết sau inbox, cùng transaction");
    }

    static void clean(Lab lab) throws Exception { try (Connection c = lab.open()) { Lab.exec(c, "TRUNCATE seen, inbox, refunds"); } }

    static void report(Lab lab, String name) throws Exception {
        try (Connection c = lab.open()) {
            System.out.printf("  %-41s hoàn tiền %d lần cho %d event%n", name,
                Lab.num(c, "SELECT count(*) FROM refunds"), Lab.num(c, "SELECT count(DISTINCT event_id) FROM refunds"));
        }
    }
}
