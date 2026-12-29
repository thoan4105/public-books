import com.rabbitmq.client.*;
import java.util.*;

/** Consumer xử lý lâu hơn consumer timeout: số consumer rụng dần về 0 mà process vẫn sống. */
public class Lab1Timeout {
    static volatile boolean over;
    public static void main(String[] a) throws Exception {
        int timeoutMs = Integer.getInteger("timeout", 5_000);
        try (Connection c = Lab.connect("lab1")) {
            Channel admin = c.createChannel();
            Lab.quorum(admin, "lab.destroy-vm", Map.of("x-consumer-timeout", timeoutMs));
            for (int i = 1; i <= 20; i++) Lab.publish(admin, "lab.destroy-vm", "vm-" + i);

            long t0 = System.nanoTime();
            for (int i = 1; i <= 4; i++) {
                int id = i;
                Channel ch = c.createChannel();
                ch.basicQos(1);
                long work = 2_500L * i;                      // worker 1: 2,5 s ... worker 4: 10 s
                ch.basicConsume("lab.destroy-vm", false, new DefaultConsumer(ch) {
                    @Override public void handleDelivery(String t, Envelope e, AMQP.BasicProperties p, byte[] b) {
                        Lab.sleep(work);
                        try { ch.basicAck(e.getDeliveryTag(), false); } catch (Exception x) { say(t0, "worker " + id + " ack lỗi: " + x); }
                    }
                    @Override public void handleCancel(String tag) {       // broker chủ động huỷ
                        if (!over) say(t0, "worker " + id + " (mỗi việc " + work + " ms) nhận basic.cancel");
                    }
                    @Override public void handleShutdownSignal(String t, ShutdownSignalException s) {
                        if (!s.isInitiatedByApplication()) say(t0, "worker " + id + " bị đóng channel: " + s.getReason());
                    }
                });
            }
            for (int i = 0; i < 9; i++) {
                AMQP.Queue.DeclareOk q = admin.queueDeclarePassive("lab.destroy-vm");
                say(t0, "consumers=" + q.getConsumerCount() + " ready=" + q.getMessageCount());
                Lab.sleep(2_500);
            }
            System.out.println("Process vẫn sống, connection vẫn mở: " + c.isOpen());
            over = true;                                  // xoá queue cũng gửi basic.cancel, đừng in ra
            admin.queueDelete("lab.destroy-vm");
        }
        System.exit(0);
    }
    static void say(long t0, String s) { System.out.printf("%5.1f s  %s%n", (System.nanoTime() - t0) / 1e9, s); }
}
