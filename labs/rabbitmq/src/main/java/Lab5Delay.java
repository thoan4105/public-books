import com.rabbitmq.client.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** Hẹn giờ giao: TTL khác nhau trong một queue so với x-opt-delivery-time (RabbitMQ 4.4). */
public class Lab5Delay {
    public static void main(String[] a) throws Exception {
        long[] delays = {6_000, 1_000, 3_000};                  // message trễ lâu nhất vào trước
        try (Connection c = Lab.connect("lab5")) {
            Channel ch = c.createChannel();
            Lab.quorum(ch, "lab.ready", Map.of());
            Lab.quorum(ch, "lab.wait", Map.of("x-dead-letter-exchange", "", "x-dead-letter-routing-key", "lab.ready"));
            Lab.quorum(ch, "lab.native", Map.of());
            for (String mode : List.of("TTL trộn trong một queue", "x-opt-delivery-time")) {
                boolean ttl = mode.startsWith("TTL");
                String src = ttl ? "lab.ready" : "lab.native";
                CountDownLatch done = new CountDownLatch(delays.length);
                Map<Long, Double> got = new ConcurrentSkipListMap<>();
                long t0 = System.currentTimeMillis();
                for (long d : delays) {
                    AMQP.BasicProperties.Builder p = new AMQP.BasicProperties.Builder().deliveryMode(2);
                    if (ttl) p.expiration(Long.toString(d));
                    else p.headers(Map.of("x-opt-delivery-time", t0 + d));     // Long, mili giây từ epoch
                    ch.basicPublish("", ttl ? "lab.wait" : src, p.build(), Long.toString(d).getBytes(StandardCharsets.UTF_8));
                }
                String tag = ch.basicConsume(src, true, (t, d) -> {
                    got.put(Long.parseLong(Lab.body(d)), (System.currentTimeMillis() - t0) / 1e3); done.countDown();
                }, t -> {});
                boolean ok = done.await(15, TimeUnit.SECONDS);
                ch.basicCancel(tag);
                System.out.println(mode + (ok ? "" : " (hết giờ chờ)"));
                got.forEach((d, s) -> System.out.printf("   hẹn %.1f s, nhận lúc %.1f s%n", d / 1e3, s));
            }
            for (String q : List.of("lab.ready", "lab.wait", "lab.native")) ch.queueDelete(q);
        }
        System.exit(0);
    }
}
