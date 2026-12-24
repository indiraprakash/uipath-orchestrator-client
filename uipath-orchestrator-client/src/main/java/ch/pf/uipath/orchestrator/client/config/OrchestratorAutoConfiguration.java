package ch.pf.uipath.orchestrator.client.config;

import ch.pf.uipath.orchestrator.client.OrchestratorClientFactory;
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
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.client.OAuth2ClientHttpRequestInterceptor;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.web.client.RestClient;

@AutoConfiguration
@ConditionalOnProperty(prefix = "uipath.orchestrator", name = "base-url")
@EnableConfigurationProperties(OrchestratorProperties.class)
@ImportHttpServices(group = OrchestratorAutoConfiguration.GROUP,
        basePackages = "ch.pf.uipath.orchestrator.client.api", clientType = HttpServiceGroup.ClientType.REST_CLIENT)
public class OrchestratorAutoConfiguration {

    static final String GROUP = "uipath-orchestrator";
    static final String REGISTRATION_ID = "uipath-orchestrator";
    static final String ORG_UNIT_HEADER = "X-UIPATH-OrganizationUnitId";

    @Bean
    @ConditionalOnMissingBean(name = "orchestratorAuthorizedClientManager")
    OAuth2AuthorizedClientManager orchestratorAuthorizedClientManager(OrchestratorProperties props) {
        ClientRegistration registration = ClientRegistration.withRegistrationId(REGISTRATION_ID)
                .clientId(props.clientId())
                .clientSecret(props.clientSecret())
                .tokenUri(props.tokenUri())
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .scope(props.scopes())
                .build();
        var repository = new InMemoryClientRegistrationRepository(registration);
        var manager = new AuthorizedClientServiceOAuth2AuthorizedClientManager(
                repository, new InMemoryOAuth2AuthorizedClientService(repository));
        manager.setAuthorizedClientProvider(
                OAuth2AuthorizedClientProviderBuilder.builder().clientCredentials().build());
        return manager;
    }

    @Bean
    @ConditionalOnMissingBean(name = "orchestratorRestClient")
    RestClient orchestratorRestClient(OrchestratorProperties props,
            OAuth2AuthorizedClientManager orchestratorAuthorizedClientManager) {
        RestClient.Builder builder = RestClient.builder();
        customize(builder, props, orchestratorAuthorizedClientManager);
        return builder.build();
    }

    @Bean
    RestClientHttpServiceGroupConfigurer orchestratorServiceGroupConfigurer(OrchestratorProperties props,
            OAuth2AuthorizedClientManager orchestratorAuthorizedClientManager) {
        return groups -> groups.filterByName(GROUP)
                .forEachClient((group, builder) -> customize(builder, props, orchestratorAuthorizedClientManager));
    }

    private static void customize(RestClient.Builder builder, OrchestratorProperties props,
            OAuth2AuthorizedClientManager manager) {
        var settings = HttpClientSettings.defaults()
                .withConnectTimeout(props.connectTimeout())
                .withReadTimeout(props.readTimeout());
        var oauth = new OAuth2ClientHttpRequestInterceptor(manager);
        oauth.setClientRegistrationIdResolver(request -> REGISTRATION_ID);
        builder.baseUrl(props.baseUrl())
                .requestFactory(ClientHttpRequestFactoryBuilder.detect().build(settings))
                .requestInterceptor(oauth);
        if (props.organizationUnitId() != null) {
            builder.defaultHeader(ORG_UNIT_HEADER, props.organizationUnitId());
        }
    }

    @Bean
    @ConditionalOnMissingBean
    OrchestratorClientFactory orchestratorClientFactory(RestClient orchestratorRestClient) {
        return new OrchestratorClientFactory(orchestratorRestClient);
    }
}
