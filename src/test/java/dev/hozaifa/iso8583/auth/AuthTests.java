package dev.hozaifa.iso8583.auth;

import dev.hozaifa.iso8583.Iso8583Message;
import dev.hozaifa.iso8583.Iso8583Parser;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Self-contained tests for the idempotency layer, in the same style as
 * {@code Iso8583Tests}: no external runner, run it with a JDK and nothing else.
 *
 * <pre>
 *   javac -d out $(find src -name '*.java') && java -cp out dev.hozaifa.iso8583.auth.AuthTests
 * </pre>
 */
public final class AuthTests {

    private static int passed;
    private static final List<String> failures = new ArrayList<>();

    /** Bitmap for DEs 2 3 4 7 11 12 13 22 41 42 49 — the same shape the parser tests use. */
    private static final String BITMAP = "7238040000C08000";

    public static void main(String[] args) {
        theFirstRequestReachesTheIssuer();
        aRetransmissionReturnsTheStoredApproval();
        theIssuerIsNotConsultedTwiceForOneTransaction();
        transmissionTimeIsNotPartOfTheKey();
        aDifferentStanIsADifferentTransaction();
        aDuplicateWhileInFlightIsToldToRetry();
        sameKeyWithADifferentAmountIsRefused();
        aFailedIssuerCallDoesNotStrandTheKey();
        aReversalReleasesTheHoldExactlyOnce();
        aReversalBeforeTheOriginalVoidsIt();
        aReversedKeyCannotBeAuthorisedAgain();
        aMessageMissingTheTraceNumberCannotBeKeyed();
        theKeyCarriesNoCardholderData();

        System.out.printf("%n%d passed, %d failed%n", passed, failures.size());
        failures.forEach(f -> System.out.println("  FAILED: " + f));
        if (!failures.isEmpty()) {
            System.exit(1);
        }
    }

    // ---------------------------------------------------------------- the happy path

    private static void theFirstRequestReachesTheIssuer() {
        IdempotentAuthorizer authorizer = new IdempotentAuthorizer();
        AtomicInteger calls = new AtomicInteger();

        Decision decision = authorizer.authorize(auth("123456", 150000), approve(calls, "A00001"));

        check("a first request is sent to the issuer", decision.outcome() == Decision.Outcome.AUTHORIZED);
        check("the issuer was consulted exactly once", calls.get() == 1);
        check("the approval code is returned", "A00001".equals(decision.result().authCode()));
    }

    private static void aRetransmissionReturnsTheStoredApproval() {
        IdempotentAuthorizer authorizer = new IdempotentAuthorizer();
        AtomicInteger calls = new AtomicInteger();

        Decision first = authorizer.authorize(auth("123456", 150000), approve(calls, "A00001"));
        Decision repeat = authorizer.authorize(auth("123456", 150000), approve(calls, "A00002"));

        check("a retransmission is recognised as a replay", repeat.outcome() == Decision.Outcome.REPLAYED);
        check("the replay carries the original approval code, not a new one",
                first.result().authCode().equals(repeat.result().authCode()));
        check("the replay did not reach the issuer", !repeat.reachedIssuer());
    }

    private static void theIssuerIsNotConsultedTwiceForOneTransaction() {
        IdempotentAuthorizer authorizer = new IdempotentAuthorizer();
        AtomicInteger calls = new AtomicInteger();

        for (int i = 0; i < 5; i++) {
            authorizer.authorize(auth("123456", 150000), approve(calls, "A00001"));
        }

        check("five copies of one transaction consult the issuer once", calls.get() == 1);
        check("five copies produce one tracked key", authorizer.trackedKeys() == 1);
    }

    /** The reason DE 7 is excluded from the key: a repeat carries a new transmission time. */
    private static void transmissionTimeIsNotPartOfTheKey() {
        IdempotentAuthorizer authorizer = new IdempotentAuthorizer();
        AtomicInteger calls = new AtomicInteger();

        String original = message("0100", "123456", 150000, "1128024900", "084900", "1128", "TERM0001");
        String resent = message("0100", "123456", 150000, "1128025715", "084900", "1128", "TERM0001");

        authorizer.authorize(parse(original), approve(calls, "A00001"));
        Decision repeat = authorizer.authorize(parse(resent), approve(calls, "A00002"));

        check("a repeat with a later transmission time is still the same transaction",
                repeat.outcome() == Decision.Outcome.REPLAYED);
        check("the differing DE 7 did not cause a second authorisation", calls.get() == 1);
    }

