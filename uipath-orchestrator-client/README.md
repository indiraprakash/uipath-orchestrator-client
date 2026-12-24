# uipath-orchestrator-client

Spring Boot 4 client for the UiPath Orchestrator API. The API interfaces and models are generated from
`src/main/resources/swagger.json` at build time (`@HttpExchange` interfaces in
`ch.pf.uipath.orchestrator.client.api`) and registered as beans by auto-configuration.

## Configuration

```yaml
uipath.orchestrator:
  base-url: https://<orchestrator-host>
  token-uri: https://<orchestrator-host>/identity/connect/token
  client-id: ...
  client-secret: ...
  scopes: [OR.Execution, OR.Jobs]   # default: OR.Default
  organization-unit-id: "123"       # optional, sent as X-UIPATH-OrganizationUnitId
  connect-timeout: 5s
  read-timeout: 30s
```

The auto-configuration is active only when `uipath.orchestrator.base-url` is set.
Inject the API you need, e.g. `JobsApi`.

## Authentication model: shared service identity

The library authenticates with the OAuth2 **client-credentials** grant using one external
application (`client-id`/`client-secret`). The token is cached and refreshed automatically and is
**shared by all callers in the application**.

Consequences:

- All Orchestrator calls run as the configured service identity, regardless of which end user
  triggered them. Orchestrator permissions and audit logs reflect that identity only.
- The consuming application is responsible for authorising its own users before calling the client.
- The scopes and organization unit (folder) default to the properties and can be overridden per call (below).

Per-user credentials are not supported.

## Per-call scopes and organization unit

`scopes` and `organization-unit-id` are defaults. Override them for a block of calls, e.g. to add a
queue item in another folder:

```java
OrchestratorContext.run(List.of("OR.Queues", "OR.Queues.Write"), "4711",
        () -> queuesApi.queuesAddQueueItem(...));
```

- A folder ID passed as a method argument overrides the configured default; a context value overrides both.
- Either value may be `null` to keep the outer block's value or the default. Blocks can be nested; the previous values are restored.
- A separate token is requested and cached per distinct scope set. The scopes must be granted to the
  external application in UiPath.
- The context is thread-bound: it is not visible to threads started inside the block, and `@Async`
  or reactive code must set it on the executing thread.

## Queue item webhooks

The library verifies and converts Orchestrator webhook events and can register the webhook. It does not
provide the HTTP endpoint; the application owns its controller.

```yaml
uipath.orchestrator.webhook:
  url: https://my-app.example/uipath/webhook   # public URL the Orchestrator calls
  secret: ...                                  # enables verification; also sent when registering
  register: true                               # create/update the webhook at startup (default false)
  allow-insecure-ssl: false
```

- **Registration** (`register: true`) creates or updates one webhook for `url` with the events
  `queueItem.added`, `transactionStarted`, `transactionCompleted`, `transactionFailed` and
  `transactionAbandoned`. It is idempotent, needs the `OR.Webhooks` scope and fails startup on error.
- **Receiving**: pass the raw body bytes and the `X-UiPath-Signature` header to `QueueItemWebhookHandler`,
  which calls every `QueueItemEventListener` bean once per queue item.

```java
@PostMapping("/uipath/webhook")
ResponseEntity<Void> receive(@RequestBody byte[] body,
        @RequestHeader(value = UiPathWebhookSignatureVerifier.SIGNATURE_HEADER, required = false) String signature) {
    try {
        handler.handle(body, signature);
    } catch (InvalidWebhookSignatureException e) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    }
    return ResponseEntity.accepted().build();
}

@Bean
QueueItemEventListener listener() {
    return event -> { /* e.g. correlate a Camunda message using event.reference() */ };
}
```

- Take the body as `byte[]`: the signature covers the exact bytes. Do not re-serialise before verifying.
- Unknown event types are ignored, so authentic requests can always be answered with 202. A failed delivery
  disables the webhook in the Orchestrator for one hour, and missed events are not replayed.
- Delivery is at-least-once: de-duplicate on `event.eventId()`. Keep listeners fast or hand off the work.

## Reliable event delivery

UiPath never replays webhooks and disables a webhook for one hour after a failed delivery, so events can be lost.

- **De-duplication**: every event is claimed by `queueItem:{id}:{status}` before listeners run. A repeated webhook or a reconciled event is delivered once. If a listener throws, the claim is released so a redelivery can succeed. The default `InMemoryEventDeduplicator` is per instance (`deduplication.ttl=24h`, `deduplication.max-entries=10000`). With several pods, define your own shared `EventDeduplicator` bean (for example database-backed).
- **Reconciliation**: set `uipath.orchestrator.reconciliation.enabled=true` and provide a `PendingQueueItemSource` bean returning the queue items you still wait for (`PendingQueueItem(folder, id)`). Every `reconciliation.interval` (default `5m`, first run after `initial-delay=1m`) each item is read from Orchestrator and Successful, Failed and Abandoned items are published as events through the same de-duplicating path. Other statuses are ignored.
- Reconciliation runs on every instance; the de-duplicator keeps it idempotent.
