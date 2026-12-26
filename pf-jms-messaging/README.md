# pf-jms-messaging

Request and reply handling for ActiveMQ Artemis on Spring Boot 4. No UiPath or business logic.

## Use

1. Add the dependency `ch.pf.messaging:pf-jms-messaging`.
2. Provide one `InboundMessageHandler` bean. It must be idempotent.
3. Send replies with `ReplySender`, from your outbox sender.

```yaml
spring:
  artemis:
    mode: native
    broker-url: tcp://broker:61617?sslEnabled=true&verifyHost=true&keyStorePath=...&trustStorePath=...
pf:
  jms:
    request-queue: rpa.requests
    dead-letter-queue: rpa.requests.dlq
    concurrency: 1
```

Keep TLS passwords in your secret store, not in the repository.

## Broker settings

Set delayed redelivery for the request queue in `broker.xml`, otherwise a short outage sends
valid messages to the dead-letter address.

```xml
<address-setting match="rpa.requests">
  <redelivery-delay>30000</redelivery-delay>
  <redelivery-delay-multiplier>2</redelivery-delay-multiplier>
  <max-redelivery-delay>300000</max-redelivery-delay>
  <max-delivery-attempts>40</max-delivery-attempts>
  <dead-letter-address>rpa.requests.dlq</dead-letter-address>
</address-setting>
```

## Limits

- Duplicate detection only covers IDs still in the broker's cache. Receivers must also ignore repeated `replyId`s.
- Redelivery and several application instances can change message order.
