package dev.hozaifa.iso8583;

import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * A parsed message: its type, which data elements were present, and their values.
 *
 * <p>{@link #toString()} is redacted on purpose, so that the lazy debugging move is
 * also the compliant one. Raw values are reachable only through {@link #field(int)},
 * which reads as a deliberate act in a code review.
 */
public final class Iso8583Message {

    private final Mti mti;
    private final Map<Integer, String> values;
    private final Iso8583Spec spec;
    private final boolean secondaryBitmap;

    Iso8583Message(Mti mti, Map<Integer, String> values, Iso8583Spec spec, boolean secondaryBitmap) {
        this.mti = mti;
        this.values = new TreeMap<>(values);
        this.spec = spec;
        this.secondaryBitmap = secondaryBitmap;
    }

    public Mti mti() {
        return mti;
    }

    public SortedSet<Integer> presentFields() {
        return Collections.unmodifiableSortedSet(new TreeSet<>(values.keySet()));
    }

    public Optional<String> field(int number) {
        return Optional.ofNullable(values.get(number));
    }

    public boolean secondaryBitmapPresent() {
        return secondaryBitmap;
    }

    /** The processing code's first two digits: what kind of transaction this is. */
    public Optional<String> transactionTypeCode() {
        return field(3).filter(v -> v.length() >= 2).map(v -> v.substring(0, 2));
    }

    /**
     * The transaction amount as a minor-unit long. Field 4 is an unsigned 12 digit
     * integer in the currency's minor unit, so 1500.00 USD is 000000150000. Parsing it
     * as a decimal, or as a double, is how rounding bugs enter a ledger.
     */
    public Optional<Long> amountMinorUnits() {
        return field(4).map(v -> {
            try {
                return Long.parseLong(v);
            } catch (NumberFormatException e) {
                throw new Iso8583ParseException("field 4 is not a 12 digit integer");
            }
        });
    }

    /** A redacted, line-per-field dump suitable for logs and bug reports. */
    public String describe() {
        StringBuilder out = new StringBuilder();
        out.append("MTI %s  %s%n".formatted(mti.raw(), mti.describe()));
        out.append("Secondary bitmap: %s%n".formatted(secondaryBitmap ? "yes" : "no"));
        out.append("Fields present: %d%n".formatted(values.size()));
        values.forEach((number, value) -> {
            String name = spec.field(number).map(FieldSpec::name).orElse("Unknown / private use");
            String shown = spec.field(number)
                    .map(s -> Redactor.forField(s, value))
                    .orElse(value);
            out.append("  DE %-3d %-38s %s%n".formatted(number, name, shown));
        });
        return out.toString();
    }

    @Override
    public String toString() {
        return describe();
    }
}
