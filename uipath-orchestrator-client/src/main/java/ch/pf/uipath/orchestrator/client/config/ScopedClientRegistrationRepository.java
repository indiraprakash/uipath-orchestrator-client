package ch.pf.uipath.orchestrator.client.config;

import ch.pf.uipath.orchestrator.client.domain.OrchestratorProperties;

import java.util.Arrays;
import java.util.Collection;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;

/** Creates one client-credentials registration per distinct scope set, so tokens are cached per scope set. */
final class ScopedClientRegistrationRepository implements ClientRegistrationRepository {

    private static final String PREFIX = "uipath-orchestrator:";

    private final OrchestratorProperties props;
    private final Map<String, ClientRegistration> registrations = new ConcurrentHashMap<>();

    ScopedClientRegistrationRepository(OrchestratorProperties props) {
        this.props = props;
    }

    static String registrationId(Collection<String> scopes) {
        return PREFIX + String.join(" ", new TreeSet<>(scopes));
    }

    @Override
    public ClientRegistration findByRegistrationId(String registrationId) {
        if (registrationId == null || !registrationId.startsWith(PREFIX)) {
            return null;
        }
        return registrations.computeIfAbsent(registrationId, id -> {
            String[] scopes = id.substring(PREFIX.length()).split(" ");
            return ClientRegistration.withRegistrationId(id)
                    .clientId(props.clientId())
                    .clientSecret(props.clientSecret())
                    .tokenUri(props.tokenUri())
                    .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                    .scope(Arrays.asList(scopes))
                    .build();
        });
    }
}
