import com.rabbitmq.client.*;
import java.util.*;
import java.util.concurrent.atomic.*;

/** Routing key không ai bind: confirm vẫn ack. mandatory và alternate exchange mới cho biết. */
public class Lab6Unroutable {
    public static void main(String[] a) throws Exception {
        try (Connection c = Lab.connect("lab6")) {
            Channel ch = c.createChannel();
            ch.confirmSelect();
            for (String x : List.of("lab.events", "lab.events-ae", "lab.lost")) ch.exchangeDelete(x);
            ch.exchangeDeclare("lab.events", "topic");
            ch.exchangeDeclare("lab.lost", "fanout");
            ch.exchangeDeclare("lab.events-ae", "topic", false, false, Map.of("alternate-exchange", "lab.lost"));
            Lab.quorum(ch, "lab.audit", Map.of());
            ch.queueBind("lab.audit", "lab.lost", "");
            AtomicReference<String> ret = new AtomicReference<>("không");
            ch.addReturnListener(r -> ret.set(r.getReplyText()));
            send(ch, "lab.events", false, ret, "mặc định          ");
            send(ch, "lab.events", true, ret, "mandatory         ");
            send(ch, "lab.events-ae", false, ret, "alternate exchange");
            System.out.println("queue audit của alternate exchange có " + ch.messageCount("lab.audit") + " message");
            ch.queueDelete("lab.audit");
            for (String x : List.of("lab.events", "lab.events-ae", "lab.lost")) ch.exchangeDelete(x);
        }
        System.exit(0);
    }
    static void send(Channel ch, String ex, boolean mandatory, AtomicReference<String> ret, String label) throws Exception {
        ret.set("không");
        ch.basicPublish(ex, "order.creatd", mandatory, MessageProperties.PERSISTENT_TEXT_PLAIN, "x".getBytes());
        boolean ack = ch.waitForConfirms(5_000);
        Lab.sleep(100);
        System.out.println(label + " | confirm ack: " + ack + " | basic.return: " + ret.get());
    }
}
