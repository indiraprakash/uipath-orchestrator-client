package ch.pf.messaging;

import jakarta.jms.ConnectionFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jms.autoconfigure.DefaultJmsListenerContainerFactoryConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.jms.config.DefaultJmsListenerContainerFactory;
import org.springframework.util.Assert;

@AutoConfiguration(afterName = {
        "org.springframework.boot.artemis.autoconfigure.ArtemisAutoConfiguration",
        "org.springframework.boot.jms.autoconfigure.JmsAutoConfiguration"})
@EnableConfigurationProperties(JmsMessagingProperties.class)
public class JmsMessagingAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    ReplySender pfReplySender(ConnectionFactory connectionFactory) {
        return new ReplySender(connectionFactory);
    }

    @Bean
    DefaultJmsListenerContainerFactory pfJmsListenerContainerFactory(
            DefaultJmsListenerContainerFactoryConfigurer configurer, ConnectionFactory connectionFactory) {
        var factory = new DefaultJmsListenerContainerFactory();
        configurer.configure(factory, connectionFactory);
        factory.setSessionTransacted(true);
        return factory;
    }

    @Bean
    @ConditionalOnBean(InboundMessageHandler.class)
    @ConditionalOnProperty("pf.jms.request-queue")
    RequestListener pfRequestListener(InboundMessageHandler handler, ConnectionFactory connectionFactory,
            JmsMessagingProperties properties) {
        Assert.hasText(properties.deadLetterQueue(), "pf.jms.dead-letter-queue is required");
        return new RequestListener(handler, connectionFactory, properties.deadLetterQueue());
    }
}