    private static void aDifferentStanIsADifferentTransaction() {
        IdempotentAuthorizer authorizer = new IdempotentAuthorizer();
        AtomicInteger calls = new AtomicInteger();

        authorizer.authorize(auth("123456", 150000), approve(calls, "A00001"));
        Decision other = authorizer.authorize(auth("123457", 150000), approve(calls, "A00002"));

        check("a different STAN is authorised on its own", other.outcome() == Decision.Outcome.AUTHORIZED);
        check("two distinct transactions consult the issuer twice", calls.get() == 2);
    }

    // ------------------------------------------------------------------- the races

    private static void aDuplicateWhileInFlightIsToldToRetry() {
        IdempotentAuthorizer authorizer = new IdempotentAuthorizer();
        AtomicInteger calls = new AtomicInteger();
        List<Decision> reentrant = new ArrayList<>();

        // The duplicate arrives while the first call is still inside the issuer, which is
        // exactly when a terminal gives up waiting and sends again.
        authorizer.authorize(auth("123456", 150000), request -> {
            calls.incrementAndGet();
            reentrant.add(authorizer.authorize(auth("123456", 150000), approve(calls, "A00002")));
            return AuthorizationResult.approved("A00001", 150000);
        });

        check("a duplicate arriving mid-flight is not authorised",
                reentrant.get(0).outcome() == Decision.Outcome.IN_FLIGHT);
        check("the in-flight duplicate answers 91 so the acquirer retries or reverses",
                AuthorizationResult.UNAVAILABLE.equals(reentrant.get(0).result().responseCode()));
        check("the in-flight duplicate did not reach the issuer", calls.get() == 1);
    }

    private static void sameKeyWithADifferentAmountIsRefused() {
        IdempotentAuthorizer authorizer = new IdempotentAuthorizer();
        AtomicInteger calls = new AtomicInteger();

        authorizer.authorize(auth("123456", 150000), approve(calls, "A00001"));
        Decision mismatch = authorizer.authorize(auth("123456", 980000), approve(calls, "A00002"));

        check("the same key with a different amount is not treated as a retry",
                mismatch.outcome() == Decision.Outcome.AMOUNT_MISMATCH);
        check("the mismatch is not silently authorised", calls.get() == 1);
        check("the error names both amounts", mismatch.explanation().contains("150000")
                && mismatch.explanation().contains("980000"));
    }

    private static void aFailedIssuerCallDoesNotStrandTheKey() {
        IdempotentAuthorizer authorizer = new IdempotentAuthorizer();
        AtomicInteger calls = new AtomicInteger();

        try {
            authorizer.authorize(auth("123456", 150000), request -> {
                calls.incrementAndGet();
                throw new IllegalStateException("issuer link dropped");
            });
            check("an issuer failure propagates rather than being swallowed", false);
        } catch (IllegalStateException expected) {
            check("an issuer failure propagates rather than being swallowed", true);
        }

        Decision retry = authorizer.authorize(auth("123456", 150000), approve(calls, "A00001"));

        check("the retry after a failed issuer call reaches the issuer",
                retry.outcome() == Decision.Outcome.AUTHORIZED);
        check("the failed attempt left no in-flight marker behind", calls.get() == 2);
    }

    // ----------------------------------------------------------------- reversals

    private static void aReversalReleasesTheHoldExactlyOnce() {
        IdempotentAuthorizer authorizer = new IdempotentAuthorizer();
        AtomicInteger calls = new AtomicInteger();

        authorizer.authorize(auth("123456", 150000), approve(calls, "A00001"));

        Decision first = authorizer.reverse(reversal("123456", 150000));
        Decision second = authorizer.reverse(reversal("123456", 150000));

        check("the first reversal releases the hold", first.outcome() == Decision.Outcome.REVERSED);
        check("a repeated reversal releases nothing a second time",
                second.outcome() == Decision.Outcome.ALREADY_REVERSED);
    }

