package dev.hozaifa.iso8583;

/**
 * Masks the values that must not be stored or logged in the clear.
 *
 * <p>PCI DSS allows the first six and last four digits of a PAN to be displayed; the
 * digits in between must not be. Track data, PIN blocks and expiry dates have no safe
 * display form at all, so they are replaced wholesale rather than partially masked.
 * This class exists because the convenient thing, dumping the parsed message into a
 * log line, is the thing that turns a routine bug into an audit finding.
 */
public final class Redactor {

    private Redactor() {
    }

    public static String maskPan(String pan) {
        if (pan == null) {
            return null;
        }
        String digits = pan.trim();
        if (digits.length() < 13) {
            return "*".repeat(digits.length());
        }
        String head = digits.substring(0, 6);
        String tail = digits.substring(digits.length() - 4);
        return head + "*".repeat(digits.length() - 10) + tail;
    }

    /** The display form for a field, honouring the spec's sensitivity flag. */
    public static String forField(FieldSpec spec, String value) {
        if (!spec.sensitive()) {
            return value;
        }
        if (spec.number() == 2) {
            return maskPan(value);
        }
        return "[redacted, %d characters]".formatted(value == null ? 0 : value.length());
    }
}
