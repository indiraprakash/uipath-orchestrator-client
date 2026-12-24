package ch.pf.uipath.orchestrator.client;

import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

/** Creates proxies for the generated Orchestrator API interfaces. */
public final class OrchestratorClientFactory {

    private final HttpServiceProxyFactory proxyFactory;

    public OrchestratorClientFactory(RestClient restClient) {
        this.proxyFactory = HttpServiceProxyFactory
                .builderFor(RestClientAdapter.create(restClient))
                .build();
    }

    public <T> T create(Class<T> apiType) {
        return proxyFactory.createClient(apiType);
    }
}
