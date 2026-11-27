package dev.hozaifa.iso8583;

/**
 * The four digits at the head of every ISO 8583 message.
 *
 * <p>Each digit is a separate dimension, which is why "0110" and "0210" are not two
 * arbitrary codes but a response to an authorisation and a response to a financial
 * request. Reading the digits instead of memorising the pairs is the difference between
 * debugging a switch and guessing at it.
 */
public record Mti(char version, char messageClass, char function, char origin) {

    public static Mti parse(String mti) {
        if (mti == null || mti.length() != 4 || !mti.chars().allMatch(Character::isDigit)) {
            throw new Iso8583ParseException("MTI must be exactly 4 digits, got: " + mti);
        }
        return new Mti(mti.charAt(0), mti.charAt(1), mti.charAt(2), mti.charAt(3));
    }

    public String raw() {
        return "" + version + messageClass + function + origin;
    }

    public String versionName() {
        return switch (version) {
            case '0' -> "ISO 8583:1987";
            case '1' -> "ISO 8583:1993";
            case '2' -> "ISO 8583:2003";
            case '9' -> "Private use";
            default -> "Reserved by ISO";
        };
    }

    public String className() {
        return switch (messageClass) {
            case '1' -> "Authorization";
            case '2' -> "Financial";
            case '3' -> "File action";
            case '4' -> "Reversal or chargeback";
            case '5' -> "Reconciliation";
            case '6' -> "Administrative";
            case '7' -> "Fee collection";
            case '8' -> "Network management";
            default -> "Reserved";
        };
    }

    public String functionName() {
        return switch (function) {
            case '0' -> "Request";
            case '1' -> "Request response";
            case '2' -> "Advice";
            case '3' -> "Advice response";
            case '4' -> "Notification";
            case '5' -> "Notification acknowledgement";
            case '6' -> "Instruction";
            case '7' -> "Instruction acknowledgement";
            default -> "Reserved";
        };
    }

    public String originName() {
        return switch (origin) {
            case '0' -> "Acquirer";
            case '1' -> "Acquirer repeat";
            case '2' -> "Issuer";
            case '3' -> "Issuer repeat";
            case '4' -> "Other";
            case '5' -> "Other repeat";
            default -> "Reserved";
        };
    }

    /** True when this message expects a paired response on the same link. */
    public boolean expectsResponse() {
        return function == '0' || function == '2' || function == '6';
    }

    public String describe() {
        return "%s / %s / %s / %s".formatted(versionName(), className(), functionName(), originName());
    }
}
