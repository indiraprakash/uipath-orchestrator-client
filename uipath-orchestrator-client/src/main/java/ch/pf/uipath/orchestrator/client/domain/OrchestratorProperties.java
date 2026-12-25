package ch.pf.uipath.orchestrator.client.domain;

import jakarta.validation.constraints.NotBlank;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("uipath.orchestrator")
public record OrchestratorProperties(
        @NotBlank String baseUrl,
        @NotBlank String tokenUri,
        @NotBlank String clientId,
        @NotBlank String clientSecret,
        @DefaultValue("OR.Default") List<String> scopes,
        String organizationUnitId,
        @DefaultValue("5s") Duration connectTimeout,
        @DefaultValue("30s") Duration readTimeout,
        @DefaultValue Webhook webhook,
        @DefaultValue Reconciliation reconciliation,
        @DefaultValue Deduplication deduplication) {

    /** Secrets are left out on purpose. */
    @Override
    public String toString() {
        return "OrchestratorProperties[baseUrl=%s, clientId=%s, scopes=%s]".formatted(baseUrl, clientId, scopes);
    }

    /**
     * @param url              public URL of this application's webhook endpoint, as called by the Orchestrator
     * @param secret           shared secret used to verify {@code X-UiPath-Signature}; enables the receiving side
     * @param register         create/update the webhook in the Orchestrator at startup (needs {@code url})
     * @param allowInsecureSsl let the Orchestrator call an endpoint with an untrusted certificate
     */
    public record Webhook(
            @DefaultValue("ipa-queue-item-events") String name,
            URI url,
            String secret,
            @DefaultValue("false") boolean register,
            @DefaultValue("false") boolean allowInsecureSsl) {

        @Override
        public String toString() {
            return "Webhook[name=%s, url=%s, register=%s]".formatted(name, url, register);
        }
    }

    /**
     * @param enabled      poll pending queue items to recover lost webhook events; needs a
     *                     {@code PendingQueueItemSource} bean
     * @param initialDelay wait after startup before the first run
     * @param interval     delay between the end of one run and the start of the next
     */
    public record Reconciliation(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("1m") Duration initialDelay,
            @DefaultValue("5m") Duration interval) {
    }

    /** Limits of the default in-memory event de-duplication. */
    public record Deduplication(
            @DefaultValue("24h") Duration ttl,
            @DefaultValue("10000") int maxEntries) {
    }
}
