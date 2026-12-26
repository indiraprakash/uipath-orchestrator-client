package ch.pf.messaging;

import jakarta.jms.ConnectionFactory;
import jakarta.jms.JMSException;
import jakarta.jms.Message;
import jakarta.jms.Queue;
import jakarta.jms.TemporaryQueue;
import jakarta.jms.TextMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jms.annotation.JmsListener;
import org.springframework.jms.core.JmsTemplate;

class RequestListener {

    private static final Logger log = LoggerFactory.getLogger(RequestListener.class);

    private final InboundMessageHandler handler;
    private final JmsTemplate deadLetters;
    private final String deadLetterQueue;

    RequestListener(InboundMessageHandler handler, ConnectionFactory connectionFactory, String deadLetterQueue) {
        this.handler = handler;
        this.deadLetters = new JmsTemplate(connectionFactory);
        this.deadLetters.setSessionTransacted(true); // joins the listener's session
        this.deadLetterQueue = deadLetterQueue;
    }

    @JmsListener(destination = "${pf.jms.request-queue}", concurrency = "${pf.jms.concurrency:1}",
            containerFactory = "pfJmsListenerContainerFactory")
    void onMessage(Message message) throws JMSException {
        try {
            handler.handle(toInbound(message));
        } catch (InvalidMessageException e) {
            // message content is not logged, it may be sensitive
            log.warn("Message {} moved to {}: {}", message.getJMSMessageID(), deadLetterQueue, e.getMessage());
            var original = message.getJMSMessageID();
            var correlationId = message.getJMSCorrelationID();
            var body = message instanceof TextMessage text ? text.getText() : "";
            deadLetters.send(deadLetterQueue, session -> {
                var copy = session.createTextMessage(body);
                copy.setJMSCorrelationID(correlationId);
                copy.setStringProperty("originalMessageId", original);
                copy.setStringProperty("rejectionReason", e.getMessage());
                return copy;
            });
        }
    }

    private InboundMessage toInbound(Message message) throws JMSException {
        if (!(message instanceof TextMessage text) || text.getText() == null) {
            throw new InvalidMessageException("Expected a text message");
        }
        String replyTo = null;
        if (message.getJMSReplyTo() instanceof TemporaryQueue) {
            throw new InvalidMessageException("A temporary reply queue is not supported");
        } else if (message.getJMSReplyTo() instanceof Queue queue) {
            replyTo = queue.getQueueName();
        }
        return new InboundMessage(message.getJMSMessageID(), message.getJMSCorrelationID(), replyTo,
                text.getText(), message.getIntProperty("JMSXDeliveryCount"));
    }
}
