package ch.pf.messaging;

/** A received request. {@code replyTo} is a queue name and may be null. */
public record InboundMessage(String messageId, String correlationId, String replyTo, String body, int deliveryCount) {
}
