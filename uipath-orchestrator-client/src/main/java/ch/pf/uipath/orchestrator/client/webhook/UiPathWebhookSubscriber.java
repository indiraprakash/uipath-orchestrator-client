package ch.pf.uipath.orchestrator.client.webhook;

import ch.pf.uipath.orchestrator.client.OrchestratorContext;
import ch.pf.uipath.orchestrator.client.api.WebhooksApi;
import ch.pf.uipath.orchestrator.client.model.WebhookDto;
import ch.pf.uipath.orchestrator.client.model.WebhookEventDto;
import ch.pf.uipath.orchestrator.client.exception.UiPathPermanentException;
import java.net.URI;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Creates or updates the Orchestrator webhook that delivers queue item events to this application. */
public class UiPathWebhookSubscriber {

    private static final Logger log = LoggerFactory.getLogger(UiPathWebhookSubscriber.class);

    static final Set<String> SCOPES = Set.of("OR.Webhooks");

    private final WebhooksApi webhooksApi;
    private final String name;
    private final URI url;
    private final String secret;
    private final boolean allowInsecureSsl;

    public UiPathWebhookSubscriber(WebhooksApi webhooksApi, String name, URI url, String secret,
            boolean allowInsecureSsl) {
        this.webhooksApi = webhooksApi;
        this.name = name;
        this.url = url;
        this.secret = secret;
        this.allowInsecureSsl = allowInsecureSsl;
    }

    /** Idempotent: does nothing when a webhook for the URL already has the wanted settings. */
    public void register() {
        OrchestratorContext.run(SCOPES, null, this::registerInternal);
    }

    private void registerInternal() {
        List<WebhookDto> existing = findByUrl();

        WebhookDto wanted = new WebhookDto(name, url, true, false, allowInsecureSsl);
        wanted.setSecret(secret);
        wanted.setEvents(Arrays.stream(QueueItemEventType.values())
                .map(t -> new WebhookEventDto(t.eventType())).toList());

        if (existing.isEmpty()) {
            webhooksApi.webhooksPost(wanted);
            log.info("UiPath webhook '{}' created for {}", name, url);
            removeDuplicates();
        } else if (!matches(existing.getFirst())) {
            webhooksApi.webhooksPutById(existing.getFirst().getId(), wanted);
            log.info("UiPath webhook '{}' updated for {}", name, url);
        } else {
            log.info("UiPath webhook for {} is up to date", url);
        }
    }

    private List<WebhookDto> findByUrl() {
        String filter = "Url eq '" + url.toString().replace("'", "''") + "'";
        var response = webhooksApi.webhooksGet(null, filter, null, null, null, null, null).getBody();
        if (response == null) {
            return List.of();
        }
        return response.getValue().stream().filter(w -> url.equals(w.getUrl()) && w.getId() != null)
                .sorted(Comparator.comparingLong(w -> w.getId())).toList();
    }

    /**
     * Several instances starting together can all see "no webhook" and each create one. After creating, every
     * instance re-reads and deletes all but the one with the lowest id, so the result converges to a single webhook.
     * A delete that fails with 404 was already done by another instance.
     */
    private void removeDuplicates() {
        List<WebhookDto> all = findByUrl();
        for (WebhookDto duplicate : all.stream().skip(1).toList()) {
            try {
                webhooksApi.webhooksDeleteById(duplicate.getId());
                log.warn("Removed duplicate UiPath webhook {} for {}", duplicate.getId(), url);
            } catch (UiPathPermanentException e) {
                if (e.getStatusCode() != 404) {
                    throw e;
                }
            }
        }
    }

    private boolean matches(WebhookDto w) {
        Set<String> wantedEvents = Arrays.stream(QueueItemEventType.values())
                .map(QueueItemEventType::eventType).collect(Collectors.toSet());
        Set<String> actualEvents = w.getEvents().stream().map(WebhookEventDto::getEventType)
                .collect(Collectors.toSet());
        return Boolean.TRUE.equals(w.getEnabled())
                && Boolean.TRUE.equals(w.getAllowInsecureSsl()) == allowInsecureSsl
                && !Boolean.TRUE.equals(w.getSubscribeToAllEvents())
                && Objects.equals(secret, w.getSecret())
                && wantedEvents.equals(actualEvents);
    }
}
