# iso8583-decoder

A dependency-free ISO 8583 message decoder in Java, written to be read.

Most ISO 8583 code in the wild is either a large configurable framework or a pile of
substring arithmetic inside a bank. This is neither. It is a small, strict parser that
makes the three structural traps in the format explicit, and refuses messages instead of
guessing at them.

```
$ javac -d out $(find src -name '*.java')
$ java -cp out dev.hozaifa.iso8583.Decode \
    01007238040000C0800016411111111111111100000000000015000011280249001234560849001128051TERM0001MERCHANT0000001050

MTI 0100  ISO 8583:1987 / Authorization / Request / Acquirer
Secondary bitmap: no
Fields present: 11
  DE 2   Primary account number                 411111******1111
  DE 3   Processing code                        000000
  DE 4   Amount, transaction                    000000150000
  DE 7   Transmission date and time             1128024900
  DE 11  System trace audit number              123456
  DE 12  Time, local transaction                084900
  DE 13  Date, local transaction                1128
  DE 22  Point of service entry mode            051
  DE 41  Card acceptor terminal ID              TERM0001
  DE 42  Card acceptor ID code                  MERCHANT0000001
  DE 49  Currency code, transaction             050
```

## What it does

- Decodes the MTI digit by digit, rather than matching whole codes against a table
- Reads primary and secondary bitmaps in either hex or packed-binary encoding
- Handles fixed, LLVAR and LLLVAR length encodings
- Redacts PAN, track data, PIN blocks and expiry in every log-facing output path
- Fails loudly, with the byte offset, when the message and the spec disagree

## What it does not do

No encoding (yet), no EMV tag parsing inside DE 55, no network-specific dialects. The
field catalogue is the ISO 8583:1987 baseline and is meant to be copied per interchange
with `Iso8583Spec#with`, because a shared global spec is a bug waiting for its first
certification run.

## The three traps

**Bit 1 is not data element 1.** In the primary bitmap, bit 1 signals that a secondary
bitmap follows. Read it as a field and every subsequent field is off by eight bytes.

**Field order is load-bearing.** Fields follow the bitmap in ascending data element
order, with nothing on the wire to re-identify them. Hold the present-field set in an
unordered collection and you will parse the correct number of fields and assign every
value to the wrong one. This parser keeps a `SortedSet` for exactly that reason — the
first version of it used `Set.copyOf` and the test suite caught it immediately.

**A length prefix is not part of the value.** LLVAR spends two characters on length,
LLLVAR three. One digit of drift desynchronises the rest of the message, which is why
the parser reports a non-numeric length prefix as "the previous field is probably the
wrong length" rather than as a bad character.

## Redaction

`Iso8583Message#toString` and `#describe` are redacted, and raw values are reachable
only through `field(int)`. That asymmetry is deliberate: the convenient debugging move
should also be the compliant one. PCI DSS permits displaying the first six and last four
PAN digits; track data, PIN blocks and expiry dates have no safe partial form, so they
are replaced entirely. Parse exceptions never quote field contents, because a parse
failure on a payments link is usually logged.

## Tests

```
$ java -cp out dev.hozaifa.iso8583.Iso8583Tests
25 passed, 0 failed
```

No test runner, no dependencies. A JDK 17+ is the whole toolchain.

## Licence

MIT.
