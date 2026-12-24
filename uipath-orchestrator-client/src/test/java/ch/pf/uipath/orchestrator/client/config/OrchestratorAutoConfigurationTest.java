package ch.pf.uipath.orchestrator.client.config;

import static org.assertj.core.api.Assertions.assertThat;

import ch.pf.uipath.orchestrator.client.OrchestratorClientFactory;
import ch.pf.uipath.orchestrator.client.api.AccountApi;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.client.RestClient;

class OrchestratorAutoConfigurationTest {

    private HttpServer server;
    private final AtomicReference<String> authHeader = new AtomicReference<>();
    private final AtomicReference<String> orgUnitHeader = new AtomicReference<>();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/identity_/connect/token", ex -> {
            byte[] body = """
                    {"access_token":"tok-123","token_type":"Bearer","expires_in":3600}"""
                    .getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, body.length);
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
                    assertThat(ctx).hasSingleBean(OrchestratorClientFactory.class);
                    assertThat(ctx).hasBean("orchestratorRestClient");
                    assertThat(ctx).hasSingleBean(AccountApi.class);
                    ctx.getBean(AccountApi.class).accountAuthenticate(null);
                    assertThat(authHeader.get()).isEqualTo("Bearer tok-123");
                    assertThat(orgUnitHeader.get()).isEqualTo("42");
                });
    }

    @Test
    void backsOffWithoutBaseUrl() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(OrchestratorAutoConfiguration.class))
                .run(ctx -> assertThat(ctx).doesNotHaveBean(RestClient.class));
    }
}
