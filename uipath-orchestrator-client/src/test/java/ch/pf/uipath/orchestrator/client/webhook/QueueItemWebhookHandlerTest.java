package ch.pf.uipath.orchestrator.client.webhook;

import ch.pf.uipath.orchestrator.client.domain.QueueItemEvent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

class QueueItemWebhookHandlerTest {

    private static final String SECRET = "s3cret";

    private final List<QueueItemEvent> received = new ArrayList<>();
    private final QueueItemWebhookHandler handler = new QueueItemWebhookHandler(
            new UiPathWebhookSignatureVerifier(SECRET),
            JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build(),
            new QueueItemEventPublisher(new InMemoryEventDeduplicator(java.time.Duration.ofHours(1), 100),
                    List.of(received::add)));

    private static String sign(byte[] body, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return Base64.getEncoder().encodeToString(mac.doFinal(body));
    }

    private void deliver(String json) throws Exception {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        handler.handle(body, sign(body, SECRET));
    }

    @Test
    void completedEventWithSingleItem() throws Exception {
        deliver("""
                {"Type":"queueItem.transactionCompleted","EventId":"e1","Timestamp":"2026-01-01T10:00:00Z",
                 "TenantId":1,"OrganizationUnitId":5,"Queue":{"Id":3,"Name":"MyQueue"},
                 "QueueItem":{"Id":7,"Key":"3e5af011-3e67-4ae5-97c5-79cb35ed8630","Reference":"ref-1",
                   "Status":"Successful","SpecificContent":{"a":"b"},"Output":{"x":1}}}""");

        assertThat(received).singleElement().satisfies(e -> {
            assertThat(e.type()).isEqualTo(QueueItemEventType.TRANSACTION_COMPLETED);
            assertThat(e.eventId()).isEqualTo("e1");
            assertThat(e.organizationUnitId()).isEqualTo(5L);
            assertThat(e.queueName()).isEqualTo("MyQueue");
            assertThat(e.id()).isEqualTo(7L);
            assertThat(e.reference()).isEqualTo("ref-1");
            assertThat(e.status()).isEqualTo("Successful");
            assertThat(e.specificContent()).containsEntry("a", "b");
            assertThat(e.output()).containsEntry("x", 1);
        });
    }

    @Test
    void failedEventCarriesProcessingException() throws Exception {
        deliver("""
                {"Type":"queueItem.transactionFailed","EventId":"e2","Timestamp":"2026-01-01T10:00:00Z",
                 "Queue":{"Name":"Q"},
                 "QueueItem":{"Id":8,"Status":"Failed",
                   "ProcessingException":{"Reason":"boom","Details":"stack","Type":"ApplicationException"}}}""");

        assertThat(received).singleElement().satisfies(e -> {
            assertThat(e.status()).isEqualTo("Failed");
            assertThat(e.processingException().reason()).isEqualTo("boom");
            assertThat(e.processingException().type()).isEqualTo("ApplicationException");
        });
    }

    @Test
    void addedEventWithListIsSplitPerItem() throws Exception {
        deliver("""
                {"Type":"queueItem.added","EventId":"e3","Timestamp":"2026-01-01T10:00:00Z",
                 "Queue":{"Name":"Q"},"QueueItems":[{"Id":1,"Status":"New"},{"Id":2,"Status":"New"}]}""");

        assertThat(received).extracting(QueueItemEvent::id).containsExactly(1L, 2L);
        assertThat(received).extracting(QueueItemEvent::eventId).containsOnly("e3");
    }

    @Test
    void dispatchesRemainingItemsWhenOneItemListenerFails() throws Exception {
        var failFirstItem = new AtomicBoolean(true);
        var delivered = new ArrayList<QueueItemEvent>();
        var publisher = new QueueItemEventPublisher(
                new InMemoryEventDeduplicator(java.time.Duration.ofHours(1), 100),
                List.of(event -> {
                    if (event.id() == 1L && failFirstItem.getAndSet(false)) {
                        throw new IllegalStateException("listener failed");
                    }
                    delivered.add(event);
                }));
        var localHandler = new QueueItemWebhookHandler(
                new UiPathWebhookSignatureVerifier(SECRET),
                JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build(),
                publisher);
        String event = """
                {"Type":"queueItem.added","EventId":"e5","Timestamp":"2026-01-01T10:00:00Z",
                 "Queue":{"Name":"Q"},"QueueItems":[{"Id":1,"Status":"New"},{"Id":2,"Status":"New"}]}""";
        byte[] body = event.getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> localHandler.handle(body, sign(body, SECRET)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("listener failed");
        assertThat(delivered).extracting(QueueItemEvent::id).containsExactly(2L);

        localHandler.handle(body, sign(body, SECRET));
        assertThat(delivered).extracting(QueueItemEvent::id).containsExactly(2L, 1L);
    }

    @Test
    void unknownEventTypeIsIgnored() throws Exception {
        deliver("{\"Type\":\"job.created\",\"EventId\":\"e4\"}");
        assertThat(received).isEmpty();
    }

    @Test
    void invalidOrMissingSignatureIsRejected() throws Exception {
        byte[] body = "{\"Type\":\"queueItem.added\"}".getBytes(StandardCharsets.UTF_8);
        String wrongSignature = sign(body, "other");
        assertThatThrownBy(() -> handler.handle(body, wrongSignature))
                .isInstanceOf(InvalidWebhookSignatureException.class);
        assertThatThrownBy(() -> handler.handle(body, null)).isInstanceOf(InvalidWebhookSignatureException.class);
        assertThatThrownBy(() -> handler.handle(body, "not base64!!"))
                .isInstanceOf(InvalidWebhookSignatureException.class);
        assertThat(received).isEmpty();
    }
}
