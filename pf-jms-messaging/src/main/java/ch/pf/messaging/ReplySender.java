package ch.pf.messaging;

import jakarta.jms.ConnectionFactory;
import java.util.Objects;
import org.springframework.jms.core.JmsTemplate;

/**
 * Sends replies. Call it from an outbox sender, not from inside a listener. The reply ID must stay the same
 * on every retry: Artemis uses it to discard duplicates.
 */
public class ReplySender {

    private final JmsTemplate template;

    public ReplySender(ConnectionFactory connectionFactory) {
        // not transacted: the broker then ignores a duplicate instead of failing a commit
        this.template = new JmsTemplate(connectionFactory);
    }

    public void send(String queue, String correlationId, String replyId, String body) {
        Objects.requireNonNull(replyId, "replyId");
        template.send(queue, session -> {
            var message = session.createTextMessage(body);
            message.setJMSCorrelationID(correlationId);
            message.setStringProperty("_AMQ_DUPL_ID", replyId);
            message.setStringProperty("replyId", replyId); // for the receiver's own duplicate check
            return message;
        });
    }
}
