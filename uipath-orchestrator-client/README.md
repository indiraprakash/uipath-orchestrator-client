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
