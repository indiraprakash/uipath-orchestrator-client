package ch.pf.uipath.orchestrator.client.config;

import ch.pf.uipath.orchestrator.client.domain.OrchestratorProperties;

import ch.pf.uipath.orchestrator.client.OrchestratorContext;
import ch.pf.uipath.orchestrator.client.QueueService;
import ch.pf.uipath.orchestrator.client.api.QueuesApi;
import ch.pf.uipath.orchestrator.client.api.QueueItemsApi;
import ch.pf.uipath.orchestrator.client.api.WebhooksApi;
import ch.pf.uipath.orchestrator.client.webhook.EventDeduplicator;
import ch.pf.uipath.orchestrator.client.webhook.InMemoryEventDeduplicator;
import ch.pf.uipath.orchestrator.client.webhook.PendingQueueItemSource;
import ch.pf.uipath.orchestrator.client.webhook.QueueItemEventPublisher;
import ch.pf.uipath.orchestrator.client.webhook.QueueItemReconciler;
import ch.pf.uipath.orchestrator.client.webhook.QueueItemReconciliationScheduler;
import ch.pf.uipath.orchestrator.client.webhook.QueueItemEventListener;
import ch.pf.uipath.orchestrator.client.webhook.QueueItemWebhookHandler;
import ch.pf.uipath.orchestrator.client.webhook.UiPathWebhookSignatureVerifier;
import ch.pf.uipath.orchestrator.client.webhook.UiPathWebhookSubscriber;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.util.Assert;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
import java.time.Clock;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.context.annotation.Bean;
import org.springframework.web.client.support.RestClientHttpServiceGroupConfigurer;
import org.springframework.web.service.registry.HttpServiceGroup;
import org.springframework.web.service.registry.ImportHttpServices;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.InMemoryOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.ClientCredentialsOAuth2AuthorizedClientProvider;
import org.springframework.security.oauth2.client.endpoint.RestClientClientCredentialsTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.http.converter.FormHttpMessageConverter;
import java.io.IOException;
import org.springframework.web.client.RestClient;
import ch.pf.uipath.orchestrator.client.exception.UiPathExceptions;
import org.springframework.security.oauth2.client.web.client.OAuth2ClientHttpRequestInterceptor;

@AutoConfiguration
@ConditionalOnProperty(prefix = "uipath.orchestrator", name = "base-url")
@EnableConfigurationProperties(OrchestratorProperties.class)
@ImportHttpServices(group = OrchestratorAutoConfiguration.GROUP,
        basePackages = "ch.pf.uipath.orchestrator.client.api", clientType = HttpServiceGroup.ClientType.REST_CLIENT)
public class OrchestratorAutoConfiguration {

    static final String GROUP = "uipath-orchestrator";
    static final String ORG_UNIT_HEADER = "X-UIPATH-OrganizationUnitId";

    @Bean
    @ConditionalOnMissingBean
    QueueService orchestratorQueueService(QueuesApi queuesApi) {
        return new QueueService(queuesApi);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "uipath.orchestrator.webhook", name = "secret")
    UiPathWebhookSignatureVerifier orchestratorWebhookSignatureVerifier(OrchestratorProperties props) {
        return new UiPathWebhookSignatureVerifier(props.webhook().secret());
    }

    @Bean
    @ConditionalOnMissingBean
    EventDeduplicator orchestratorEventDeduplicator(OrchestratorProperties props) {
        return new InMemoryEventDeduplicator(props.deduplication().ttl(), props.deduplication().maxEntries());
    }

