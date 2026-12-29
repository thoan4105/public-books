import com.rabbitmq.client.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;

/** Listener Spring luôn ném exception, cấu hình mặc định: delivery limit có chặn được không? */
public class Lab3Spring {
    public static void main(String[] a) throws Exception {
        String ver = SimpleMessageListenerContainer.class.getProtectionDomain().getCodeSource().getLocation().getPath()
                .replaceAll(".*spring-rabbit-(.*)\\.jar", "$1");
        try (com.rabbitmq.client.Connection c = Lab.connect("lab3")) {
            Channel ch = c.createChannel();
            Lab.quorum(ch, "lab.dlq", Map.of());
            Lab.quorum(ch, "lab.work", Map.of("x-delivery-limit", 5,
                    "x-dead-letter-exchange", "", "x-dead-letter-routing-key", "lab.dlq"));
            CachingConnectionFactory cf = new CachingConnectionFactory(java.net.URI.create(Lab.URI));
            AtomicInteger n = new AtomicInteger();
            SimpleMessageListenerContainer box = new SimpleMessageListenerContainer(cf);
            box.setQueueNames("lab.work");
            box.setMessageListener((MessageListener) m -> { n.incrementAndGet(); throw new IllegalStateException("dữ liệu hỏng"); });
            box.afterPropertiesSet();
            box.start();
            Lab.publish(ch, "lab.work", "hỏng");
            Lab.sleep(5_000);
            System.out.printf("Spring AMQP %s sau 5 s: listener chạy %,d lần, trong DLQ: %d%n", ver, n.get(), ch.messageCount("lab.dlq"));
            box.stop(); cf.destroy();
            ch.queueDelete("lab.work"); ch.queueDelete("lab.dlq");
        }
        System.exit(0);
    }
}
