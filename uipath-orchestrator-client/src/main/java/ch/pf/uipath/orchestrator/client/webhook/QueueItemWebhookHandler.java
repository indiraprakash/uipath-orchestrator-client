package ch.pf.uipath.orchestrator.client.webhook;

import ch.pf.uipath.orchestrator.client.domain.QueueItemEvent;

import ch.pf.uipath.orchestrator.client.model.QueueDefinitionEventDto;
import ch.pf.uipath.orchestrator.client.model.QueueItemAddedEventDto;
import ch.pf.uipath.orchestrator.client.model.QueueItemCompletedEventDto;
import ch.pf.uipath.orchestrator.client.model.QueueItemFailedEventDto;
import ch.pf.uipath.orchestrator.client.model.QueueItemSimpleEventDto;
import ch.pf.uipath.orchestrator.client.model.QueueItemStartedEventDto;
import ch.pf.uipath.orchestrator.client.model.QueueItemsAbandonedEventDto;
import ch.pf.uipath.orchestrator.client.model.WrappedProcessingExceptionDto;
import java.time.OffsetDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Entry point for the application's webhook endpoint: verifies the signature of the raw body, converts the payload
 * and publishes one event per queue item (de-duplicated). Unknown event types are ignored without error, so the endpoint can
 * always answer 202 for authentic requests.
 */
public class QueueItemWebhookHandler {

    private static final Logger log = LoggerFactory.getLogger(QueueItemWebhookHandler.class);

    private final UiPathWebhookSignatureVerifier verifier;
    private final JsonMapper mapper;
    private final QueueItemEventPublisher publisher;

    public QueueItemWebhookHandler(UiPathWebhookSignatureVerifier verifier, JsonMapper mapper,
            QueueItemEventPublisher publisher) {
        this.verifier = verifier;
        this.mapper = mapper;
        this.publisher = publisher;
    }

    /**
     * @param rawBody   the request body exactly as received (verify before any re-serialisation)
     * @param signature value of the {@code X-UiPath-Signature} header
     * @throws InvalidWebhookSignatureException if the signature is missing or wrong (answer 401)
     */
    public void handle(byte[] rawBody, String signature) {
        if (!verifier.isValid(rawBody, signature)) {
            throw new InvalidWebhookSignatureException();
        }
        JsonNode root = mapper.readTree(rawBody);
        String eventType = root.path("Type").asString("");
        var type = QueueItemEventType.fromEventType(eventType);
        if (type.isEmpty()) {
            log.debug("UiPath webhook event '{}' ignored", eventType);
            return;
        }
        switch (type.get()) {
            case ADDED -> {
                var e = mapper.readValue(rawBody, QueueItemAddedEventDto.class);
                dispatch(type.get(), e.getEventId(), e.getTimestamp(), e.getOrganizationUnitId(), e.getQueue(),
                        e.getQueueItems());
            }
            case TRANSACTION_ABANDONED -> {
                var e = mapper.readValue(rawBody, QueueItemsAbandonedEventDto.class);
                dispatch(type.get(), e.getEventId(), e.getTimestamp(), e.getOrganizationUnitId(), e.getQueue(),
                        e.getQueueItems());
            }
            case TRANSACTION_STARTED -> {
                var e = mapper.readValue(rawBody, QueueItemStartedEventDto.class);
                dispatch(type.get(), e.getEventId(), e.getTimestamp(), e.getOrganizationUnitId(), e.getQueue(),
                        single(e.getQueueItem()));
            }
            case TRANSACTION_COMPLETED -> {
                var e = mapper.readValue(rawBody, QueueItemCompletedEventDto.class);
                dispatch(type.get(), e.getEventId(), e.getTimestamp(), e.getOrganizationUnitId(), e.getQueue(),
                        single(e.getQueueItem()));
            }
            case TRANSACTION_FAILED -> {
                var e = mapper.readValue(rawBody, QueueItemFailedEventDto.class);
                dispatch(type.get(), e.getEventId(), e.getTimestamp(), e.getOrganizationUnitId(), e.getQueue(),
                        single(e.getQueueItem()));
            }
        }
    }

    private static List<QueueItemSimpleEventDto> single(QueueItemSimpleEventDto item) {
        return item == null ? List.of() : List.of(item);
    }

    private void dispatch(QueueItemEventType type, String eventId, OffsetDateTime timestamp, Long organizationUnitId,
            QueueDefinitionEventDto queue, List<QueueItemSimpleEventDto> items) {
        String queueName = queue != null ? queue.getName() : null;
        RuntimeException failure = null;
        for (QueueItemSimpleEventDto item : items) {
            var event = new QueueItemEvent(eventId, type, timestamp, organizationUnitId, queueName, item.getId(),
                    item.getKey(), item.getReference(),
                    item.getStatus() != null ? item.getStatus().getValue() : null,
                    toProcessingException(item.getProcessingException()),
                    item.getSpecificContent(), item.getOutput());
            try {
                publisher.publish(event);
            } catch (RuntimeException e) {
                if (failure == null) {
                    failure = e;
                } else if (failure != e) {
                    failure.addSuppressed(e);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    private static QueueItemEvent.ProcessingException toProcessingException(WrappedProcessingExceptionDto e) {
        if (e == null) {
            return null;
        }
        String type = e.getType() != null ? e.getType().getValue() : null;
        return new QueueItemEvent.ProcessingException(e.getReason(), type, e.getDetails());
    }
}
