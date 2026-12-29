import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;

/** Phần dùng chung: một PostgreSQL tạm, và vài hàm JDBC ngắn. */
final class Lab implements AutoCloseable {
    interface Work { void run(int worker) throws Exception; }

    final EmbeddedPostgres pg;

    Lab(String... ddl) throws Exception {
        pg = EmbeddedPostgres.builder().setServerConfig("max_connections", "100").start();
        try (Connection c = open()) { for (String s : ddl) exec(c, s); }
    }

    Connection open() throws SQLException { return open("postgres"); }

    Connection open(String db) throws SQLException {
        return DriverManager.getConnection(pg.getJdbcUrl("postgres", db));
    }

    Connection tx() throws SQLException { Connection c = open(); c.setAutoCommit(false); return c; }

    static int exec(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement p = bind(c, sql, args)) {
            return p.execute() ? 0 : p.getUpdateCount();
        }
    }

    static List<Object[]> rows(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement p = bind(c, sql, args); ResultSet r = p.executeQuery()) {
            List<Object[]> out = new ArrayList<>();
            while (r.next()) {
                Object[] row = new Object[r.getMetaData().getColumnCount()];
                for (int i = 0; i < row.length; i++) row[i] = r.getObject(i + 1);
                out.add(row);
            }
            return out;
        }
    }

    static long num(Connection c, String sql, Object... args) throws SQLException {
        return ((Number) rows(c, sql, args).get(0)[0]).longValue();
    }

    private static PreparedStatement bind(Connection c, String sql, Object... args) throws SQLException {
        PreparedStatement p = c.prepareStatement(sql);
        for (int i = 0; i < args.length; i++) p.setObject(i + 1, args[i]);
        return p;
    }

    /** Chạy n worker song song, chờ xong hết, ném lại lỗi đầu tiên. */
    static void parallel(int n, Work work) throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(n)) {
            List<Future<?>> fs = new ArrayList<>();
            for (int i = 0; i < n; i++) { int w = i; fs.add(pool.submit(() -> { work.run(w); return null; })); }
            for (Future<?> f : fs) f.get();
        }
    }

    static boolean retryable(SQLException e) {      // 40001: serialization failure, 40P01: deadlock
        return "40001".equals(e.getSQLState()) || "40P01".equals(e.getSQLState());
    }

    @Override public void close() throws Exception { pg.close(); }
}
