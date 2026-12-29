import com.rabbitmq.client.*;
import java.util.*;
import java.util.concurrent.*;

/** Hai worker, một job dài và năm job ngắn: job ngắn phải chờ bao lâu? */
public class Lab4Prefetch {
    public static void main(String[] a) throws Exception {
        run("prefetch 1, ack sau khi xử lý ", 1, false);
        run("prefetch 1, ack trước khi xử lý", 1, true);
        run("prefetch 250, ack sau           ", 250, false);
        System.exit(0);
    }
    static void run(String label, int prefetch, boolean ackFirst) throws Exception {
        try (Connection c = Lab.connect("lab4")) {
            Channel admin = c.createChannel();
            Lab.quorum(admin, "lab.jobs", Map.of());
            Map<String, Double> wait = new ConcurrentSkipListMap<>();
            CountDownLatch done = new CountDownLatch(6);
            // Job vào queue trước, worker nối vào sau: giống lúc deploy lại worker.
            Lab.publish(admin, "lab.jobs", "0-dai");
            for (int i = 1; i <= 5; i++) Lab.publish(admin, "lab.jobs", i + "-ngan");
            while (admin.messageCount("lab.jobs") < 6) Lab.sleep(20);
            long t0 = System.nanoTime();
            for (int w = 0; w < 2; w++) {
                Channel ch = c.createChannel();
                ch.basicQos(prefetch);
                ExecutorService one = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r); t.setDaemon(true); return t; });
                ch.basicConsume("lab.jobs", false, (tag, d) -> {
                    long dt = d.getEnvelope().getDeliveryTag();
                    if (ackFirst) ch.basicAck(dt, false);
                    one.submit(() -> {
                        String job = Lab.body(d);
                        wait.put(job, (System.nanoTime() - t0) / 1e9);
                        Lab.sleep(job.endsWith("dai") ? 6_000 : 200);
                        if (!ackFirst) ch.basicAck(dt, false);
                        done.countDown();
                        return null;
                    });
                }, t -> {});
                Lab.sleep(50);
            }
            done.await(60, TimeUnit.SECONDS);
            StringBuilder s = new StringBuilder();
            wait.forEach((k, v) -> s.append(String.format("  %s: %.1f s", k, v)));
            System.out.println(label + " | chờ trước khi chạy:" + s);
            admin.queueDelete("lab.jobs");
        }
    }
}
