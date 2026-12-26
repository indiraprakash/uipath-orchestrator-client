package ch.pf.messaging;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** A concurrency of 1 keeps the order of messages within one application instance. */
@ConfigurationProperties("pf.jms")
public record JmsMessagingProperties(String requestQueue, String deadLetterQueue,
        @DefaultValue("1") String concurrency) {
}
