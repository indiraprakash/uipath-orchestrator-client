package ch.pf.rpabridge;

import ch.pf.messaging.InboundMessage;
import ch.pf.messaging.InboundMessageHandler;
import ch.pf.messaging.InvalidMessageException;
import ch.pf.uipath.orchestrator.client.QueueService;
import ch.pf.uipath.orchestrator.client.domain.UiPathFolder;
import ch.pf.uipath.orchestrator.client.exception.UiPathConflictException;
import ch.pf.uipath.orchestrator.client.exception.UiPathPermanentException;
import ch.pf.uipath.orchestrator.client.model.QueueItemDataDto;
import org.springframework.stereotype.Component;

/** Returning acknowledges the JMS message, so every step here is safe to repeat. */
@Component
class UiPathRequestHandler implements InboundMessageHandler {

    private final RequestStore store;
    private final QueueService queues;
    private final RpaProperties properties;

    UiPathRequestHandler(RequestStore store, QueueService queues, RpaProperties properties) {
        this.store = store;
        this.queues = queues;
        this.properties = properties;
    }

    @Override
    public void handle(InboundMessage message) {
        if (message.replyTo() == null) {
            throw new InvalidMessageException("JMSReplyTo is required");
        }
        var request = XmlRequest.parse(message.body());
        var status = store.register(request.requestId(), message.correlationId(), message.replyTo());
        if (!status.equals("RECEIVED")) {
            return; // duplicate of a request that is already queued or finished
        }
        var data = new QueueItemDataDto();
        data.setName(properties.queueName());
        data.setReference(request.requestId()); // the queue must enforce unique references
        data.setSpecificContent(request.content());
        try {
            var item = queues.addQueueItem(UiPathFolder.of(properties.folderId()), data);
            store.queued(request.requestId(), item != null ? item.getId() : null);
        } catch (UiPathConflictException e) {
            store.queued(request.requestId(), null); // created by an earlier attempt
        } catch (UiPathPermanentException e) {
            if (e.getStatusCode() != 400) {
                throw e; // configuration or permission problem: redeliver
            }
            store.finish(request.requestId(), "FAILED");
        }
    }
}
