package dev.hozaifa.iso8583;

/**
 * Thrown when a message cannot be read against the given spec.
 *
 * <p>The message deliberately never carries field contents. A parse failure on a
 * payments link is usually logged, and a log line with a PAN in it is a reportable
 * incident, not a debugging aid.
 */
public class Iso8583ParseException extends RuntimeException {
    public Iso8583ParseException(String message) {
        super(message);
    }
}
