package ch.pf.uipath.orchestrator.client.webhook;

import ch.pf.uipath.orchestrator.client.domain.QueueItemEvent;

/**
 * Receives verified queue item events. Delivery is at-least-once, so implementations should de-duplicate on
 * {@link QueueItemEvent#eventId()}. Keep the work short: Orchestrator disables the webhook for one hour when a
 * delivery fails or times out.
 */
@FunctionalInterface
public interface QueueItemEventListener {

    void onQueueItemEvent(QueueItemEvent event);
}
