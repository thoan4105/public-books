package lab;

import java.util.concurrent.atomic.AtomicInteger;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@SpringBootApplication
public class LabApp {

    private static final Logger log = LoggerFactory.getLogger(LabApp.class);
    private final AtomicInteger processed = new AtomicInteger();

    @Value("${lab.work-ms:0}")
    private long workMs;

    public static void main(String[] args) {
        SpringApplication.run(LabApp.class, args);
    }

    @KafkaListener(topics = "${lab.topic}", groupId = "${lab.group}")
    void listen(ConsumerRecord<String, Object> record) throws InterruptedException {
        Thread.sleep(workMs);
        log.info("xong offset={} value={} (lần xử lý thứ {})",
            record.offset(), record.value(), processed.incrementAndGet());
    }

    // Bật bằng --lab.dlt=true
    @Bean
    @ConditionalOnProperty("lab.dlt")
    static DefaultErrorHandler errorHandler(KafkaTemplate<Object, Object> template) {
        return new DefaultErrorHandler(
            new DeadLetterPublishingRecoverer(template), new FixedBackOff(1_000L, 2L));
    }
}
