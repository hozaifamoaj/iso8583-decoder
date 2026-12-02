# iso8583-decoder — working notes for Claude

## Build and test
```
./build.sh          # compiles to out/ and runs both suites
                    # parser: 25 passed, 0 failed
                    # authorisation idempotency: 33 passed, 0 failed
```
`set -e` plus a non-zero exit from either suite fails the build, so a green run means
both are green. `AuthDemo` prints the idempotency scenarios end to end:
`java -cp out dev.hozaifa.iso8583.auth.AuthDemo`.
JDK 17+ is the entire toolchain. No Maven, no Gradle, no JUnit — deliberately. The repo
has to clone and run for an editor or a prospect who will not install a build tool.
Do not add a dependency or a test runner without a reason that survives that constraint.

## Conventions
- `Iso8583Spec` is a per-link object, never a global constant. New dialects go through
  `with(FieldSpec...)`, not a flag or a boolean on the parser.
- The parser is strict. A message that does not match the spec is refused, not repaired.
  Leniency on a payments link settles wrong amounts for days before anyone notices.
- Every `Iso8583ParseException` names the data element and the byte offset, and never
  quotes field contents — parse failures get logged, and a log line with a PAN in it is
  an audit finding.
- `describe()` and `toString()` are redacted. Raw values only via `field(int)`, so
  reaching a real PAN reads as deliberate in review.
- `Bitmap.present` must stay a sorted set. See the comment in the constructor; this was
  a real bug, not a hypothetical one.
- `AuthorizationKey` is built only from fields that are mandatory on the link and that a
  retransmission repeats unchanged: DE 41, 11, 13, 12. Do not add DE 7 — transmission
  time changes on every resend, and the key silently stops matching. Do not add DE 4 —
  an amount in the key turns a disagreeing retry into a second authorisation. Both are
  covered by tests; adding either makes `AuthTests` fail.

## Not built yet, in rough priority order
1. Encoding (message -> wire), which the tests should exercise as a round trip
2. EMV TLV parsing inside DE 55
3. A worked Visa or Mastercard dialect as a second `Iso8583Spec` example
