import com.rabbitmq.client.*;
import java.util.*;
import java.util.concurrent.atomic.*;

/** Cùng delivery limit 5, một message hỏng: nack lặp mãi, reject vào DLQ. */
public class Lab2NackReject {
    public static void main(String[] a) throws Exception {
        for (String how : List.of("nack", "reject")) {
            try (Connection c = Lab.connect("lab2-" + how)) {
                Channel ch = c.createChannel();
                Lab.quorum(ch, "lab.dlq", Map.of());
                Lab.quorum(ch, "lab.work", Map.of("x-delivery-limit", 5,
                        "x-dead-letter-exchange", "", "x-dead-letter-routing-key", "lab.dlq"));
                AtomicInteger n = new AtomicInteger();
                AtomicReference<Object> dc = new AtomicReference<>(), ac = new AtomicReference<>();
                ch.basicQos(1);
                ch.basicConsume("lab.work", false, (t, d) -> {
                    n.incrementAndGet();
                    Map<String, Object> h = d.getProperties().getHeaders();
                    if (h != null) { dc.set(h.get("x-delivery-count")); ac.set(h.get("x-acquired-count")); }
                    long tag = d.getEnvelope().getDeliveryTag();
                    if (how.equals("nack")) ch.basicNack(tag, false, true); else ch.basicReject(tag, true);
                }, t -> {});
                Channel admin = c.createChannel();
                Lab.publish(admin, "lab.work", "hỏng");
                Lab.sleep(3_000);
                long dlq = admin.messageCount("lab.dlq");
                System.out.printf("%-6s sau 3 s: giao %,d lần, x-delivery-count=%s, x-acquired-count=%s, trong DLQ: %d%n",
                        how, n.get(), dc.get(), ac.get(), dlq);
                admin.queueDelete("lab.work"); admin.queueDelete("lab.dlq");
            }
        }
        System.exit(0);
    }
}
