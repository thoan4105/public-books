package lab;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootApplication
public class App {
    static final String URL = "jdbc:postgresql://localhost:55432/postgres";

    public static void main(String[] a) { System.exit(SpringApplication.exit(SpringApplication.run(App.class, a))); }

    static void in(String s, Object... a) { System.out.printf(s + "%n", a); }
    static Connection noi(String thamSo) throws SQLException { return DriverManager.getConnection(URL + thamSo, "postgres", "lab"); }
    static long heapMb() { System.gc(); Runtime r = Runtime.getRuntime(); return (r.totalMemory() - r.freeMemory()) >> 20; }

    @Bean CommandLineRunner chay(DichVu dv, JdbcTemplate jdbc, PlatformTransactionManager tm, EntityManager em, EntityManagerFactory emf) {
        return args -> {
            jdbc.execute("DROP TABLE IF EXISTS lab_t; CREATE TABLE lab_t (ten text)");
            in("=== 1. fetchSize: đọc 1 triệu dòng");
            doc(0, true); doc(1000, false); doc(1000, true);
            in("=== 2. reWriteBatchedInserts: chèn 100.000 dòng, batch 1.000");
            for (int i = 0; i < 2; i++) { chen(""); chen("?reWriteBatchedInserts=true"); }
            in("=== 3. Hibernate batch_size=50, chèn 1.000 entity");
            Statistics tk = emf.unwrap(SessionFactory.class).getStatistics();
            TransactionTemplate tx = new TransactionTemplate(tm);
            demLenh(tk, "IDENTITY", tx, s -> { for (int i = 0; i < 1000; i++) em.persist(new Entities.KhoaIdentity()); });
            demLenh(tk, "SEQUENCE", tx, s -> { for (int i = 0; i < 1000; i++) em.persist(new Entities.KhoaSequence()); });
            in("=== 4. N+1: 100 đơn, mỗi đơn 3 dòng");
            tx.executeWithoutResult(s -> {
                for (long i = 1; i <= 100; i++) {
                    var d = new Entities.Don(); d.id = i;
                    for (int k = 0; k < 3; k++) { var g = new Entities.Dong(); g.id = i * 10 + k; g.don = d; d.dongs.add(g); }
                    em.persist(d);
                }
            });
            demLenh(tk, "duyệt lazy", tx, s -> em.createQuery("from Don", Entities.Don.class).getResultList().forEach(d -> d.dongs.size()));
            demLenh(tk, "join fetch", tx, s -> em.createQuery("from Don d join fetch d.dongs", Entities.Don.class).getResultList().forEach(d -> d.dongs.size()));
            in("=== 5. @Transactional");
            in("gọi từ bean khác: có transaction = %s", dv.coTransaction());
            in("gọi qua this:     có transaction = %s", dv.goiNoiBo());
            thu("exception checked", dv::loiChecked); thu("exception runtime", dv::loiRuntime);
            in("dòng còn lại trong bảng: %s", jdbc.queryForList("SELECT ten FROM lab_t", String.class));
            in("readOnly=true: transaction_read_only = %s", dv.chiDoc());
            thu("ghi trong readOnly=true", dv::ghiTrongChiDoc);
            in("=== 6. Propagation.NESTED");
            nested("JpaTransactionManager", tm, jdbc);
            var ds = new DriverManagerDataSource(URL, "postgres", "lab");
            nested("JdbcTransactionManager", new JdbcTransactionManager(ds), new JdbcTemplate(ds));
            in("=== 7. REQUIRES_NEW, pool 2 kết nối, 2 request đồng thời, connectionTimeout 3s");
            var hang = new CyclicBarrier(2);
            try (var ex = Executors.newFixedThreadPool(2)) {
                var viec = Collections.nCopies(2, (Callable<String>) () -> {
                    long t = System.nanoTime();
                    try {
                        tx.executeWithoutResult(s -> { jdbc.queryForObject("SELECT 1", Integer.class); cho(hang); dv.ghiNhatKy(); });
                        return "xong";
                    } catch (Exception e) { return e.getClass().getSimpleName() + " sau " + (System.nanoTime() - t) / 1_000_000 + " ms"; }
                });
                for (var f : ex.invokeAll(viec)) in("%s", f.get());
            }
            in("=== 8. Hai transaction cùng sửa một dòng");
            var chung = new CyclicBarrier(2);
            tranh("READ COMMITTED + @Version", TransactionDefinition.ISOLATION_READ_COMMITTED, tm, () -> { em.find(Entities.Don.class, 1L).soTien++; cho(chung); });
            for (int muc : new int[]{TransactionDefinition.ISOLATION_READ_COMMITTED, TransactionDefinition.ISOLATION_REPEATABLE_READ}) {
                jdbc.update("UPDATE lab_don SET so_tien = 0 WHERE id = 2");
                var cong = new CyclicBarrier(2);
                tranh("đọc rồi ghi, mức " + (muc == 2 ? "READ COMMITTED" : "REPEATABLE READ"), muc, tm, () -> {
                    int n = jdbc.queryForObject("SELECT so_tien FROM lab_don WHERE id = 2", Integer.class);
                    cho(cong);
                    jdbc.update("UPDATE lab_don SET so_tien = ? WHERE id = 2", n + 1);
                });
                in("   so_tien cuối = %d", jdbc.queryForObject("SELECT so_tien FROM lab_don WHERE id = 2", Integer.class));
            }
            for (int muc : new int[]{TransactionDefinition.ISOLATION_REPEATABLE_READ, TransactionDefinition.ISOLATION_SERIALIZABLE}) {
                jdbc.update("UPDATE lab_don SET so_tien = 100 WHERE id IN (3, 4)");
                var cong = new CyclicBarrier(2); var luot = new java.util.concurrent.atomic.AtomicLong(3);
                // quy tắc nghiệp vụ: tổng của đơn 3 và 4 phải >= 0; mỗi bên thấy 200 rồi trừ 150 ở một dòng khác nhau
                tranh("write skew, mức " + (muc == 4 ? "REPEATABLE READ" : "SERIALIZABLE"), muc, tm, () -> {
                    long id = luot.getAndIncrement();
                    int tong = jdbc.queryForObject("SELECT sum(so_tien) FROM lab_don WHERE id IN (3, 4)", Integer.class);
                    cho(cong);
                    if (tong >= 150) jdbc.update("UPDATE lab_don SET so_tien = so_tien - 150 WHERE id = ?", id);
                });
                in("   tổng cuối = %d", jdbc.queryForObject("SELECT sum(so_tien) FROM lab_don WHERE id IN (3, 4)", Integer.class));
            }
            jdbc.execute("DROP TABLE lab_t, lab_identity, lab_sequence, lab_dong, lab_don; DROP SEQUENCE lab_seq");
        };
    }

