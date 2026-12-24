package ch.pf.uipath.orchestrator.client.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import ch.pf.uipath.orchestrator.client.config.OrchestratorAutoConfiguration;
import ch.pf.uipath.orchestrator.client.domain.PendingQueueItem;
import ch.pf.uipath.orchestrator.client.domain.QueueItemEvent;
import ch.pf.uipath.orchestrator.client.domain.UiPathFolder;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

class QueueItemReconcilerTest {

    private HttpServer server;
    private final Map<Long, String> items = new ConcurrentHashMap<>();
    private static final List<QueueItemEvent> RECEIVED = new ArrayList<>();
    private static final List<PendingQueueItem> PENDING = new ArrayList<>();
    private static boolean failListener;
    private static volatile CountDownLatch DELIVERED = new CountDownLatch(1);

    @Configuration
    static class AppConfig {
        @Bean
        QueueItemEventListener listener() {
            return event -> {
                if (failListener) {
                    throw new IllegalStateException("listener down");
                }
                RECEIVED.add(event);
                DELIVERED.countDown();
            };
        }

        @Bean
        PendingQueueItemSource source() {
            return () -> List.copyOf(PENDING);
        }
    }

    @BeforeEach
    void start() throws Exception {
        RECEIVED.clear();
        PENDING.clear();
        failListener = false;
        DELIVERED = new CountDownLatch(1);
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/token", ex -> reply(ex, 200,
                "{\"access_token\":\"t\",\"token_type\":\"Bearer\",\"expires_in\":3600}"));
        server.createContext("/odata/QueueItems", ex -> {
            String path = ex.getRequestURI().getPath();
            long id = Long.parseLong(path.substring(path.indexOf('(') + 1, path.indexOf(')')));
            String json = items.get(id);
            if (json == null) {
                reply(ex, 404, "{}");
            } else {
                reply(ex, 200, json);
            }
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private static void reply(HttpExchange ex, int status, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(status, body.length);
        ex.getResponseBody().write(body);
        ex.close();
    }

    private ApplicationContextRunner runner() {
        String base = "http://localhost:" + server.getAddress().getPort();
        return new ApplicationContextRunner()
                .withUserConfiguration(AppConfig.class)
                .withConfiguration(AutoConfigurations.of(OrchestratorAutoConfiguration.class))
                .withPropertyValues(
                        "uipath.orchestrator.base-url=" + base,
                        "uipath.orchestrator.token-uri=" + base + "/token",
                        "uipath.orchestrator.client-id=id",
                        "uipath.orchestrator.client-secret=secret");
    }

    @Test
    void deliversFinalStatesOnceAndSkipsOthers() {
        items.put(1L, "{\"Id\":1,\"Status\":\"Successful\",\"Reference\":\"r1\",\"QueueDefinition\":{\"Name\":\"Q\"}}");
        items.put(2L, "{\"Id\":2,\"Status\":\"InProgress\"}");
        items.put(3L, "{\"Id\":3,\"Status\":\"Failed\",\"ProcessingException\":{\"Reason\":\"boom\"}}");
        PENDING.addAll(List.of(new PendingQueueItem(UiPathFolder.of(5), 1), new PendingQueueItem(UiPathFolder.of(5), 2),
                new PendingQueueItem(UiPathFolder.of(5), 3), new PendingQueueItem(UiPathFolder.of(5), 404)));

        runner().run(ctx -> {
            var reconciler = ctx.getBean(QueueItemReconciler.class);
            assertThat(reconciler.reconcile()).isEqualTo(2);
            assertThat(RECEIVED).extracting(QueueItemEvent::type).containsExactly(
                    QueueItemEventType.TRANSACTION_COMPLETED, QueueItemEventType.TRANSACTION_FAILED);
            assertThat(RECEIVED.get(0).queueName()).isEqualTo("Q");
            assertThat(RECEIVED.get(0).organizationUnitId()).isEqualTo(5L);
            assertThat(RECEIVED.get(1).processingException().reason()).isEqualTo("boom");

            assertThat(reconciler.reconcile()).isZero();
            assertThat(RECEIVED).hasSize(2);
        });
    }

    @Test
    void webhookEventAndReconciliationDoNotDeliverTwice() {
        items.put(1L, "{\"Id\":1,\"Status\":\"Successful\"}");
        PENDING.add(new PendingQueueItem(UiPathFolder.of(5), 1));

        runner().run(ctx -> {
            var publisher = ctx.getBean(QueueItemEventPublisher.class);
            publisher.publish(new QueueItemEvent("evt-1", QueueItemEventType.TRANSACTION_COMPLETED, null, 5L, "Q",
                    1L, null, null, "Successful", null, Map.of(), Map.of()));

            assertThat(ctx.getBean(QueueItemReconciler.class).reconcile()).isZero();
            assertThat(RECEIVED).hasSize(1);
        });
    }

    @Test
    void failedListenerReleasesClaimSoItCanBeRetried() {
        items.put(1L, "{\"Id\":1,\"Status\":\"Successful\"}");
        PENDING.add(new PendingQueueItem(UiPathFolder.of(5), 1));

        runner().run(ctx -> {
            var reconciler = ctx.getBean(QueueItemReconciler.class);
            failListener = true;
            assertThat(reconciler.reconcile()).isZero();
            failListener = false;
            assertThat(reconciler.reconcile()).isEqualTo(1);
            assertThat(RECEIVED).hasSize(1);
        });
    }

    @Test
    void schedulerRunsReconciliationWhenEnabled() {
        items.put(1L, "{\"Id\":1,\"Status\":\"Successful\"}");
        PENDING.add(new PendingQueueItem(UiPathFolder.of(5), 1));

        runner().withPropertyValues("uipath.orchestrator.reconciliation.enabled=true",
                "uipath.orchestrator.reconciliation.initial-delay=10ms",
                "uipath.orchestrator.reconciliation.interval=50ms").run(ctx -> {
                    assertThat(ctx).hasSingleBean(QueueItemReconciliationScheduler.class);
                    assertThat(DELIVERED.await(5, TimeUnit.SECONDS)).isTrue();
                    assertThat(RECEIVED).hasSize(1);
                });
    }

    @Test
    void noReconcilerWithoutSource() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(OrchestratorAutoConfiguration.class))
                .withPropertyValues("uipath.orchestrator.base-url=http://localhost:1",
                        "uipath.orchestrator.token-uri=http://localhost:1/t",
                        "uipath.orchestrator.client-id=i", "uipath.orchestrator.client-secret=s")
                .run(ctx -> assertThat(ctx).doesNotHaveBean(QueueItemReconciler.class));
    }

    @Test
    void inMemoryDeduplicatorEvictsAndReleases() {
        var d = new InMemoryEventDeduplicator(Duration.ofHours(1), 2);
        assertThat(d.claim("a")).isTrue();
        assertThat(d.claim("a")).isFalse();
        d.release("a");
        assertThat(d.claim("a")).isTrue();
        assertThat(d.claim("b")).isTrue();
        assertThat(d.claim("c")).isTrue(); // evicts the oldest ("a") when full
        assertThat(d.claim("a")).isTrue();

        var expiring = new InMemoryEventDeduplicator(Duration.ZERO, 10);
        assertThat(expiring.claim("x")).isTrue();
        assertThat(expiring.claim("x")).isTrue();
    }
}
