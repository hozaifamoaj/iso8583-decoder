package dev.hozaifa.iso8583.auth;

import dev.hozaifa.iso8583.Iso8583Message;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Makes "authorise this" safe to say more than once.
 *
 * <p>Every method here is built on one rule: the issuer is consulted at most once per
 * {@link AuthorizationKey}, and every later copy of that transaction is answered from
 * what the issuer said the first time. A duplicate must produce the same approval code,
 * not a second approval — two approval codes for one tap means two holds on the
 * cardholder's line of credit, and the second one is invisible until it either expires
 * or does not.
 *
 * <h2>The four states</h2>
 *
 * <p>An entry is IN_FLIGHT from the moment the issuer is asked until the answer comes
 * back, COMPLETED once it has, and REVERSED after a matching reversal. The fourth is
 * the awkward one: VOIDED, a reversal that arrived with no authorisation to reverse.
 * That is not a malformed message, it is a race — the terminal gave up and reversed
 * while the original was still queued behind a slow link — and the reversal has to be
 * remembered so the authorisation is refused when it finally lands.
 *
 * <h2>Concurrency</h2>
 *
 * <p>The in-flight marker is published with an atomic put-if-absent before the issuer is
 * called, not after. Two threads carrying the same retransmission arrive together more
 * often than anyone expects: that is precisely the case where a terminal gave up waiting
 * and sent again. Checking a map and then writing to it is a race that authorises twice.
 *
 * <p>The store here is an in-memory map, which is a single process holding state that
 * money depends on. In production this is a shared store with a TTL — the entry has to
 * outlive the acquirer's retry window and the clearing cycle that follows it, so the
 * expiry is a business decision and not a cache tuning parameter.
 */
public final class IdempotentAuthorizer {

    private static final int AMOUNT = 4;

    private final Map<AuthorizationKey, Entry> entries = new ConcurrentHashMap<>();

    private enum State { IN_FLIGHT, COMPLETED, REVERSED, VOIDED }

    private record Entry(State state, AuthorizationResult result, long amountMinorUnits) {

        static Entry inFlight(long amount) {
            return new Entry(State.IN_FLIGHT, null, amount);
        }

        Entry completed(AuthorizationResult result) {
            return new Entry(State.COMPLETED, result, amountMinorUnits);
        }

        Entry reversed() {
            return new Entry(State.REVERSED, result, amountMinorUnits);
        }

        static Entry voided(long amount) {
            return new Entry(State.VOIDED, null, amount);
        }
    }

    /**
     * Authorise, or answer from the record of having authorised already.
     *
     * @param request the 0100 or its repeat; the MTI origin digit says which, and this
     *                method deliberately does not care, because a terminal that resends
     *                without setting the repeat flag is the normal case rather than the
     *                exception
     * @param issuer  consulted at most once per key
     */
    public Decision authorize(Iso8583Message request, Function<Iso8583Message, AuthorizationResult> issuer) {
        AuthorizationKey key = AuthorizationKey.of(request);
        long amount = amountOf(request);

        Entry claimed = entries.putIfAbsent(key, Entry.inFlight(amount));
        if (claimed == null) {
            return consultIssuer(key, request, issuer, amount);
        }

        return switch (claimed.state()) {
            case IN_FLIGHT -> new Decision(
                    Decision.Outcome.IN_FLIGHT,
                    AuthorizationResult.declined(AuthorizationResult.UNAVAILABLE, amount),
                    "original still awaiting an issuer response; retry or reverse, do not re-authorise");

            case COMPLETED -> amount == claimed.amountMinorUnits()
                    ? new Decision(
                            Decision.Outcome.REPLAYED,
                            claimed.result(),
                            "answered from the stored response; the issuer was not asked again")
                    : amountMismatch(claimed, amount);

            case REVERSED -> new Decision(
                    Decision.Outcome.ALREADY_REVERSED,
                    AuthorizationResult.declined(AuthorizationResult.INVALID, amount),
                    "this key was authorised and then reversed; it is not available to authorise again");

            case VOIDED -> new Decision(
                    Decision.Outcome.VOIDED,
                    AuthorizationResult.declined(AuthorizationResult.INVALID, amount),
                    "a reversal for this key arrived first; the acquirer has already abandoned it");
        };
    }

