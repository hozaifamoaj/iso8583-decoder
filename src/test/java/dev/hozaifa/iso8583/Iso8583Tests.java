package dev.hozaifa.iso8583;

import java.util.List;
import java.util.Optional;

/**
 * Self-contained tests, no external test runner, so the repository clones and runs with
 * nothing but a JDK.
 *
 * <pre>
 *   javac -d out $(find src -name '*.java') && java -cp out dev.hozaifa.iso8583.Iso8583Tests
 * </pre>
 */
public final class Iso8583Tests {

    private static int passed;
    private static final List<String> failures = new java.util.ArrayList<>();

    /** 0100 authorisation request, hex bitmap, DEs 2 3 4 7 11 12 13 22 41 42 49. */
    private static final String AUTH_REQUEST =
            "0100"
            + "7238040000C08000"
            + "16" + "4111111111111111"
            + "000000"
            + "000000150000"
            + "1128024900"
            + "123456"
            + "084900"
            + "1128"
            + "051"
            + "TERM0001"
            + "MERCHANT0000001"
            + "050";

    public static void main(String[] args) {
        mtiDigitsAreDecodedIndependently();
        bitmapNamesExactlyTheFieldsPresent();
        variableLengthFieldsAdvanceTheCursorCorrectly();
        amountIsReadAsMinorUnits();
        panIsMaskedInTheDescribedOutput();
        pinAndTrackDataAreRemovedEntirely();
        secondaryBitmapExtendsTheRange();
        aShortFieldFailsWithAnOffset();
        trailingBytesAreRejected();
        unknownFieldInBitmapIsRejected();

        System.out.printf("%n%d passed, %d failed%n", passed, failures.size());
        failures.forEach(f -> System.out.println("  FAILED: " + f));
        if (!failures.isEmpty()) {
            System.exit(1);
        }
    }

    private static void mtiDigitsAreDecodedIndependently() {
        Mti request = Mti.parse("0100");
        check("0100 is an authorization request from an acquirer",
                request.className().equals("Authorization")
                        && request.functionName().equals("Request")
                        && request.originName().equals("Acquirer"));
        check("0100 expects a response", request.expectsResponse());

        Mti response = Mti.parse("0110");
        check("0110 is the response, and expects none of its own",
                response.functionName().equals("Request response") && !response.expectsResponse());

        Mti reversal = Mti.parse("0420");
        check("0420 is a reversal advice",
                reversal.className().equals("Reversal or chargeback")
                        && reversal.functionName().equals("Advice"));

        Mti echo = Mti.parse("0800");
        check("0800 is network management", echo.className().equals("Network management"));
        check("1993 version digit is read", Mti.parse("1100").versionName().contains("1993"));
    }

    private static void bitmapNamesExactlyTheFieldsPresent() {
        Iso8583Message m = Iso8583Parser.withHexBitmap().parse(AUTH_REQUEST);
        check("bitmap resolves to the eleven expected data elements",
                m.presentFields().equals(new java.util.TreeSet<>(List.of(2, 3, 4, 7, 11, 12, 13, 22, 41, 42, 49))));
        check("no secondary bitmap was claimed", !m.secondaryBitmapPresent());
    }

    private static void variableLengthFieldsAdvanceTheCursorCorrectly() {
        Iso8583Message m = Iso8583Parser.withHexBitmap().parse(AUTH_REQUEST);
        check("LLVAR PAN read without its length prefix",
                m.field(2).equals(Optional.of("4111111111111111")));
        check("the field after the LLVAR is still aligned",
                m.field(3).equals(Optional.of("000000")));
        check("the last field lands exactly on the end of the message",
                m.field(49).equals(Optional.of("050")));
        check("a fixed 15 character field is not truncated",
                m.field(42).equals(Optional.of("MERCHANT0000001")));
    }

    private static void amountIsReadAsMinorUnits() {
        Iso8583Message m = Iso8583Parser.withHexBitmap().parse(AUTH_REQUEST);
        check("1500.00 is carried as 150000 minor units",
                m.amountMinorUnits().equals(Optional.of(150000L)));
        check("processing code gives the transaction type",
                m.transactionTypeCode().equals(Optional.of("00")));
    }

    private static void panIsMaskedInTheDescribedOutput() {
        String described = Iso8583Parser.withHexBitmap().parse(AUTH_REQUEST).describe();
        check("the full PAN never appears in the dump", !described.contains("4111111111111111"));
        check("six leading and four trailing digits survive", described.contains("411111******1111"));
    }

    private static void pinAndTrackDataAreRemovedEntirely() {
        check("a PIN block has no partial display form",
                Redactor.forField(Iso8583Spec.iso1987Baseline().field(52).orElseThrow(), "1234567890ABCDEF")
                        .startsWith("[redacted"));
        check("a short PAN is masked completely rather than partially",
                Redactor.maskPan("41111111").equals("********"));
    }

    private static void secondaryBitmapExtendsTheRange() {
        // Bit 1 set, so a secondary bitmap follows; bit 3 in the primary, bit 70 (bit 6
        // of the secondary) for a network management code.
        String message = "0800" + "A000000000000000" + "0400000000000000" + "000000" + "301";
        Iso8583Message m = Iso8583Parser.withHexBitmap().parse(message);
        check("secondary bitmap is flagged", m.secondaryBitmapPresent());
        check("bit 1 is not mistaken for data element 1", !m.presentFields().contains(1));
        check("a field above 64 is resolved", m.field(70).equals(Optional.of("301")));
    }

    private static void aShortFieldFailsWithAnOffset() {
        String truncated = AUTH_REQUEST.substring(0, AUTH_REQUEST.length() - 1);
        try {
            Iso8583Parser.withHexBitmap().parse(truncated);
            check("a truncated message is rejected", false);
        } catch (Iso8583ParseException e) {
            check("the truncation error names the offset", e.getMessage().contains("offset"));
            check("the truncation error carries no field contents",
                    !e.getMessage().contains("4111"));
        }
    }

    private static void trailingBytesAreRejected() {
        try {
            Iso8583Parser.withHexBitmap().parse(AUTH_REQUEST + "99");
            check("trailing bytes are rejected", false);
        } catch (Iso8583ParseException e) {
            check("trailing bytes are reported as trailing", e.getMessage().contains("trailing"));
        }
    }

    private static void unknownFieldInBitmapIsRejected() {
        // Bit 2 and bit 8, and nothing defines DE 8 in the baseline spec.
        String message = "0100" + "4100000000000000" + "16" + "4111111111111111";
        try {
            Iso8583Parser.withHexBitmap().parse(message);
            check("an undefined data element is rejected rather than skipped", false);
        } catch (Iso8583ParseException e) {
            check("the error names the undefined data element", e.getMessage().contains("DE 8"));
        }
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
