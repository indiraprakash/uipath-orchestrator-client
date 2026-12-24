package ch.pf.uipath.orchestrator.client.domain;

import ch.pf.uipath.orchestrator.client.webhook.QueueItemEventType;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/** One queue item of a webhook event. Events carrying several items are delivered as one event per item. */
public record QueueItemEvent(
        String eventId,
        QueueItemEventType type,
        OffsetDateTime timestamp,
        Long organizationUnitId,
        String queueName,
        Long id,
        UUID key,
        String reference,
        String status,
        ProcessingException processingException,
        Map<String, Object> specificContent,
        Map<String, Object> output) {

    public record ProcessingException(String reason, String type, String details) {
    }
}
