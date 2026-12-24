package ch.pf.uipath.orchestrator.client.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.pf.uipath.orchestrator.client.QueueService;
import ch.pf.uipath.orchestrator.client.config.OrchestratorAutoConfiguration;
import ch.pf.uipath.orchestrator.client.domain.UiPathFolder;
import ch.pf.uipath.orchestrator.client.model.QueueItemDataDto;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class UiPathExceptionMappingTest {

    private HttpServer server;
    private final AtomicInteger queueStatus = new AtomicInteger(500);
    private final AtomicInteger queueCalls = new AtomicInteger();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/token", ex -> {
            byte[] body = "{\"access_token\":\"t\",\"token_type\":\"Bearer\",\"expires_in\":3600}"
                    .getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.createContext("/odata/Queues/UiPathODataSvc.AddQueueItem", ex -> {
            queueCalls.incrementAndGet();
            byte[] body = "{\"message\":\"nope\"}".getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(queueStatus.get(), body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private ApplicationContextRunner runner(int apiPort) {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(OrchestratorAutoConfiguration.class))
                .withPropertyValues("uipath.orchestrator.base-url=http://localhost:" + apiPort,
                        "uipath.orchestrator.token-uri=http://localhost:" + server.getAddress().getPort() + "/token",
                        "uipath.orchestrator.client-id=id", "uipath.orchestrator.client-secret=secret");
    }

    private static QueueItemDataDto item() {
        var item = new QueueItemDataDto();
        item.setName("Q");
        return item;
    }

    @ParameterizedTest
    @CsvSource({"500,true", "503,true", "429,true", "408,true", "400,false", "403,false", "404,false",
            "422,false"})
    void classifiesByStatus(int status, boolean retryable) {
        queueStatus.set(status);
        runner(server.getAddress().getPort()).run(ctx -> {
            var service = ctx.getBean(QueueService.class);
            var folder = UiPathFolder.of(5);
            var data = item();
            assertThatThrownBy(() -> service.addQueueItem(folder, data))
                    .isInstanceOfSatisfying(UiPathException.class, e -> {
                        assertThat(e.isRetryable()).isEqualTo(retryable);
                        assertThat(e.getStatusCode()).isEqualTo(status);
                        assertThat(e.getResponseBody()).contains("nope");
                    });
        });
    }

    @Test
    void conflictIsPermanentAndNotRetried() {
        queueStatus.set(409);
        runner(server.getAddress().getPort()).run(ctx -> {
            var service = ctx.getBean(QueueService.class);
            var folder = UiPathFolder.of(5);
            var data = item();
            assertThatThrownBy(() -> service.addQueueItem(folder, data))
                    .isInstanceOf(UiPathConflictException.class)
                    .isInstanceOf(UiPathPermanentException.class);
            assertThat(queueCalls.get()).isEqualTo(1);
        });
    }

    @Test
    void persistent401IsPermanentAfterOneRetry() {
        queueStatus.set(401);
        runner(server.getAddress().getPort()).run(ctx -> {
            var service = ctx.getBean(QueueService.class);
            var folder = UiPathFolder.of(5);
            var data = item();
            assertThatThrownBy(() -> service.addQueueItem(folder, data))
                    .isInstanceOfSatisfying(UiPathPermanentException.class,
                            e -> assertThat(e.getStatusCode()).isEqualTo(401));
            assertThat(queueCalls.get()).isEqualTo(2);
        });
    }

    @Test
    void connectionFailureIsRetryable() throws IOException {
        int closedPort;
        try (var s = new ServerSocket(0)) {
            closedPort = s.getLocalPort();
        }
        runner(closedPort).run(ctx -> {
            var service = ctx.getBean(QueueService.class);
            var folder = UiPathFolder.of(5);
            var data = item();
            assertThatThrownBy(() -> service.addQueueItem(folder, data))
                    .isInstanceOfSatisfying(UiPathRetryableException.class, e -> {
                        assertThat(e.getStatusCode()).isZero();
                        assertThat(e.getCause()).isNotNull();
                    });
        });
    }
}