    private Decision consultIssuer(
            AuthorizationKey key,
            Iso8583Message request,
            Function<Iso8583Message, AuthorizationResult> issuer,
            long amount) {

        AuthorizationResult result;
        try {
            result = issuer.apply(request);
        } catch (RuntimeException failure) {
            // The in-flight marker must not outlive a failed call, or every retry of a
            // transaction the issuer never saw is answered with "still in flight" until
            // the entry expires. Clearing it is what makes the retry useful.
            entries.remove(key);
            throw failure;
        }

        entries.put(key, Entry.inFlight(amount).completed(result));
        return new Decision(Decision.Outcome.AUTHORIZED, result, "issuer consulted once for " + key);
    }

    private Decision amountMismatch(Entry claimed, long amount) {
        return new Decision(
                Decision.Outcome.AMOUNT_MISMATCH,
                AuthorizationResult.declined(AuthorizationResult.INVALID, amount),
                "same key, amount %d then %d; one of the two is wrong and neither should be guessed at"
                        .formatted(claimed.amountMinorUnits(), amount));
    }

    /**
     * Reverse, idempotently. A reversal advice is itself retransmitted — it is sent by a
     * terminal that has already stopped believing the link works — so the second copy
     * must release nothing.
     *
     * <p><b>Read this before using it on a scheme link.</b> The key is taken from the
     * reversal's own DE 11, 12, 13 and 41, which assumes the reversal echoes the
     * original's trace and local time. Plenty of acquirer-to-switch and domestic links
     * do exactly that. Visa and Mastercard do not: there DE 11 is the STAN of the
     * reversal message itself, and the original is identified by DE 90, original data
     * elements — 42 fixed characters holding the original MTI, STAN, transmission date
     * and time, acquirer institution ID and forwarding institution ID.
     *
     * <p>On such a link, derive the key from DE 90 instead of from the reversal's own
     * fields. Getting this wrong does not fail loudly: every reversal keys to a
     * transaction that does not exist, each one is recorded as a reversal without an
     * original, and the holds are never released.
     */
    public Decision reverse(Iso8583Message reversal) {
        AuthorizationKey key = AuthorizationKey.of(reversal);
        long amount = amountOf(reversal);

        Entry existing = entries.putIfAbsent(key, Entry.voided(amount));
        if (existing == null) {
            return new Decision(
                    Decision.Outcome.REVERSAL_WITHOUT_ORIGINAL,
                    AuthorizationResult.declined(AuthorizationResult.APPROVED, amount),
                    "no authorisation to reverse; recorded so a late original is refused rather than held");
        }

        return switch (existing.state()) {
            case COMPLETED, IN_FLIGHT -> {
                entries.put(key, existing.reversed());
                yield new Decision(
                        Decision.Outcome.REVERSED,
                        AuthorizationResult.declined(AuthorizationResult.APPROVED, amount),
                        "hold released once");
            }
            case REVERSED -> new Decision(
                    Decision.Outcome.ALREADY_REVERSED,
                    AuthorizationResult.declined(AuthorizationResult.APPROVED, amount),
                    "already reversed; nothing released a second time");
            case VOIDED -> new Decision(
                    Decision.Outcome.ALREADY_REVERSED,
                    AuthorizationResult.declined(AuthorizationResult.APPROVED, amount),
                    "duplicate reversal for a transaction that never arrived");
        };
    }

    /** How many keys are being tracked. Exposed so a test can prove entries are reused. */
    public int trackedKeys() {
        return entries.size();
    }

    private static long amountOf(Iso8583Message message) {
        return message.amountMinorUnits().orElseThrow(() -> new UnkeyableMessageException(
                "cannot compare amounts: DE %d (amount, transaction) is absent".formatted(AMOUNT)));
    }
}
