package dev.hozaifa.iso8583.auth;

/**
 * Raised when a message cannot be reduced to an {@link AuthorizationKey}, because a data
 * element the key is built from is absent.
 *
 * <p>Separate from a parse failure: the message was well formed and the link is healthy.
 * What is wrong is that this dialect does not carry a field the deduplication depends on,
 * which is a configuration problem to fix once, not traffic to drop.
 */
public class UnkeyableMessageException extends RuntimeException {

    public UnkeyableMessageException(String message) {
        super(message);
    }
}
