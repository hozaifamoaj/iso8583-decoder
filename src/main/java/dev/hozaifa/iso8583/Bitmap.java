package dev.hozaifa.iso8583;

import java.util.Collections;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * The presence map that tells a parser which data elements follow.
 *
 * <p>Bits are numbered from 1 at the most significant bit of the first byte. Bit 1 of
 * the primary bitmap does not mean "field 1 is present": it means a secondary bitmap
 * follows, extending the range to 128. Treating bit 1 as a data element is the second
 * classic desync bug.
 *
 * <p>Two encodings are in the wild. On a production wire the bitmap is normally packed
 * binary, 8 bytes per bitmap. In logs, simulators and certification tooling it is
 * usually written as 16 ASCII hex characters. Both are supported, because the format
 * you receive is decided by whoever wrote the other end.
 */
public final class Bitmap {

    public enum Encoding {
        /** 16 ASCII hex characters per bitmap. Common in logs and test harnesses. */
        HEX,
        /** 8 raw bytes per bitmap. Common on production links. */
        BINARY
    }

    private final SortedSet<Integer> present;
    private final boolean secondaryPresent;

    private Bitmap(SortedSet<Integer> present, boolean secondaryPresent) {
        // Ascending order is load-bearing: the fields follow the bitmap in data element
        // order, with nothing on the wire to re-identify them. An unordered Set here
        // parses the right number of fields and assigns every value to the wrong one.
        this.present = Collections.unmodifiableSortedSet(new TreeSet<>(present));
        this.secondaryPresent = secondaryPresent;
    }

    /**
     * Reads one or two bitmaps starting at {@code cursor} and returns the set of data
     * element numbers that follow.
     */
    public static Bitmap read(String message, Cursor cursor, Encoding encoding) {
        int charsPerBitmap = encoding == Encoding.HEX ? 16 : 8;
        String primary = cursor.take(message, charsPerBitmap, "primary bitmap");
        byte[] primaryBytes = toBytes(primary, encoding);

        SortedSet<Integer> bits = new TreeSet<>();
        collect(primaryBytes, 0, bits);

        boolean hasSecondary = bits.remove(1);
        if (hasSecondary) {
            String secondary = cursor.take(message, charsPerBitmap, "secondary bitmap");
            collect(toBytes(secondary, encoding), 64, bits);
        }
        return new Bitmap(bits, hasSecondary);
    }

    private static byte[] toBytes(String chunk, Encoding encoding) {
        if (encoding == Encoding.BINARY) {
            byte[] out = new byte[chunk.length()];
            for (int i = 0; i < chunk.length(); i++) {
                out[i] = (byte) chunk.charAt(i);
            }
            return out;
        }
        if (chunk.length() % 2 != 0) {
            throw new Iso8583ParseException("hex bitmap must have an even length");
        }
        byte[] out = new byte[chunk.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int hi = Character.digit(chunk.charAt(i * 2), 16);
            int lo = Character.digit(chunk.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) {
                throw new Iso8583ParseException("bitmap contains a non-hex character at offset " + (i * 2));
            }
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    private static void collect(byte[] bytes, int offset, SortedSet<Integer> into) {
        for (int byteIndex = 0; byteIndex < bytes.length; byteIndex++) {
            for (int bitInByte = 0; bitInByte < 8; bitInByte++) {
                int mask = 0x80 >> bitInByte;
                if ((bytes[byteIndex] & mask) != 0) {
                    into.add(offset + byteIndex * 8 + bitInByte + 1);
                }
            }
        }
    }

    /** Data element numbers present, in ascending order. Never contains 1. */
    public SortedSet<Integer> presentFields() {
        return present;
    }

    public boolean secondaryBitmapPresent() {
        return secondaryPresent;
    }
}
