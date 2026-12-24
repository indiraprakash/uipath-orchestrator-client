package ch.pf.uipath.orchestrator.client.webhook;

/** The {@code X-UiPath-Signature} header is missing or does not match the request body. */
public class InvalidWebhookSignatureException extends RuntimeException {

    public InvalidWebhookSignatureException() {
        super("Invalid or missing X-UiPath-Signature");
    }
}