    @Bean
    @ConditionalOnMissingBean
    QueueItemEventPublisher orchestratorQueueItemEventPublisher(EventDeduplicator deduplicator,
            ObjectProvider<QueueItemEventListener> listeners) {
        return new QueueItemEventPublisher(deduplicator, listeners.orderedStream().toList());
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "uipath.orchestrator.webhook", name = "secret")
    QueueItemWebhookHandler orchestratorQueueItemWebhookHandler(UiPathWebhookSignatureVerifier verifier,
            ObjectProvider<JsonMapper> jsonMapper, QueueItemEventPublisher publisher) {
        JsonMapper mapper = jsonMapper.getIfAvailable(() -> JsonMapper.builder()
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build());
        return new QueueItemWebhookHandler(verifier, mapper, publisher);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(PendingQueueItemSource.class)
    QueueItemReconciler orchestratorQueueItemReconciler(QueueItemsApi queueItemsApi,
            PendingQueueItemSource source, QueueItemEventPublisher publisher) {
        return new QueueItemReconciler(queueItemsApi, source, publisher);
    }

    @Bean
    @ConditionalOnBean(QueueItemReconciler.class)
    @ConditionalOnProperty(prefix = "uipath.orchestrator.reconciliation", name = "enabled", havingValue = "true")
    QueueItemReconciliationScheduler orchestratorQueueItemReconciliationScheduler(
            QueueItemReconciler reconciler, OrchestratorProperties props) {
        return new QueueItemReconciliationScheduler(reconciler, props.reconciliation().initialDelay(),
                props.reconciliation().interval());
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "uipath.orchestrator.webhook", name = "register", havingValue = "true")
    UiPathWebhookSubscriber orchestratorWebhookSubscriber(OrchestratorProperties props, WebhooksApi webhooksApi) {
        var webhook = props.webhook();
        Assert.hasText(webhook.secret(), "uipath.orchestrator.webhook.secret is required to register the webhook");
        Assert.notNull(webhook.url(), "uipath.orchestrator.webhook.url is required to register the webhook");
        return new UiPathWebhookSubscriber(webhooksApi, webhook.name(), webhook.url(), webhook.secret(),
                webhook.allowInsecureSsl());
    }

    @Bean
    @ConditionalOnBean(UiPathWebhookSubscriber.class)
    ApplicationRunner orchestratorWebhookRegistration(UiPathWebhookSubscriber subscriber) {
        return args -> {
            try {
                subscriber.register();
            } catch (RuntimeException e) {
                LoggerFactory.getLogger(OrchestratorAutoConfiguration.class)
                        .error("UiPath webhook registration failed, the application starts without it", e);
            }
        };
    }

    @Bean
    RestClientHttpServiceGroupConfigurer orchestratorServiceGroupConfigurer(OrchestratorProperties props,
            ObjectProvider<RestClient.Builder> restClientBuilder, ObjectProvider<Clock> clock) {
        var oauth = oauthInterceptor(props, tokenRestClient(props, restClientBuilder.getIfAvailable()),
                clock.getIfAvailable(Clock::systemUTC)); // one instance, so all API clients share the token cache
        return groups -> groups.filterByName(GROUP).forEachClient((group, builder) -> {
            var settings = HttpClientSettings.defaults()
                    .withConnectTimeout(props.connectTimeout())
                    .withReadTimeout(props.readTimeout());
            builder.baseUrl(props.baseUrl())
                    .requestFactory(ClientHttpRequestFactoryBuilder.detect().build(settings))
                    .requestInterceptor((request, body, execution) -> {
                        try {
                            return execution.execute(request, body);
                        } catch (IOException e) {
                            throw UiPathExceptions.fromIoError(request.getMethod(), request.getURI(), e);
                        }
                    })
                    .requestInterceptor(oauth)
                    .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {
                        throw UiPathExceptions.fromResponse(request.getMethod(), request.getURI(), response);
                    })
                    .requestInterceptor((request, body, execution) -> {
                        applyOrganizationUnit(request.getHeaders(), props.organizationUnitId());
                        return execution.execute(request, body);
                    });
        });
    }

    /** Precedence: OrchestratorContext, then the method argument, then the configured default. */
    static void applyOrganizationUnit(HttpHeaders headers, String configured) {
        OrchestratorContext.organizationUnitId().ifPresentOrElse(
                id -> headers.set(ORG_UNIT_HEADER, id),
                () -> {
                    if (configured != null && headers.getFirst(ORG_UNIT_HEADER) == null) {
                        headers.set(ORG_UNIT_HEADER, configured);
                    }
                });
    }

    /**
     * Token requests use the application's {@code RestClient.Builder} when available (proxy, TLS, observability),
     * otherwise a plain client with the configured timeouts.
     */
    static RestClient tokenRestClient(OrchestratorProperties props, RestClient.Builder appBuilder) {
        RestClient.Builder builder;
        if (appBuilder != null) {
            builder = appBuilder.clone();
        } else {
            var settings = HttpClientSettings.defaults()
                    .withConnectTimeout(props.connectTimeout())
                    .withReadTimeout(props.readTimeout());
            builder = RestClient.builder().requestFactory(ClientHttpRequestFactoryBuilder.detect().build(settings));
        }
        var errorHandler = new OAuth2ErrorResponseErrorHandler();
        return builder
                .configureMessageConverters(converters -> converters
                        .addCustomConverter(new FormHttpMessageConverter())
                        .addCustomConverter(new OAuth2AccessTokenResponseHttpMessageConverter()))
                .defaultStatusHandler(HttpStatusCode::isError,
                        (request, response) -> errorHandler.handleError(request.getURI(), request.getMethod(), response))
                .build();
    }

    private static OAuth2ClientHttpRequestInterceptor oauthInterceptor(OrchestratorProperties props,
            RestClient tokenRestClient, Clock clock) {
        var repository = new ScopedClientRegistrationRepository(props);
        var service = new InMemoryOAuth2AuthorizedClientService(repository);
        var manager = new AuthorizedClientServiceOAuth2AuthorizedClientManager(repository, service);
        var tokenResponseClient = new RestClientClientCredentialsTokenResponseClient();
        tokenResponseClient.setRestClient(tokenRestClient);
        var provider = new ClientCredentialsOAuth2AuthorizedClientProvider();
        provider.setAccessTokenResponseClient(tokenResponseClient);
        provider.setClock(clock);
        manager.setAuthorizedClientProvider(provider);

        var principal = new AnonymousAuthenticationToken(GROUP, GROUP,
                AuthorityUtils.createAuthorityList("ROLE_SYSTEM"));
        var oauth = new OAuth2ClientHttpRequestInterceptor(manager);
        oauth.setClientRegistrationIdResolver(request -> ScopedClientRegistrationRepository
                .registrationId(OrchestratorContext.scopes().orElse(Set.copyOf(props.scopes()))));
        oauth.setPrincipalResolver(request -> principal);
        oauth.setAuthorizationFailureHandler(
                OAuth2ClientHttpRequestInterceptor.authorizationFailureHandler(service));
        return oauth;
    }
}