    static void doc(int fetch, boolean tatAutocommit) throws SQLException {
        try (var c = noi("")) {
            c.setAutoCommit(!tatAutocommit);
            try (var st = c.createStatement()) {
                st.setFetchSize(fetch);
                long truoc = heapMb(), t = System.nanoTime();
                var rs = st.executeQuery("SELECT * FROM orders WHERE id <= 1000000"); rs.next();
                long dau = (System.nanoTime() - t) / 1_000_000, heap = heapMb() - truoc;
                int n = 1; while (rs.next()) n++;
                in("fetchSize=%d autocommit=%s: dòng đầu sau %d ms, heap giữ thêm %d MB, tổng %d ms, %d dòng",
                        fetch, !tatAutocommit, dau, heap, (System.nanoTime() - t) / 1_000_000, n);
            }
        }
    }

    static void chen(String thamSo) throws SQLException {
        try (var c = noi(thamSo); var st = c.createStatement()) {
            st.execute("DROP TABLE IF EXISTS lab_chen; CREATE TABLE lab_chen (id int, ten text)");
            c.setAutoCommit(false);
            long t = System.nanoTime();
            try (var ps = c.prepareStatement("INSERT INTO lab_chen VALUES (?, ?)")) {
                for (int i = 1; i <= 100_000; i++) { ps.setInt(1, i); ps.setString(2, "x"); ps.addBatch(); if (i % 1000 == 0) ps.executeBatch(); }
            }
            c.commit();
            in("%s: %d ms", thamSo.isEmpty() ? "mặc định" : "reWriteBatchedInserts=true", (System.nanoTime() - t) / 1_000_000);
            st.execute("DROP TABLE lab_chen"); c.commit();
        }
    }

    static void demLenh(Statistics tk, String ten, TransactionTemplate tx, Consumer<TransactionStatus> viec) {
        tk.clear(); long t = System.nanoTime(); tx.executeWithoutResult(viec);
        in("%s: %d lệnh chuẩn bị, %d ms", ten, tk.getPrepareStatementCount(), (System.nanoTime() - t) / 1_000_000);
    }

    interface Viec { void chay() throws Exception; }
    static void thu(String ten, Viec v) {
        try { v.chay(); in("%s: không lỗi", ten); } catch (Exception e) { in("%s: %s: %s", ten, e.getClass().getSimpleName(), String.valueOf(e.getMessage()).lines().findFirst().orElse("")); }
    }

    static void nested(String ten, PlatformTransactionManager tm, JdbcTemplate jdbc) {
        var ngoai = new TransactionTemplate(tm); var trong = new TransactionTemplate(tm);
        trong.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
        thu(ten, () -> ngoai.executeWithoutResult(s -> {
            for (int i = 0; i < 3; i++) trong.executeWithoutResult(x -> jdbc.update("INSERT INTO lab_t VALUES ('nested')"));
            in("%s: số subtransaction của backend = %s", ten, jdbc.queryForObject(
                "SELECT subxact_count FROM pg_stat_get_backend_idset() i, pg_stat_get_backend_subxact(i) WHERE pg_stat_get_backend_pid(i) = pg_backend_pid()", Integer.class));
        }));
    }

    static void cho(CyclicBarrier b) { try { b.await(5, TimeUnit.SECONDS); } catch (Exception e) { throw new RuntimeException(e); } }

    static void tranh(String ten, int muc, PlatformTransactionManager tm, Runnable viec) throws Exception {
        var tx = new TransactionTemplate(tm); tx.setIsolationLevel(muc);
        try (var ex = Executors.newFixedThreadPool(2)) {
            Callable<String> c = () -> {
                try { tx.executeWithoutResult(s -> viec.run()); return "commit"; }
                catch (Exception e) { return e.getClass().getSimpleName(); }
            };
            var kq = new ArrayList<String>();
            for (var f : ex.invokeAll(List.of(c, c))) kq.add(f.get());
            Collections.sort(kq); in("%s: %s", ten, kq);
        }
    }
}
