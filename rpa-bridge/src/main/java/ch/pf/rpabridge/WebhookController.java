package ch.pf.rpabridge;

import ch.pf.uipath.orchestrator.client.webhook.InvalidWebhookSignatureException;
import ch.pf.uipath.orchestrator.client.webhook.QueueItemWebhookHandler;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class WebhookController {

    private final QueueItemWebhookHandler handler;

    WebhookController(QueueItemWebhookHandler handler) {
        this.handler = handler;
    }

    @PostMapping("/webhooks/uipath")
    ResponseEntity<Void> receive(@RequestBody byte[] body,
            @RequestHeader(name = "X-UiPath-Signature", required = false) String signature) {
        handler.handle(body, signature);
        return ResponseEntity.accepted().build();
    }

    @ExceptionHandler(InvalidWebhookSignatureException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    void invalidSignature() {
    }
}
