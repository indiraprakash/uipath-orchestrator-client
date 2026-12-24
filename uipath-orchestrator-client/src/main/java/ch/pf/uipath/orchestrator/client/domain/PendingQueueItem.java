package ch.pf.uipath.orchestrator.client.domain;

/** A queue item the application is still waiting for a result of. */
public record PendingQueueItem(UiPathFolder folder, long queueItemId) {
}
