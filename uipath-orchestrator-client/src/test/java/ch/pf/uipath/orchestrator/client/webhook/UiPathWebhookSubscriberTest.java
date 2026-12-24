package ch.pf.uipath.orchestrator.client.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import ch.pf.uipath.orchestrator.client.config.OrchestratorAutoConfiguration;

class UiPathWebhookSubscriberTest {

    private HttpServer server;
    private final AtomicReference<String> existing = new AtomicReference<>("{\"value\":[]}");
    private final AtomicReference<String> afterCreate = new AtomicReference<>();
    private final List<String> writes = new ArrayList<>();
    private final AtomicReference<String> scopeRequested = new AtomicReference<>();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/token", ex -> {
            scopeRequested.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            reply(ex, 200, "{\"access_token\":\"t\",\"token_type\":\"Bearer\",\"expires_in\":3600}");
        });
        server.createContext("/odata/Webhooks", ex -> {
            String method = ex.getRequestMethod();
            if (method.equals("GET")) {
                reply(ex, 200, existing.get());
            } else {
                writes.add(method + " " + ex.getRequestURI().getPath() + " "
                        + new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                if (method.equals("POST") && afterCreate.get() != null) {
                    existing.set(afterCreate.get());
                }
                reply(ex, method.equals("POST") ? 201 : 200, "{\"Id\":1,\"Name\":\"n\",\"Url\":\"http://x\"}");
            }
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private static void reply(com.sun.net.httpserver.HttpExchange ex, int status, String json) throws java.io.IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(status, body.length);
        ex.getResponseBody().write(body);
        ex.close();
    }

    private ApplicationContextRunner runner(boolean register) {
        String base = "http://localhost:" + server.getAddress().getPort();
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(OrchestratorAutoConfiguration.class))
                .withPropertyValues(
                        "uipath.orchestrator.base-url=" + base,
                        "uipath.orchestrator.token-uri=" + base + "/token",
                        "uipath.orchestrator.client-id=id",
                        "uipath.orchestrator.client-secret=secret",
                        "uipath.orchestrator.webhook.url=https://app.example/uipath/webhook",
                        "uipath.orchestrator.webhook.secret=hook-secret",
                        "uipath.orchestrator.webhook.register=" + register);
    }

    private static void register(org.springframework.context.ApplicationContext ctx) throws Exception {
        ctx.getBean("orchestratorWebhookRegistration", ApplicationRunner.class).run(null);
    }

    @Test
    void createsWebhookWithQueueItemEvents() {
        runner(false).run(ctx -> {
            assertThat(ctx).hasSingleBean(UiPathWebhookSignatureVerifier.class);
            assertThat(ctx).hasSingleBean(QueueItemWebhookHandler.class);
            assertThat(ctx).doesNotHaveBean(UiPathWebhookSubscriber.class);
        });
        runner(true).run(ctx -> {
            assertThat(ctx).hasSingleBean(UiPathWebhookSubscriber.class);
            register(ctx);
            assertThat(scopeRequested.get()).contains("scope=OR.Webhooks");
            assertThat(writes).singleElement().satisfies(w -> {
                assertThat(w).startsWith("POST /odata/Webhooks ");
                assertThat(w).contains("queueItem.added", "queueItem.transactionCompleted",
                        "queueItem.transactionFailed", "queueItem.transactionStarted",
                        "queueItem.transactionAbandoned", "hook-secret");
            });
        });
    }

    @Test
    void updatesExistingWebhookAndSkipsWhenUpToDate() {
        existing.set("""
                {"value":[{"Id":9,"Name":"n","Url":"https://app.example/uipath/webhook","Enabled":false,
                "SubscribeToAllEvents":false,"AllowInsecureSsl":false,"Secret":"hook-secret",
                "Events":[{"EventType":"queueItem.added"}]}]}""");
        runner(true).run(ctx -> {
            register(ctx);
            assertThat(writes).singleElement()
                    .satisfies(w -> assertThat(w).startsWith("PUT /odata/Webhooks(9) "));
        });

        writes.clear();
        existing.set("""
                {"value":[{"Id":9,"Name":"n","Url":"https://app.example/uipath/webhook","Enabled":true,
                "SubscribeToAllEvents":false,"AllowInsecureSsl":false,"Secret":"hook-secret",
                "Events":[{"EventType":"queueItem.added"},{"EventType":"queueItem.transactionStarted"},
                {"EventType":"queueItem.transactionCompleted"},{"EventType":"queueItem.transactionFailed"},
                {"EventType":"queueItem.transactionAbandoned"}]}]}""");
        runner(true).run(ctx -> {
            register(ctx);
            assertThat(writes).isEmpty();
        });
    }

    @Test
    void concurrentCreationConvergesToLowestIdWebhook() {
        String url = "https://app.example/uipath/webhook";
        afterCreate.set("{\"value\":[{\"Id\":9,\"Name\":\"n\",\"Url\":\"" + url + "\"},"
                + "{\"Id\":4,\"Name\":\"n\",\"Url\":\"" + url + "\"}]}");
        runner(true).run(ctx -> {
            register(ctx);
            assertThat(writes).hasSize(2);
            assertThat(writes.get(0)).startsWith("POST ");
            assertThat(writes.get(1)).startsWith("DELETE /odata/Webhooks(9)");
        });
    }
}
