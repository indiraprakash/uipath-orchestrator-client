package ch.pf.uipath.orchestrator.client;

import ch.pf.uipath.orchestrator.client.domain.UiPathFolder;

import ch.pf.uipath.orchestrator.client.api.QueuesApi;
import ch.pf.uipath.orchestrator.client.model.AddQueueItemRequest;
import ch.pf.uipath.orchestrator.client.model.QueueItemDataDto;
import ch.pf.uipath.orchestrator.client.model.QueueItemDto;
import ch.pf.uipath.orchestrator.client.exception.UiPathPermanentException;
import java.util.Set;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.Assert;

public class QueueService {

    private static final Logger log = LoggerFactory.getLogger(QueueService.class);

    static final Set<String> DEFAULT_SCOPES = Set.of("OR.Queues");

    private final QueuesApi queuesApi;

    public QueueService(QueuesApi queuesApi) {
        this.queuesApi = queuesApi;
    }

    /**
     * Adds an item to the queue named in {@code itemData}, in the given folder. A 401 response is retried once,
     * because the failed call evicts the cached token and the retry fetches a fresh one.
     *
     * @throws ch.pf.uipath.orchestrator.client.exception.UiPathRetryableException transient failure (5xx, 429,
     *         timeout); the call may be repeated
     * @throws UiPathPermanentException the request was rejected (400, 403, 409 ...); repeating it does not help
     */
    public QueueItemDto addQueueItem(UiPathFolder folder, QueueItemDataDto itemData) {
        Assert.notNull(folder, "folder must not be null");
        Assert.notNull(itemData, "itemData must not be null");
        Assert.hasText(itemData.getName(), "queue name must not be empty");
        log.info("Add queue item to UiPath queue '{}' in folder {}", itemData.getName(), folder.id());

        Set<String> scopes = folder.scopes().isEmpty() ? DEFAULT_SCOPES : folder.scopes();
        var request = new AddQueueItemRequest(itemData);
        QueueItemDto created = OrchestratorContext.call(scopes, String.valueOf(folder.id()),
                () -> retryOnceOnUnauthorized(() -> queuesApi.queuesAddQueueItem(null, null, null, request).getBody()));

        log.info("Queue item created in UiPath queue '{}': id={}, key={}", itemData.getName(),
                created != null ? created.getId() : null, created != null ? created.getKey() : null);
        return created;
    }

    private static <T> T retryOnceOnUnauthorized(Supplier<T> call) {
        try {
            return call.get();
        } catch (UiPathPermanentException e) {
            if (e.getStatusCode() != 401) {
                throw e;
            }
            log.warn("UiPath returned 401, retrying once with a fresh token");
            return call.get();
        }
    }
}
