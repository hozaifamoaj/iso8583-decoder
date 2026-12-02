#!/usr/bin/env bash
set -euo pipefail
rm -rf out
javac -d out $(find src -name '*.java')

echo "== parser =="
java -cp out dev.hozaifa.iso8583.Iso8583Tests

echo
echo "== authorisation idempotency =="
java -cp out dev.hozaifa.iso8583.auth.AuthTests
