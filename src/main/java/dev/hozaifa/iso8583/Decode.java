package dev.hozaifa.iso8583;

/**
 * Command line entry point: decode a hex-bitmap message into a redacted breakdown.
 *
 * <pre>
 *   java -cp target/classes dev.hozaifa.iso8583.Decode 0100723804...
 * </pre>
 */
public final class Decode {

    public static void main(String[] args) {
        if (args.length != 1) {
            System.err.println("usage: Decode <message>");
            System.exit(2);
        }
        try {
            System.out.print(Iso8583Parser.withHexBitmap().parse(args[0].trim()).describe());
        } catch (Iso8583ParseException e) {
            System.err.println("parse failed: " + e.getMessage());
            System.exit(1);
        }
    }
}
