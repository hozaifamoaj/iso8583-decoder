# Three ways an ISO 8583 parser desynchronises, and how to make each one loud

Every card transaction you have ever made was, at some point in its life, a flat string
of digits with no delimiters in it. No JSON, no XML, no length-prefixed envelope around
the whole thing. Just a type, a presence map, and then field after field packed end to
end, where the only thing telling the receiver that field 4 has stopped and field 7 has
started is that both sides agreed in advance how long field 4 is.

That design is from 1987 and it is still carrying the overwhelming majority of card
authorisation traffic. It works. But it has a specific failure mode that anyone who has
run a card switch will recognise instantly: desynchronisation. One field read one
character too long, and every field after it is garbage — not obviously garbage, which
would be fine, but plausibly garbage. An amount that parses cleanly as a number and is
wrong by three orders of magnitude. A terminal ID that is the last eight characters of a
merchant name.

I have spent the last few years building card issuing systems, and the thing I would
tell anyone writing their first ISO 8583 parser is that the format has exactly three
structural traps. Each one produces desync. Each one is avoidable, but only if you know
it is there. What follows is all three, with a small parser I wrote to make them
explicit.

## The anatomy, briefly

An ISO 8583 message has three parts in sequence: a four-digit message type indicator
(MTI), one or two bitmaps, and the data elements the bitmaps claim are present.

The MTI is where people start making the first mistake, which is treating it as an
opaque code to look up. It isn't. Each of the four digits is an independent dimension:
version, message class, function, and origin. Once you read it that way, the codes stop
needing memorisation. `0100` is an ISO 8583:1987 authorisation request from an acquirer.
`0110` is its response — same class, function digit incremented. `0420` is a reversal
advice. `0800` is network management, the keep-alive that proves the link is up.

```java
public String functionName() {
    return switch (function) {
        case '0' -> "Request";
        case '1' -> "Request response";
        case '2' -> "Advice";
        case '3' -> "Advice response";
        case '4' -> "Notification";
        // ...
    };
}
```

That is not a clever abstraction. It is just declining to flatten four dimensions into
one lookup table, and it pays for itself the first time you see an MTI nobody has
documented and can still say what it probably is.

## Trap one: bit 1 is not data element 1

The bitmap is a 64-bit presence map. Bit *n* set means data element *n* follows. Except
for bit 1, which does not mean "data element 1 is present". It means a second bitmap
follows this one, extending the addressable range from 64 fields to 128.

Read bit 1 as a field and you will attempt to parse eight bytes of the secondary bitmap
as though it were a data element, and from there nothing recovers. The fix is one line,
but it has to be a deliberate one:

```java
Set<Integer> bits = new TreeSet<>();
collect(primaryBytes, 0, bits);

boolean hasSecondary = bits.remove(1);
if (hasSecondary) {
    String secondary = cursor.take(message, charsPerBitmap, "secondary bitmap");
    collect(toBytes(secondary, encoding), 64, bits);
}
```

`bits.remove(1)` doing double duty as both the test and the removal is the part worth
copying. It makes it structurally impossible to check for the secondary bitmap and
forget to take bit 1 out of the field set, because they are the same statement.

While we are here: the bitmap arrives in one of two encodings, and which one is not your
choice. On a production link it is normally eight packed binary bytes. In logs,
simulators and certification tooling it is almost always sixteen ASCII hex characters.
Supporting both is not gold-plating; it is the difference between your parser being
usable against a capture file and not.

## Trap two: field order is load-bearing

Here is the one that cost me an hour while writing this, which is the best argument I
can make for how easy it is to hit.

The data elements follow the bitmap in ascending field-number order. There is nothing on
the wire that re-identifies them — no tags, no names, no offsets. The bitmap says which
fields are coming, and their order is implied entirely by their numbers.

So your parser holds a set of present field numbers and iterates it. I built that set as
a `TreeSet`, which is sorted, and then did this on the way out:

```java
private Bitmap(Set<Integer> present, boolean secondaryPresent) {
    this.present = Set.copyOf(present);   // wrong
    this.secondaryPresent = secondaryPresent;
}
```

`Set.copyOf` returns an immutable set with *unspecified iteration order*. The sortedness
is gone. The parser then reads the correct number of fields, consumes exactly the right
number of characters, and assigns every single value to the wrong field — and because
most ISO 8583 fields are numeric strings of similar length, a good proportion of those
assignments look entirely reasonable.

My test suite caught it because one assertion checked that the message ends exactly
where the last field ends. That assertion is worth writing on day one:

```java
if (!cursor.exhausted(message)) {
    throw new Iso8583ParseException(
        "%d trailing characters after the last field named by the bitmap, at offset %d"
            .formatted(message.length() - cursor.position(), cursor.position()));
}
```

