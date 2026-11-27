package dev.hozaifa.iso8583;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * A field catalogue for the ISO 8583:1987 data elements that carry real traffic.
 *
 * <p>ISO 8583 defines the shape of a message, not a single interchange dialect. Visa,
 * Mastercard and every domestic switch layer their own rules on top: a field that is
 * n3 in one network is n4 in another, and private-use elements (60 to 63, 120 to 127)
 * mean whatever the two endpoints agreed they mean. So a spec is a per-link object,
 * never a global constant. This class ships the common 1987 baseline and expects to be
 * copied and overridden per interchange.
 */
public final class Iso8583Spec {

    private final Map<Integer, FieldSpec> fields;

    private Iso8583Spec(Map<Integer, FieldSpec> fields) {
        this.fields = Map.copyOf(fields);
    }

    public static Iso8583Spec iso1987Baseline() {
        Map<Integer, FieldSpec> f = new LinkedHashMap<>();
        put(f, FieldSpec.llvar(2, "Primary account number", 19).markSensitive());
        put(f, FieldSpec.fixed(3, "Processing code", 6));
        put(f, FieldSpec.fixed(4, "Amount, transaction", 12));
        put(f, FieldSpec.fixed(5, "Amount, settlement", 12));
        put(f, FieldSpec.fixed(6, "Amount, cardholder billing", 12));
        put(f, FieldSpec.fixed(7, "Transmission date and time", 10));
        put(f, FieldSpec.fixed(9, "Conversion rate, settlement", 8));
        put(f, FieldSpec.fixed(11, "System trace audit number", 6));
        put(f, FieldSpec.fixed(12, "Time, local transaction", 6));
        put(f, FieldSpec.fixed(13, "Date, local transaction", 4));
        put(f, FieldSpec.fixed(14, "Date, expiration", 4).markSensitive());
        put(f, FieldSpec.fixed(15, "Date, settlement", 4));
        put(f, FieldSpec.fixed(18, "Merchant type", 4));
        put(f, FieldSpec.fixed(19, "Acquiring institution country code", 3));
        put(f, FieldSpec.fixed(22, "Point of service entry mode", 3));
        put(f, FieldSpec.fixed(23, "Card sequence number", 3));
        put(f, FieldSpec.fixed(25, "Point of service condition code", 2));
        put(f, FieldSpec.fixed(28, "Amount, transaction fee", 9));
        put(f, FieldSpec.llvar(32, "Acquiring institution ID code", 11));
        put(f, FieldSpec.llvar(33, "Forwarding institution ID code", 11));
        put(f, FieldSpec.llvar(35, "Track 2 data", 37).markSensitive());
        put(f, FieldSpec.lllvar(36, "Track 3 data", 104).markSensitive());
        put(f, FieldSpec.fixed(37, "Retrieval reference number", 12));
        put(f, FieldSpec.fixed(38, "Authorization identification response", 6));
        put(f, FieldSpec.fixed(39, "Response code", 2));
        put(f, FieldSpec.fixed(41, "Card acceptor terminal ID", 8));
        put(f, FieldSpec.fixed(42, "Card acceptor ID code", 15));
        put(f, FieldSpec.fixed(43, "Card acceptor name and location", 40));
        put(f, FieldSpec.lllvar(44, "Additional response data", 25));
        put(f, FieldSpec.lllvar(45, "Track 1 data", 76).markSensitive());
        put(f, FieldSpec.lllvar(48, "Additional data, private", 999));
        put(f, FieldSpec.fixed(49, "Currency code, transaction", 3));
        put(f, FieldSpec.fixed(50, "Currency code, settlement", 3));
        put(f, FieldSpec.fixed(52, "PIN data", 16).markSensitive());
        put(f, FieldSpec.fixed(53, "Security related control information", 16));
        put(f, FieldSpec.lllvar(54, "Additional amounts", 120));
        put(f, FieldSpec.lllvar(55, "ICC data", 999));
        put(f, FieldSpec.lllvar(60, "Reserved, private", 999));
        put(f, FieldSpec.lllvar(61, "Reserved, private", 999));
        put(f, FieldSpec.lllvar(62, "Reserved, private", 999));
        put(f, FieldSpec.lllvar(63, "Reserved, private", 999));
        put(f, FieldSpec.fixed(70, "Network management information code", 3));
        put(f, FieldSpec.lllvar(120, "Reserved, private", 999));
        return new Iso8583Spec(f);
    }

    private static void put(Map<Integer, FieldSpec> map, FieldSpec spec) {
        map.put(spec.number(), spec);
    }

    public Optional<FieldSpec> field(int number) {
        return Optional.ofNullable(fields.get(number));
    }

    /** Returns a copy of this spec with {@code spec} replacing or adding its data element. */
    public Iso8583Spec with(FieldSpec spec) {
        Map<Integer, FieldSpec> copy = new LinkedHashMap<>(fields);
        copy.put(spec.number(), spec);
        return new Iso8583Spec(copy);
    }

    public int size() {
        return fields.size();
    }
}
