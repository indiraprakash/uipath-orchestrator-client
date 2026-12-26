package ch.pf.rpabridge;

import ch.pf.uipath.orchestrator.client.domain.PendingQueueItem;
import ch.pf.uipath.orchestrator.client.domain.UiPathFolder;
import ch.pf.uipath.orchestrator.client.webhook.PendingQueueItemSource;
import ch.pf.uipath.orchestrator.client.webhook.QueueItemEventListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Assumes automatic retry is disabled on the queue, so a failed item is a final result. */
@Configuration
class QueueResults {

    @Bean
    QueueItemEventListener queueResultListener(RequestStore store) {
        return event -> {
            if (event.reference() == null) {
                return;
            }
            switch (event.type()) {
                case TRANSACTION_COMPLETED -> store.finish(event.reference(), "COMPLETED");
                case TRANSACTION_FAILED, TRANSACTION_ABANDONED -> store.finish(event.reference(), "FAILED");
                default -> { }
            }
        };
    }

    @Bean
    PendingQueueItemSource pendingQueueItems(RequestStore store, RpaProperties properties) {
        var folder = UiPathFolder.of(properties.folderId());
        return () -> store.openQueueItems().stream().map(id -> new PendingQueueItem(folder, id)).toList();
    }
}
