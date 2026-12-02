package dev.hozaifa.iso8583.auth;

import dev.hozaifa.iso8583.Iso8583Message;
import dev.hozaifa.iso8583.Iso8583Parser;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Runs the five situations the idempotency layer exists for and prints what each one
 * decided.
 *
 * <pre>
 *   javac -d out $(find src -name '*.java') && java -cp out dev.hozaifa.iso8583.auth.AuthDemo
 * </pre>
 */
public final class AuthDemo {

    private static final String BITMAP = "7238040000C08000";

    public static void main(String[] args) {
        AtomicInteger issuerCalls = new AtomicInteger();
        IdempotentAuthorizer authorizer = new IdempotentAuthorizer();

        header("One tap, four messages");
        print(authorizer.authorize(auth("0100", "123456", 150000, "1128024900"), issuer(issuerCalls)));
        print(authorizer.authorize(auth("0100", "123456", 150000, "1128024900"), issuer(issuerCalls)));
        print(authorizer.authorize(auth("0101", "123456", 150000, "1128025715"), issuer(issuerCalls)));
        print(authorizer.authorize(auth("0101", "123456", 150000, "1128031002"), issuer(issuerCalls)));
        System.out.printf("%nIssuer consulted %d time(s) for %d message(s).%n",
                issuerCalls.get(), 4);
        System.out.println("The third and fourth carry a later DE 7 and the acquirer-repeat");
        System.out.println("origin digit. Neither changes the key, so neither is authorised again.");

        header("The same key with a different amount");
        print(authorizer.authorize(auth("0100", "123456", 980000, "1128031500"), issuer(issuerCalls)));
        System.out.println("Not a retry. Refused rather than guessed at.");

        header("A reversal, twice");
        print(authorizer.reverse(auth("0400", "123456", 150000, "1128032000")));
        print(authorizer.reverse(auth("0420", "123456", 150000, "1128032500")));
        System.out.println("The hold is released once. The repeat releases nothing.");

        header("A reversal that beats the authorisation");
        IdempotentAuthorizer raced = new IdempotentAuthorizer();
        AtomicInteger racedCalls = new AtomicInteger();
        print(raced.reverse(auth("0400", "654321", 75000, "1128040000")));
        print(raced.authorize(auth("0100", "654321", 75000, "1128040500"), issuer(racedCalls)));
        System.out.printf("%nIssuer consulted %d time(s). The acquirer had already given up,%n",
                racedCalls.get());
        System.out.println("so authorising would have held funds nobody was waiting to capture.");

        header("A message that cannot be keyed");
        String withoutStan = "0100" + "7000000000800000"
                + "16" + "4111111111111111" + "000000" + "000000150000" + "TERM0001";
        try {
            AuthorizationKey.of(parse(withoutStan));
        } catch (UnkeyableMessageException e) {
            System.out.println("  refused: " + e.getMessage());
        }
        System.out.println("A message that cannot be deduplicated is not processed anyway.");
    }

    private static java.util.function.Function<Iso8583Message, AuthorizationResult> issuer(
            AtomicInteger calls) {
        return request -> {
            int n = calls.incrementAndGet();
            return AuthorizationResult.approved("A%05d".formatted(n),
                    request.amountMinorUnits().orElseThrow());
        };
    }

    private static Iso8583Message auth(String mti, String stan, long amount, String transmitted) {
        return parse(mti
                + BITMAP
                + "16" + "4111111111111111"
                + "000000"
                + "%012d".formatted(amount)
                + transmitted
                + stan
                + "084900"
                + "1128"
                + "051"
                + "TERM0001"
                + "MERCHANT0000001"
                + "050");
    }

    private static Iso8583Message parse(String raw) {
        return Iso8583Parser.withHexBitmap().parse(raw);
    }

    private static void header(String title) {
        System.out.printf("%n== %s ==%n%n", title);
    }

    private static void print(Decision decision) {
        System.out.println("  " + decision);
    }
}
