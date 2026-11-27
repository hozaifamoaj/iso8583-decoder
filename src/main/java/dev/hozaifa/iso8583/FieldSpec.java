package dev.hozaifa.iso8583;

/**
 * The definition of one data element: what it is called, how its length is carried,
 * and how long it may be.
 *
 * @param number    data element number, 2..128
 * @param name      human readable name, as used in the ISO 8583 tables
 * @param type      how the length is encoded
 * @param maxLength for FIXED, the exact length; for the LVAR family, the maximum
 * @param sensitive true when the value must never reach a log or a bug report intact
 */
public record FieldSpec(int number, String name, FieldType type, int maxLength, boolean sensitive) {

    public FieldSpec {
        if (number < 2 || number > 128) {
            throw new IllegalArgumentException("field number out of range: " + number);
        }
        if (maxLength < 1) {
            throw new IllegalArgumentException("maxLength must be positive for field " + number);
        }
    }

    /**
     * A data element of exactly {@code length} characters, with no length prefix on the
     * wire. Public because declaring a dialect is the point of this class: a private
     * switch definition is written from outside this package.
     */
    public static FieldSpec fixed(int number, String name, int length) {
        return new FieldSpec(number, name, FieldType.FIXED, length, false);
    }

    /** A variable-length data element carrying its length in two characters. */
    public static FieldSpec llvar(int number, String name, int maxLength) {
        return new FieldSpec(number, name, FieldType.LLVAR, maxLength, false);
    }

    /** A variable-length data element carrying its length in three characters. */
    public static FieldSpec lllvar(int number, String name, int maxLength) {
        return new FieldSpec(number, name, FieldType.LLLVAR, maxLength, false);
    }

    /**
     * This spec, marked so the value never reaches a log, a dump or a bug report
     * intact. Private-use fields in a dialect routinely carry track or PIN data.
     */
    public FieldSpec markSensitive() {
        return new FieldSpec(number, name, type, maxLength, true);
    }
}
