package dev.hozaifa.iso8583;

/** A read position in the message, so every reader advances exactly one shared offset. */
public final class Cursor {

    private int position;

    public int position() {
        return position;
    }

    String take(String message, int length, String what) {
        if (length < 0) {
            throw new Iso8583ParseException("negative length reading " + what);
        }
        if (position + length > message.length()) {
            throw new Iso8583ParseException(
                    "message truncated reading %s: need %d characters at offset %d, only %d remain"
                            .formatted(what, length, position, message.length() - position));
        }
        String slice = message.substring(position, position + length);
        position += length;
        return slice;
    }

    boolean exhausted(String message) {
        return position >= message.length();
    }
}