A length-consistency check at the end of parsing is the cheapest desync detector there
is. It will not tell you which field drifted, but it will tell you that one did, which
is the hard part. The corrected version keeps the order explicitly, with a comment
saying why, because this is precisely the kind of line a future reader will "simplify":

```java
// Ascending order is load-bearing: the fields follow the bitmap in data element
// order, with nothing on the wire to re-identify them. An unordered Set here
// parses the right number of fields and assigns every value to the wrong one.
this.present = Collections.unmodifiableSortedSet(new TreeSet<>(present));
```

## Trap three: the length prefix is not part of the value

Variable-length fields carry their own length. LLVAR spends two characters on it, LLLVAR
three. Field 2, the primary account number, is LLVAR with a maximum of 19, so a 16-digit
PAN arrives as `164111111111111111` — the `16` is the length, and it is not part of the
card number.

Off-by-one here is the classic. Read the length digits as part of the value and
everything shifts. Read one digit of a three-digit prefix and you will interpret a
length of `999` as `99`, silently truncating a field and desyncing the rest.

The useful move is not just to parse the prefix correctly but to recognise that a bad
prefix is almost never a bad prefix. It is a symptom of the previous field being the
wrong length:

```java
if (!lengthDigits.chars().allMatch(Character::isDigit)) {
    throw new Iso8583ParseException(
        "length prefix for DE %d is not numeric at offset %d; the previous field is probably the wrong length"
            .formatted(fieldSpec.number(), cursor.position() - lengthDigits.length()));
}
```

That error message is doing real work. When you are on a certification call with an
acquirer and a message will not parse, "DE 35 length prefix is not numeric, the previous
field is probably wrong" sends you to look at your DE 32 definition. "Invalid character"
sends you nowhere.

## The thing that is not a trap but will still hurt you

There is no such thing as an ISO 8583 implementation. There are only dialects.

ISO 8583 defines the shape of a message. Visa, Mastercard and every domestic switch then
layer their own rules on top. Field 22, point-of-service entry mode, is three digits in
the 1987 spec and four in many 1993-era dialects. Fields 60 to 63 and 120 to 127 are
"reserved for private use", which in practice means they contain whatever the two
endpoints agreed, and the agreement lives in a PDF.

So the field catalogue cannot be a global constant. It has to be a per-link object:

```java
Iso8583Spec visaLink = Iso8583Spec.iso1987Baseline()
        .with(FieldSpec.fixed(22, "Point of service entry mode", 4));
```

Every parser I have seen that hardcoded one field table eventually grew a boolean, then
three booleans, then a flag enum. Start with a spec per interchange and that whole
evolution does not happen.

## Be strict

The last decision is a philosophical one and it matters more than any of the above.

When a message does not match the spec, you can be lenient — skip the field, log a
warning, carry on — or strict: refuse the message. Lenience is tempting because a
payments link that stays up looks healthier than one that rejects traffic.

It is the wrong call. A lenient parser on a desynced link keeps running and keeps
settling wrong amounts, and you find out at reconciliation, days later, across thousands
of transactions. A strict parser rejects the message, the acquirer gets a decline, the
alert fires, and the blast radius is one transaction. Declines are recoverable.
Mis-settled money is a reconciliation project.

The corollary is that your errors have to be good enough to act on. Every exception in
the parser names the data element and the byte offset, and none of them quote field
contents — because a parse failure gets logged, and a log line with a PAN in it is an
audit finding rather than a debugging aid. The same reasoning drives the redaction
asymmetry: `describe()` and `toString()` mask everything sensitive, and raw values are
reachable only through `field(int)`, so the lazy debugging move is also the compliant
one, and getting at a real PAN reads as a deliberate act in code review.

```
DE 2   Primary account number    411111******1111
DE 52  PIN data                  [redacted, 16 characters]
```

PCI DSS lets you display the first six and last four digits of a PAN. Track data, PIN
blocks and expiry dates have no safe partial form, so they are not partially masked —
they are replaced.

## Summary

Three traps, and each has a one-line defence:

1. **Bit 1 means a secondary bitmap, not field 1.** Remove it from the field set in the
   same statement that tests for it.
2. **Fields arrive in ascending order and nothing on the wire re-identifies them.** Keep
   the field set sorted, say why in a comment, and assert that the message ends where
   the last field ends.
3. **Length prefixes are metadata.** Parse them separately, and report a bad prefix as a
   problem with the previous field.

And one rule that is not about parsing at all: be strict, make the errors specific, and
make redaction the default rather than the discipline. The format is forty years old and
is not going anywhere. It rewards being read carefully exactly once.

*The parser in this article is about 400 lines of dependency-free Java with a
self-contained test suite — no build tool, no test runner, just a JDK. Source:
github.com/hozaifamoaj/iso8583-decoder*
