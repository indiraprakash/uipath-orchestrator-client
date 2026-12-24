package ch.pf.uipath.orchestrator.client.webhook;

import ch.pf.uipath.orchestrator.client.OrchestratorContext;
import ch.pf.uipath.orchestrator.client.api.QueueItemsApi;
import ch.pf.uipath.orchestrator.client.domain.PendingQueueItem;
import ch.pf.uipath.orchestrator.client.domain.QueueItemEvent;
import ch.pf.uipath.orchestrator.client.model.QueueItemDto;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Safety net for lost webhooks: webhook events are not stored or replayed by the Orchestrator. Looks up every pending
 * item and publishes the same event a webhook would have delivered if the item reached a final state. Events already
 * delivered by webhook are de-duplicated.
 */
public class QueueItemReconciler {

    private static final Logger log = LoggerFactory.getLogger(QueueItemReconciler.class);

    static final Set<String> SCOPES = Set.of("OR.Queues");

    private final QueueItemsApi queueItemsApi;
    private final PendingQueueItemSource source;
    private final QueueItemEventPublisher publisher;

    public QueueItemReconciler(QueueItemsApi queueItemsApi, PendingQueueItemSource source,
            QueueItemEventPublisher publisher) {
        this.queueItemsApi = queueItemsApi;
        this.source = source;
        this.publisher = publisher;
    }

    /** One failing item does not stop the others. @return number of events delivered */
    public int reconcile() {
        int delivered = 0;
        for (PendingQueueItem pending : source.pendingItems()) {
            try {
                if (reconcile(pending)) {
                    delivered++;
                }
            } catch (RuntimeException e) {
                log.warn("Reconciling UiPath queue item {} in folder {} failed: {}", pending.queueItemId(),
                        pending.folder().id(), e.toString());
            }
        }
        if (delivered > 0) {
            log.info("Reconciliation delivered {} missed queue item event(s)", delivered);
        }
        return delivered;
    }

    private boolean reconcile(PendingQueueItem pending) {
        QueueItemDto item = OrchestratorContext.call(SCOPES, String.valueOf(pending.folder().id()),
                () -> queueItemsApi.queueItemsGetById(pending.queueItemId(), null, null, null).getBody());
        if (item == null || item.getStatus() == null) {
            return false;
        }
        return toEventType(item.getStatus()).map(type -> publisher.publish(toEvent(pending, type, item))).orElse(false);
    }

    private static Optional<QueueItemEventType> toEventType(QueueItemDto.StatusEnum status) {
        return switch (status) {
            case SUCCESSFUL -> Optional.of(QueueItemEventType.TRANSACTION_COMPLETED);
            case FAILED -> Optional.of(QueueItemEventType.TRANSACTION_FAILED);
            case ABANDONED -> Optional.of(QueueItemEventType.TRANSACTION_ABANDONED);
            default -> Optional.empty();
        };
    }

    private static QueueItemEvent toEvent(PendingQueueItem pending, QueueItemEventType type, QueueItemDto item) {
        String status = item.getStatus().getValue();
        OffsetDateTime time = item.getEndProcessing() != null ? item.getEndProcessing() : OffsetDateTime.now();
        QueueItemEvent.ProcessingException exception = toProcessingException(item);
        return new QueueItemEvent("reconciled-" + item.getId() + "-" + status, type, time,
                pending.folder().id(),
                item.getQueueDefinition() != null ? item.getQueueDefinition().getName() : null,
                item.getId(), item.getKey(), item.getReference(), status, exception,
                item.getSpecificContent(), item.getOutput());
    }

    private static QueueItemEvent.ProcessingException toProcessingException(QueueItemDto item) {
        var source = item.getProcessingException();
        if (source == null) {
            return null;
        }
        String exceptionType = source.getType() != null ? source.getType().getValue() : null;
        return new QueueItemEvent.ProcessingException(source.getReason(), exceptionType, source.getDetails());
    }
}
