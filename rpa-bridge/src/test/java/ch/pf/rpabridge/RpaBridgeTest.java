package ch.pf.rpabridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.pf.uipath.orchestrator.client.QueueService;
import ch.pf.uipath.orchestrator.client.domain.QueueItemEvent;
import ch.pf.uipath.orchestrator.client.model.QueueItemDto;
import ch.pf.uipath.orchestrator.client.webhook.QueueItemEventPublisher;
import ch.pf.uipath.orchestrator.client.webhook.QueueItemEventType;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Testcontainers
@SpringBootTest(properties = {
        "spring.artemis.mode=embedded",
        "spring.artemis.embedded.persistent=false",
        "spring.artemis.embedded.queues=rpa.requests,rpa.requests.dlq,test.replies",
        "spring.jms.template.receive-timeout=10s",
        "DB_PASSWORD=unused",
        "UIPATH_QUEUE=q", "UIPATH_FOLDER_ID=1", "UIPATH_BASE_URL=http://localhost:1",
        "UIPATH_CLIENT_ID=id", "UIPATH_CLIENT_SECRET=secret", "UIPATH_WEBHOOK_SECRET=hook",
        "uipath.orchestrator.reconciliation.enabled=false"})
class RpaBridgeTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17");

    @MockitoBean
    QueueService queues;

    @Autowired
    JmsTemplate jms;

    @Autowired
    QueueItemEventPublisher events;

    @Test
    void requestIsQueuedOnceAndAnsweredTwice() {
        var item = new QueueItemDto();
        item.setId(7L);
        when(queues.addQueueItem(any(), any())).thenReturn(item);

        send("<request><requestId>R-1</requestId></request>");
        send("<request><requestId>R-1</requestId></request>");
        assertThat((String) jms.receiveAndConvert("test.replies")).contains("<status>ACCEPTED</status>");

        events.publish(new QueueItemEvent("e1", QueueItemEventType.TRANSACTION_COMPLETED, OffsetDateTime.now(),
                1L, "q", 7L, null, "R-1", "Successful", null, null, null));
        assertThat((String) jms.receiveAndConvert("test.replies")).contains("<status>COMPLETED</status>");

        verify(queues, times(1)).addQueueItem(any(), any());
    }

    private void send(String xml) {
        jms.send("rpa.requests", session -> {
            var message = session.createTextMessage(xml);
            message.setJMSCorrelationID("c-1");
            message.setJMSReplyTo(session.createQueue("test.replies"));
            return message;
        });
    }
}
