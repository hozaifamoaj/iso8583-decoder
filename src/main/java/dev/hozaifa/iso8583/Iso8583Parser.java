package dev.hozaifa.iso8583;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Reads an ISO 8583 message into its data elements against a supplied spec.
 *
 * <p>The parser is strict by design. A payments link that silently tolerates a field
 * one digit short will keep running and start settling the wrong amounts; one that
 * refuses the message raises an alert while the damage is still a single declined
 * transaction. Every failure names the offset, so a certification run tells you where
 * the two specs disagree rather than merely that they do.
 */
public final class Iso8583Parser {

    private final Iso8583Spec spec;
    private final Bitmap.Encoding bitmapEncoding;

    public Iso8583Parser(Iso8583Spec spec, Bitmap.Encoding bitmapEncoding) {
        this.spec = spec;
        this.bitmapEncoding = bitmapEncoding;
    }

    public static Iso8583Parser withHexBitmap() {
        return new Iso8583Parser(Iso8583Spec.iso1987Baseline(), Bitmap.Encoding.HEX);
    }

    public Iso8583Message parse(String message) {
        if (message == null || message.isEmpty()) {
            throw new Iso8583ParseException("message is empty");
        }
        Cursor cursor = new Cursor();
        Mti mti = Mti.parse(cursor.take(message, 4, "MTI"));
        Bitmap bitmap = Bitmap.read(message, cursor, bitmapEncoding);

        Map<Integer, String> values = new LinkedHashMap<>();
        for (int number : bitmap.presentFields()) {
            FieldSpec fieldSpec = spec.field(number).orElseThrow(() -> new Iso8583ParseException(
                    "bitmap claims DE %d but the spec for this link does not define it".formatted(number)));
            values.put(number, readField(message, cursor, fieldSpec));
        }

        if (!cursor.exhausted(message)) {
            throw new Iso8583ParseException(
                    "%d trailing characters after the last field named by the bitmap, at offset %d"
                            .formatted(message.length() - cursor.position(), cursor.position()));
        }
        return new Iso8583Message(mti, values, spec, bitmap.secondaryBitmapPresent());
    }

    private String readField(String message, Cursor cursor, FieldSpec fieldSpec) {
        int length;
        if (fieldSpec.type().isVariable()) {
            String lengthDigits = cursor.take(message, fieldSpec.type().lengthDigits(),
                    "length prefix for DE " + fieldSpec.number());
            if (!lengthDigits.chars().allMatch(Character::isDigit)) {
                throw new Iso8583ParseException(
                        "length prefix for DE %d is not numeric at offset %d; the previous field is probably the wrong length"
                                .formatted(fieldSpec.number(), cursor.position() - lengthDigits.length()));
            }
            length = Integer.parseInt(lengthDigits);
            if (length > fieldSpec.maxLength()) {
                throw new Iso8583ParseException(
                        "DE %d declares length %d but its maximum is %d"
                                .formatted(fieldSpec.number(), length, fieldSpec.maxLength()));
            }
        } else {
            length = fieldSpec.maxLength();
        }
        return cursor.take(message, length, "DE " + fieldSpec.number());
    }
}
