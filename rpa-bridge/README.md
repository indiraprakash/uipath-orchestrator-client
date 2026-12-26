# rpa-bridge

Artemis request -> UiPath queue item -> webhook -> Artemis reply.

## Build

    (cd ../uipath-orchestrator-client && mvn install)
    (cd ../pf-jms-messaging && mvn install)
    mvn verify        # the test needs Docker

## Request and reply

    <request><requestId>R-1</requestId><customer>42</customer></request>
    <reply><replyId>R-1:FINAL</replyId><requestId>R-1</requestId><status>COMPLETED</status></reply>

`JMSReplyTo` is required. Statuses: ACCEPTED, COMPLETED, FAILED, TIMED_OUT.

## Assumptions to confirm

- `requestId` is unique and stays the same when a request is resent.
- The queue enforces unique references and has automatic retry disabled.
- TIMED_OUT is final. A later robot result is logged, not replied to.
- The sender ignores a repeated `replyId`.
