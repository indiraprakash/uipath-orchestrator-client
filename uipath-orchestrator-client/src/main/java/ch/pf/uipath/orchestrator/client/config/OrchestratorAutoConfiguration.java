package ch.pf.uipath.orchestrator.client.config;

import ch.pf.uipath.orchestrator.client.OrchestratorContext;
import java.time.Clock;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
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
import org.springframework.web.client.RestClient;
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
                    .requestInterceptor(oauth)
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
