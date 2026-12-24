package ch.pf.uipath.orchestrator.client.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.pf.uipath.orchestrator.client.QueueService;
import ch.pf.uipath.orchestrator.client.config.OrchestratorAutoConfiguration;
import ch.pf.uipath.orchestrator.client.domain.UiPathFolder;
import ch.pf.uipath.orchestrator.client.exception.UiPathConflictException;
import ch.pf.uipath.orchestrator.client.model.QueueItemDataDto;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Runs against a real tenant, only when UIPATH_BASE_URL is set. Needs an external application with the scopes
 * OR.Queues and OR.Queues.Read, a folder and a queue. Start it with {@code mvn verify} and the environment:
 * UIPATH_BASE_URL, UIPATH_TOKEN_URI, UIPATH_CLIENT_ID, UIPATH_CLIENT_SECRET, UIPATH_FOLDER_ID, UIPATH_QUEUE.
 * The queue should have "Enforce unique reference" enabled for the conflict check.
 */
@EnabledIfEnvironmentVariable(named = "UIPATH_BASE_URL", matches = ".+")
class RealOrchestratorIT {

    private static String env(String name) {
        return System.getenv(name);
    }

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(OrchestratorAutoConfiguration.class))
                .withPropertyValues(
                        "uipath.orchestrator.base-url=" + env("UIPATH_BASE_URL"),
                        "uipath.orchestrator.token-uri=" + env("UIPATH_TOKEN_URI"),
                        "uipath.orchestrator.client-id=" + env("UIPATH_CLIENT_ID"),
                        "uipath.orchestrator.client-secret=" + env("UIPATH_CLIENT_SECRET"));
    }

    private static QueueItemDataDto item(String reference) {
        var data = new QueueItemDataDto();
        data.setName(env("UIPATH_QUEUE"));
        data.setReference(reference);
        return data;
    }

    @Test
    void addsQueueItemAndRejectsDuplicateReference() {
        var folder = UiPathFolder.of(Long.parseLong(env("UIPATH_FOLDER_ID")));
        String reference = "it-" + UUID.randomUUID();
        runner().run(ctx -> {
            var service = ctx.getBean(QueueService.class);

            var created = service.addQueueItem(folder, item(reference));
            assertThat(created.getId()).isPositive();
            assertThat(created.getReference()).isEqualTo(reference);

            var duplicate = item(reference);
            assertThatThrownBy(() -> service.addQueueItem(folder, duplicate))
                    .isInstanceOf(UiPathConflictException.class);
        });
    }
}
