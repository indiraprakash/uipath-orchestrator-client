package ch.pf.uipath.orchestrator.client.webhook;

import ch.pf.uipath.orchestrator.client.domain.PendingQueueItem;
import java.util.List;

/** Implemented by the application: the queue items whose result has not been received yet. */
@FunctionalInterface
public interface PendingQueueItemSource {

    List<PendingQueueItem> pendingItems();
}
