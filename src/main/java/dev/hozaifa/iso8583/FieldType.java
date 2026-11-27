package dev.hozaifa.iso8583;

/**
 * How a field's length is carried on the wire.
 *
 * <p>FIXED fields have a length baked into the spec. The LVAR family carries its own
 * length prefix: LLVAR uses two length digits, LLLVAR three. Getting this wrong by one
 * digit desynchronises every field after it, which is the single most common cause of
 * "the message parsed fine yesterday" bugs.
 */
public enum FieldType {
    FIXED(0),
    LLVAR(2),
    LLLVAR(3);

    private final int lengthDigits;

    FieldType(int lengthDigits) {
        this.lengthDigits = lengthDigits;
    }

    public int lengthDigits() {
        return lengthDigits;
    }

    public boolean isVariable() {
        return lengthDigits > 0;
    }
}
