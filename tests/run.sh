#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

jdk="${JAVA_HOME:-$PWD/.tools/amazon-corretto-17.jdk/Contents/Home}"
export PATH="$jdk/bin:$PATH"
output=$(mktemp -d)

# Compile only the classes that can run without an Android device.
javac -d "$output" \
    src/Paper.java \
    src/Pdf.java \
    src/Library.java \
    tests/Test.java

java -ea -Djava.awt.headless=true -cp "$output" org.paperleaf.notes.Test "$output"
echo "$output/test.pdf"
