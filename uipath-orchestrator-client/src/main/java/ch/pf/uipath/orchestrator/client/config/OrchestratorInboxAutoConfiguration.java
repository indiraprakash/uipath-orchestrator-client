package ch.pf.uipath.orchestrator.client.config;

import ch.pf.uipath.orchestrator.client.webhook.InboxScheduler;
import ch.pf.uipath.orchestrator.client.webhook.JdbcInboxPublisher;
import ch.pf.uipath.orchestrator.client.webhook.QueueItemEventListener;
import java.time.Duration;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Opt-in PostgreSQL inbox. Replaces the default event publisher, so it must run first. */
@AutoConfiguration(before = OrchestratorAutoConfiguration.class)
@ConditionalOnClass(name = "org.springframework.jdbc.core.simple.JdbcClient")
@ConditionalOnProperty(prefix = "uipath.orchestrator", name = {"base-url", "inbox.enabled"})
public class OrchestratorInboxAutoConfiguration {

    @Bean
    JdbcInboxPublisher orchestratorInboxPublisher(DataSource dataSource,
            PlatformTransactionManager transactionManager, ObjectProvider<JsonMapper> json,
            ObjectProvider<QueueItemEventListener> listeners,
            @Value("${uipath.orchestrator.inbox.max-attempts:20}") int maxAttempts) {
        return new JdbcInboxPublisher(JdbcClient.create(dataSource), new TransactionTemplate(transactionManager),
                json.getIfAvailable(() -> JsonMapper.builder().build()),
                listeners.orderedStream().toList(), maxAttempts);
    }

    @Bean
    InboxScheduler orchestratorInboxScheduler(JdbcInboxPublisher inbox,
            @Value("${uipath.orchestrator.inbox.interval:1s}") Duration interval,
            @Value("${uipath.orchestrator.inbox.retention:30d}") Duration retention) {
        return new InboxScheduler(inbox, interval, retention);
    }
}
