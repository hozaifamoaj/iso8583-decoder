package dev.hozaifa.iso8583.auth;

import dev.hozaifa.iso8583.Iso8583Message;

import java.util.Optional;

/**
 * The identity of one intended authorisation, as distinct from one message carrying it.
 *
 * <p>A card authorisation can arrive two, three or four times for a single tap. The
 * switch times out and the terminal retransmits; the operator presses the key again;
 * a store-and-forward queue drains twice after a link comes back. Every one of those is
 * a separate message and the same intended transaction, and the only thing that can tell
 * them apart is a key built from the right data elements.
 *
 * <h2>Which fields, and why these</h2>
 *
 * <p>The key is DE 41 (terminal), DE 11 (STAN), DE 13 (local transaction date) and
 * DE 12 (local transaction time).
 *
 * <p><b>DE 7 is deliberately not in it.</b> Transmission date and time is the time
 * <i>this message</i> went on the wire, so a retransmission carries a new value and the
 * two copies of one transaction would key differently — idempotency that silently stops
 * working, which is worse than none. DE 12 and DE 13 are the time at the terminal when
 * the cardholder acted, and a repeat carries the original.
 *
 * <p><b>DE 37 (RRN) is not in it either</b>, tempting as it looks. It is acquirer
 * assigned and not every dialect populates it on an authorisation; a key whose shape
 * depends on whether an optional field turned up is a key that produces two different
 * values for one transaction. Build the key from fields that are mandatory on the link,
 * or do not build it.
 *
 * <p><b>DE 4 (amount) is not in it on purpose.</b> Including it would make a retry that
 * disagrees about the amount look like a brand new transaction and authorise it twice.
 * The amount is checked <i>against</i> the stored entry instead, and a mismatch is an
 * error worth raising rather than a second authorisation.
 *
 * <p>On a switch carrying more than one acquirer, add DE 32 — but add it as a mandatory
 * field on that link, not an optional one, for the reason given above. STAN is six
 * digits and wraps at 999999; it is unique per acquirer per day at best, which is why
 * the date is part of the key and why the terminal is too.
 */
public record AuthorizationKey(String terminal, String stan, String localDate, String localTime) {

    private static final int TERMINAL = 41;
    private static final int STAN = 11;
    private static final int LOCAL_DATE = 13;
    private static final int LOCAL_TIME = 12;

    public AuthorizationKey {
        require(terminal, "terminal");
        require(stan, "STAN");
        require(localDate, "local date");
        require(localTime, "local time");
    }

    /**
     * The key for a message, or a failure naming the data element that was missing.
     *
     * <p>Strict on purpose: a message that cannot be keyed cannot be deduplicated, and
     * processing it anyway means the one retry that matters goes through twice.
     */
    public static AuthorizationKey of(Iso8583Message message) {
        return new AuthorizationKey(
                required(message, TERMINAL, "card acceptor terminal ID"),
                required(message, STAN, "system trace audit number"),
                required(message, LOCAL_DATE, "date, local transaction"),
                required(message, LOCAL_TIME, "time, local transaction"));
    }

    private static String required(Iso8583Message message, int field, String name) {
        Optional<String> value = message.field(field);
        if (value.isEmpty() || value.get().isBlank()) {
            throw new UnkeyableMessageException(
                    "cannot build an idempotency key: DE %d (%s) is absent".formatted(field, name));
        }
        return value.get();
    }

    private static void require(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new UnkeyableMessageException("idempotency key component is blank: " + name);
        }
    }

    /**
     * Safe to log. The key holds no PAN and no amount by construction, which is the
     * second reason not to put them in it.
     */
    @Override
    public String toString() {
        return "%s/%s@%s%s".formatted(terminal, stan, localDate, localTime);
    }
}
