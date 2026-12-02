package dev.hozaifa.iso8583.auth;

/**
 * What the idempotency layer did with a message, and what to send back.
 *
 * <p>The outcome is kept separate from the result on purpose. "Approved" and "approved,
 * and this is the fourth time you have asked" produce the same DE 39 on the wire and
 * must produce different lines in the log — the second one is how you find a terminal
 * that has lost its response path, days before reconciliation does.
 */
public record Decision(Outcome outcome, AuthorizationResult result, String explanation) {

    public enum Outcome {
        /** No prior record. The issuer was asked and the answer stored. */
        AUTHORIZED,
        /** Seen before and already answered. The stored answer is returned verbatim. */
        REPLAYED,
        /** Seen before and still in flight. Nothing was asked; tell the acquirer to retry. */
        IN_FLIGHT,
        /** Same key, different amount. Not a retry, and not safe to treat as one. */
        AMOUNT_MISMATCH,
        /** A reversal for this key arrived before the authorisation did. */
        VOIDED,
        /** The authorisation was found and reversed. */
        REVERSED,
        /** Already reversed. Nothing released a second time. */
        ALREADY_REVERSED,
        /** Reversal for a key never seen. Recorded so a late authorisation is refused. */
        REVERSAL_WITHOUT_ORIGINAL
    }

    /** True when the issuer was actually consulted, which is the thing being minimised. */
    public boolean reachedIssuer() {
        return outcome == Outcome.AUTHORIZED;
    }

    @Override
    public String toString() {
        return "%-26s %-28s %s".formatted(outcome, result == null ? "-" : result, explanation);
    }
}
