package ch.pf.rpabridge;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("rpa")
public record RpaProperties(String queueName, long folderId,
        @DefaultValue("4h") Duration timeout, @DefaultValue("30d") Duration retention) {
}
