package ch.pf.uipath.orchestrator.client.webhook;

import ch.pf.uipath.orchestrator.client.domain.QueueItemEvent;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Delivers an event to the listeners at most once per queue item state, no matter whether it arrives by webhook or by
 * reconciliation. If a listener fails, the claim is released and the exception propagates.
 */
public class QueueItemEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(QueueItemEventPublisher.class);

    private final EventDeduplicator deduplicator;
    private final List<QueueItemEventListener> listeners;

    public QueueItemEventPublisher(EventDeduplicator deduplicator, List<QueueItemEventListener> listeners) {
        this.deduplicator = deduplicator;
        this.listeners = List.copyOf(listeners);
    }

    /** @return false if the event was a duplicate and was not delivered */
    public boolean publish(QueueItemEvent event) {
        String key = key(event);
        if (!deduplicator.claim(key)) {
            log.debug("Duplicate queue item event {} ignored", key);
            return false;
        }
        try {
            listeners.forEach(l -> l.onQueueItemEvent(event));
        } catch (RuntimeException e) {
            deduplicator.release(key);
            throw e;
        }
        return true;
    }

    /** A queue item attempt has its own id, so item id and status identify one transition. */
    static String key(QueueItemEvent event) {
        return event.id() != null ? "queueItem:" + event.id() + ":" + event.status() : "event:" + event.eventId();
    }
}
