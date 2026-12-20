#!/bin/bash
set -eu
export PATH="${JAVA_HOME:-$PWD/.tools/amazon-corretto-17.jdk/Contents/Home}/bin:$PATH"
out=$(mktemp -d)
javac -d "$out" src/Paper.java src/Pdf.java src/Library.java tests/Test.java
java -ea -Djava.awt.headless=true -cp "$out" org.paperleaf.notes.Test "$out"
echo "$out/test.pdf"
