package ch.pf.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.jms.core.JmsTemplate;

@SpringBootTest(classes = JmsMessagingTest.App.class, properties = {
        "spring.artemis.mode=embedded",
        "spring.artemis.embedded.persistent=false",
        "spring.artemis.embedded.queues=requests,requests.dlq,replies",
        "spring.jms.template.receive-timeout=2s",
        "pf.jms.request-queue=requests",
        "pf.jms.dead-letter-queue=requests.dlq"})
class JmsMessagingTest {

    static final BlockingQueue<InboundMessage> HANDLED = new LinkedBlockingQueue<>();

    @SpringBootApplication
    static class App {
        @Bean
        InboundMessageHandler handler() {
            return message -> {
                if (message.body().equals("invalid")) {
                    throw new InvalidMessageException("bad content");
                }
                HANDLED.add(message);
                if (message.body().equals("fail-once") && message.deliveryCount() == 1) {
                    throw new IllegalStateException("temporary");
                }
            };
        }
    }

    @Autowired
    JmsTemplate jms;

    @Autowired
    ReplySender replies;

    @Test
    void redeliversAfterATemporaryFailure() throws InterruptedException {
        jms.convertAndSend("requests", "fail-once");

        assertThat(HANDLED.poll(10, TimeUnit.SECONDS).deliveryCount()).isEqualTo(1);
        assertThat(HANDLED.poll(10, TimeUnit.SECONDS).deliveryCount()).isEqualTo(2);
    }

    @Test
    void movesInvalidMessagesToTheDeadLetterQueue() {
        jms.convertAndSend("requests", "invalid");

        assertThat(jms.receiveAndConvert("requests.dlq")).isEqualTo("invalid");
    }

    @Test
    void sendsTheSameReplyOnlyOnce() {
        replies.send("replies", "c-1", "reply-1", "done");
        replies.send("replies", "c-1", "reply-1", "done");

        assertThat(jms.receiveAndConvert("replies")).isEqualTo("done");
        assertThat(jms.receiveAndConvert("replies")).isNull();
    }
}
