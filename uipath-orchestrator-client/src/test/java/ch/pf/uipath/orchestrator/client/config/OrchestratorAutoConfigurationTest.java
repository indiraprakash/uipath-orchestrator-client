package ch.pf.uipath.orchestrator.client.config;

import ch.pf.uipath.orchestrator.client.domain.UiPathFolder;

import static org.assertj.core.api.Assertions.assertThat;

import ch.pf.uipath.orchestrator.client.OrchestratorContext;
import ch.pf.uipath.orchestrator.client.api.AccountApi;
import ch.pf.uipath.orchestrator.client.webhook.UiPathWebhookSubscriber;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThatCode;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class OrchestratorAutoConfigurationTest {

    private HttpServer server;
    private final AtomicReference<String> authHeader = new AtomicReference<>();
    private final java.util.List<String> tokenRequests = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final java.util.concurrent.atomic.AtomicBoolean failFirstQueueCall = new java.util.concurrent.atomic.AtomicBoolean();
    private final AtomicReference<String> queueRequestBody = new AtomicReference<>();
    private final AtomicReference<String> orgUnitHeader = new AtomicReference<>();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/identity_/connect/token", ex -> {
            tokenRequests.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = """
                    {"access_token":"tok-123","token_type":"Bearer","expires_in":3600}"""
                    .getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.createContext("/odata/Queues/UiPathODataSvc.AddQueueItem", ex -> {
            orgUnitHeader.set(ex.getRequestHeaders().getFirst("X-UIPATH-OrganizationUnitId"));
            authHeader.set(ex.getRequestHeaders().getFirst("Authorization"));
            queueRequestBody.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            if (failFirstQueueCall.getAndSet(false)) {
                ex.sendResponseHeaders(401, -1);
                ex.close();
                return;
            }
            byte[] body = "{\"Id\":7,\"Reference\":\"ref-1\"}".getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(201, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.createContext("/api/Account/Authenticate", ex -> {
            authHeader.set(ex.getRequestHeaders().getFirst("Authorization"));
            orgUnitHeader.set(ex.getRequestHeaders().getFirst("X-UIPATH-OrganizationUnitId"));
            byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void sendsBearerTokenAndOrgUnitHeader() {
        String base = "http://localhost:" + server.getAddress().getPort();
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(OrchestratorAutoConfiguration.class))
                .withPropertyValues(
                        "uipath.orchestrator.base-url=" + base,
                        "uipath.orchestrator.token-uri=" + base + "/identity_/connect/token",
                        "uipath.orchestrator.client-id=id",
                        "uipath.orchestrator.client-secret=secret",
                        "uipath.orchestrator.organization-unit-id=42")
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(AccountApi.class);
                    ctx.getBean(AccountApi.class).accountAuthenticate(null);
                    assertThat(authHeader.get()).isEqualTo("Bearer tok-123");
                    assertThat(orgUnitHeader.get()).isEqualTo("42");
                });
    }

    @Test
    void overridesScopesAndOrgUnitPerCall() {
        String base = "http://localhost:" + server.getAddress().getPort();
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(OrchestratorAutoConfiguration.class))
                .withPropertyValues(
                        "uipath.orchestrator.base-url=" + base,
                        "uipath.orchestrator.token-uri=" + base + "/identity_/connect/token",
                        "uipath.orchestrator.client-id=id",
                        "uipath.orchestrator.client-secret=secret",
                        "uipath.orchestrator.scopes=OR.Default",
                        "uipath.orchestrator.organization-unit-id=1")
                .run(ctx -> {
                    AccountApi api = ctx.getBean(AccountApi.class);
                    api.accountAuthenticate(null);
                    assertThat(orgUnitHeader.get()).isEqualTo("1");

                    OrchestratorContext.run(java.util.List.of("OR.Queues", "OR.Queues.Write"), "99",
                            () -> api.accountAuthenticate(null));
                    assertThat(orgUnitHeader.get()).isEqualTo("99");

                    api.accountAuthenticate(null);
                    assertThat(orgUnitHeader.get()).isEqualTo("1");

                    assertThat(tokenRequests).hasSize(2);
                    assertThat(tokenRequests.get(0)).contains("scope=OR.Default");
                    assertThat(tokenRequests.get(1)).contains("scope=OR.Queues+OR.Queues.Write");
                });
    }

    @Test
    void explicitFolderWinsOverConfiguredDefault() {
        var headers = new org.springframework.http.HttpHeaders();
        headers.set("X-UIPATH-OrganizationUnitId", "77");

        OrchestratorAutoConfiguration.applyOrganizationUnit(headers, "1");
        assertThat(headers.getFirst("X-UIPATH-OrganizationUnitId")).isEqualTo("77");

        OrchestratorContext.run(null, "99",
                () -> OrchestratorAutoConfiguration.applyOrganizationUnit(headers, "1"));
        assertThat(headers.getFirst("X-UIPATH-OrganizationUnitId")).isEqualTo("99");
    }

    @Test
    void addQueueItemUsesFolderAndQueueScope() {
        String base = "http://localhost:" + server.getAddress().getPort();
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(OrchestratorAutoConfiguration.class))
                .withPropertyValues(
                        "uipath.orchestrator.base-url=" + base,
                        "uipath.orchestrator.token-uri=" + base + "/identity_/connect/token",
                        "uipath.orchestrator.client-id=id",
                        "uipath.orchestrator.client-secret=secret",
                        "uipath.orchestrator.organization-unit-id=1")
                .run(ctx -> {
                    var item = new ch.pf.uipath.orchestrator.client.model.QueueItemDataDto();
                    item.setName("MyQueue");
                    item.setReference("ref-1");
                    var created = ctx.getBean(ch.pf.uipath.orchestrator.client.QueueService.class)
                            .addQueueItem(ch.pf.uipath.orchestrator.client.domain.UiPathFolder.of(55), item);

                    assertThat(created.getId()).isEqualTo(7L);
                    assertThat(orgUnitHeader.get()).isEqualTo("55");
                    assertThat(tokenRequests.get(0)).contains("scope=OR.Queues");
                    assertThat(queueRequestBody.get()).contains("\"itemData\"").contains("MyQueue");
                });
    }

    @Test
    void addQueueItemRetriesOnceOnUnauthorizedAndValidatesName() {
        String base = "http://localhost:" + server.getAddress().getPort();
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(OrchestratorAutoConfiguration.class))
                .withPropertyValues(
                        "uipath.orchestrator.base-url=" + base,
                        "uipath.orchestrator.token-uri=" + base + "/identity_/connect/token",
                        "uipath.orchestrator.client-id=id",
                        "uipath.orchestrator.client-secret=secret")
                .run(ctx -> {
                    var service = ctx.getBean(ch.pf.uipath.orchestrator.client.QueueService.class);
                    var folder = ch.pf.uipath.orchestrator.client.domain.UiPathFolder.of(5);

                    org.assertj.core.api.Assertions.assertThatIllegalArgumentException().isThrownBy(
                            () -> service.addQueueItem(folder,
                                    new ch.pf.uipath.orchestrator.client.model.QueueItemDataDto()));

                    var item = new ch.pf.uipath.orchestrator.client.model.QueueItemDataDto();
                    item.setName("MyQueue");
                    failFirstQueueCall.set(true);
                    assertThat(service.addQueueItem(folder, item).getId()).isEqualTo(7L);
                    assertThat(tokenRequests).hasSize(2);
                });
    }

    @Test
    void backsOffWithoutBaseUrl() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(OrchestratorAutoConfiguration.class))
                .run(ctx -> assertThat(ctx).doesNotHaveBean(AccountApi.class));
    }

    @Test
    void webhookRegistrationFailureDoesNotFailStartupRunner() {
        var subscriber = new UiPathWebhookSubscriber(null, "test", URI.create("https://example.test"), "secret", false) {
            @Override
            public void register() {
                throw new IllegalStateException("registration failed");
            }
        };
        var runner = new OrchestratorAutoConfiguration().orchestratorWebhookRegistration(subscriber);

        assertThatCode(() -> runner.run(new DefaultApplicationArguments())).doesNotThrowAnyException();
    }
}
