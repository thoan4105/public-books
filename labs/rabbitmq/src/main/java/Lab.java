import com.rabbitmq.client.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Phần dùng chung: kết nối, khai báo queue sạch, đếm message. */
final class Lab {
    static final String URI = System.getProperty("amqp", "amqp://guest:guest@127.0.0.1:5673");

    static Connection connect(String name) throws Exception {
        ConnectionFactory f = new ConnectionFactory();
        f.setUri(URI);
        f.setAutomaticRecoveryEnabled(false);   // muốn thấy lỗi thật, không để client tự che
        return f.newConnection(name);
    }

    /** Xoá queue cũ rồi khai báo lại quorum queue với các argument cho trước. */
    static void quorum(Channel ch, String name, Map<String, Object> extra) throws Exception {
        ch.queueDelete(name);
        Map<String, Object> args = new HashMap<>(extra);
        args.put("x-queue-type", "quorum");
        ch.queueDeclare(name, true, false, false, args);
    }

    static void publish(Channel ch, String queue, String body) throws Exception {
        ch.basicPublish("", queue, MessageProperties.PERSISTENT_TEXT_PLAIN, body.getBytes(StandardCharsets.UTF_8));
    }

    static String body(Delivery d) { return new String(d.getBody(), StandardCharsets.UTF_8); }

    static void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException e) { throw new RuntimeException(e); } }

    private Lab() {}
}
