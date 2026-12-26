package ch.pf.messaging;

/**
 * Implemented by the application. Returning acknowledges the message. Throwing {@link InvalidMessageException}
 * moves it to the dead-letter queue. Any other exception causes redelivery, so the handler must be idempotent.
 */
public interface InboundMessageHandler {

    void handle(InboundMessage message);
}
