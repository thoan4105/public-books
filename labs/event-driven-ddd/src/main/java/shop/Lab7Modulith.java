package shop;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.sql.*;
import java.util.*;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Process chết trong listener. Khởi động lại thì event có được xử lý không?
 * Tiến trình cha giữ PostgreSQL; mỗi lần "chạy ứng dụng" là một JVM con thật, chết bằng Runtime.halt().
 */
public class Lab7Modulith {
    public static void main(String[] args) throws Exception {
        if (args.length > 0) { App.start(args); return; }
        try (EmbeddedPostgres pg = EmbeddedPostgres.start()) {
            String url = pg.getJdbcUrl("postgres", "postgres");
            System.out.println("1. Đặt đơn, process chết khi listener đang chạy");
            app(url, "place", "--crash=true");
            show(pg);
            System.out.println("2. Khởi động lại, cấu hình mặc định, chờ 5 giây");
            app(url, "wait");
            show(pg);
            System.out.println("3. Khởi động lại, republish-outstanding-events-on-restart=true");
            app(url, "wait", "--spring.modulith.events.republish-outstanding-events-on-restart=true");
            show(pg);
        }
    }

    static void app(String url, String... args) throws Exception {
        List<String> cmd = new ArrayList<>(List.of("java", "-Dstdout.encoding=UTF-8", "-cp", System.getProperty("java.class.path"), "shop.Lab7Modulith"));
        cmd.addAll(List.of(args));
        cmd.addAll(List.of("--spring.datasource.url=" + url, "--spring.modulith.events.jdbc.schema-initialization.enabled=true",
            "--logging.level.root=ERROR", "--spring.main.banner-mode=off"));
        int code = new ProcessBuilder(cmd).inheritIO().start().waitFor();
        System.out.println("   process kết thúc, mã " + code);
    }

    static void show(EmbeddedPostgres pg) throws Exception {
        try (Connection c = pg.getPostgresDatabase().getConnection();
             ResultSet r = c.createStatement().executeQuery("SELECT status, completion_attempts, completion_date IS NOT NULL FROM event_publication")) {
            while (r.next()) System.out.printf("   event_publication: status=%s, attempts=%s, đã hoàn tất=%s%n", r.getString(1), r.getString(2), r.getBoolean(3));
        }
    }
}

@SpringBootApplication
class App {
    record OrderPlaced(String orderId) {}

    static void start(String[] args) throws Exception {
        try (var ctx = SpringApplication.run(App.class, args)) {
            if (args[0].equals("place"))
                ctx.getBean(TransactionTemplate.class).executeWithoutResult(s ->
                    ctx.publishEvent(new OrderPlaced("42")));
            Thread.sleep(5000);
        }
    }

    @Component
    static class Kitchen {
        private final boolean crash;
        Kitchen(@org.springframework.beans.factory.annotation.Value("${crash:false}") boolean crash) { this.crash = crash; }

        @ApplicationModuleListener
        void on(OrderPlaced e) {
            System.out.println("   listener nhận OrderPlaced " + e.orderId());
            if (crash) Runtime.getRuntime().halt(137);
            System.out.println("   listener xử lý xong");
        }
    }
}
