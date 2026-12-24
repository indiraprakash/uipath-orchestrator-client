package ch.pf.uipath.orchestrator.client.webhook;

import java.util.Arrays;
import java.util.Optional;

/** Queue item webhook event types of the Orchestrator. */
public enum QueueItemEventType {

    ADDED("queueItem.added"),
    TRANSACTION_STARTED("queueItem.transactionStarted"),
    TRANSACTION_COMPLETED("queueItem.transactionCompleted"),
    TRANSACTION_FAILED("queueItem.transactionFailed"),
    TRANSACTION_ABANDONED("queueItem.transactionAbandoned");

    private final String eventType;

    QueueItemEventType(String eventType) {
        this.eventType = eventType;
    }

    public String eventType() {
        return eventType;
    }

    public static Optional<QueueItemEventType> fromEventType(String eventType) {
        return Arrays.stream(values()).filter(t -> t.eventType.equals(eventType)).findFirst();
    }
}