    private static void aReversalBeforeTheOriginalVoidsIt() {
        IdempotentAuthorizer authorizer = new IdempotentAuthorizer();
        AtomicInteger calls = new AtomicInteger();

        Decision early = authorizer.reverse(reversal("123456", 150000));
        Decision late = authorizer.authorize(auth("123456", 150000), approve(calls, "A00001"));

        check("a reversal with no original is recorded rather than dropped",
                early.outcome() == Decision.Outcome.REVERSAL_WITHOUT_ORIGINAL);
        check("the authorisation that arrives afterwards is refused",
                late.outcome() == Decision.Outcome.VOIDED);
        check("the voided authorisation never reached the issuer", calls.get() == 0);
    }

    private static void aReversedKeyCannotBeAuthorisedAgain() {
        IdempotentAuthorizer authorizer = new IdempotentAuthorizer();
        AtomicInteger calls = new AtomicInteger();

        authorizer.authorize(auth("123456", 150000), approve(calls, "A00001"));
        authorizer.reverse(reversal("123456", 150000));
        Decision again = authorizer.authorize(auth("123456", 150000), approve(calls, "A00002"));

        check("a reversed key is not available to authorise again",
                again.outcome() == Decision.Outcome.ALREADY_REVERSED);
        check("the reversed key did not reach the issuer a second time", calls.get() == 1);
    }

    // -------------------------------------------------------------- key hygiene

    private static void aMessageMissingTheTraceNumberCannotBeKeyed() {
        // DEs 2 3 4 41 only: no STAN, no local date or time.
        String withoutStan = "0100" + "7000000000800000"
                + "16" + "4111111111111111" + "000000" + "000000150000" + "TERM0001";

        try {
            AuthorizationKey.of(parse(withoutStan));
            check("a message that cannot be keyed is refused rather than processed", false);
        } catch (UnkeyableMessageException e) {
            check("a message that cannot be keyed is refused rather than processed", true);
            check("the failure names the missing data element", e.getMessage().contains("DE 11"));
        }
    }

    private static void theKeyCarriesNoCardholderData() {
        AuthorizationKey key = AuthorizationKey.of(auth("123456", 150000));
        String rendered = key.toString();

        check("the key is safe to log: no PAN", !rendered.contains("4111"));
        check("the key is safe to log: no amount", !rendered.contains("150000"));
        check("the key still identifies the terminal and trace", rendered.contains("TERM0001")
                && rendered.contains("123456"));
    }

    // ------------------------------------------------------------------ fixtures

    private static java.util.function.Function<Iso8583Message, AuthorizationResult> approve(
            AtomicInteger calls, String authCode) {
        return request -> {
            calls.incrementAndGet();
            return AuthorizationResult.approved(authCode, request.amountMinorUnits().orElseThrow());
        };
    }

    private static Iso8583Message auth(String stan, long amountMinorUnits) {
        return parse(message("0100", stan, amountMinorUnits, "1128024900", "084900", "1128", "TERM0001"));
    }

    private static Iso8583Message reversal(String stan, long amountMinorUnits) {
        return parse(message("0400", stan, amountMinorUnits, "1128030100", "084900", "1128", "TERM0001"));
    }

    private static Iso8583Message parse(String raw) {
        return Iso8583Parser.withHexBitmap().parse(raw);
    }

    /** DEs 2 3 4 7 11 12 13 22 41 42 49, in bitmap order. */
    private static String message(
            String mti,
            String stan,
            long amountMinorUnits,
            String transmissionDateTime,
            String localTime,
            String localDate,
            String terminal) {

        return mti
                + BITMAP
                + "16" + "4111111111111111"
                + "000000"
                + "%012d".formatted(amountMinorUnits)
                + transmissionDateTime
                + stan
                + localTime
                + localDate
                + "051"
                + terminal
                + "MERCHANT0000001"
                + "050";
    }

    private static void check(String what, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("  ok   " + what);
        } else {
            failures.add(what);
            System.out.println("  FAIL " + what);
        }
    }
}
