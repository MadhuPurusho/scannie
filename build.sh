#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

# Use a standard SDK installation or explicit paths to standalone SDK packages.
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -n "$sdk" ]]; then
    tools="${BUILD_TOOLS:-$sdk/build-tools/35.0.0}"
    jarfile="${ANDROID_JAR:-$sdk/platforms/android-35/android.jar}"
else
    tools="${BUILD_TOOLS:-$PWD/.tools/android-15}"
    jarfile="${ANDROID_JAR:-$PWD/.tools/android-35/android.jar}"
fi
if [[ -z "${JAVA_HOME:-}" && -d .tools/amazon-corretto-17.jdk ]]; then
    export JAVA_HOME="$PWD/.tools/amazon-corretto-17.jdk/Contents/Home"
fi
export PATH="${JAVA_HOME:+$JAVA_HOME/bin:}$tools:$PATH"
if [[ ! -r "$jarfile" || ! -r "$tools/core-lambda-stubs.jar" ]]; then
    echo "Set ANDROID_HOME to an SDK with Platform 35 and Build Tools 35.0.0. See README.md." >&2
    exit 1
fi
for tool in javac java keytool aapt2 d8 zip zipalign apksigner openssl; do
    command -v "$tool" >/dev/null || { echo "Missing build tool: $tool" >&2; exit 1; }
done

umask 077
out=$(mktemp -d)
trap 'rm -rf -- "$out"' EXIT
mkdir -p "$out/classes" "$out/dex" .keys
aapt2 compile --dir res -o "$out/res.zip"
aapt2 link --java "$out" -I "$jarfile" --manifest AndroidManifest.xml -o "$out/base.apk" "$out/res.zip"
javac -source 8 -target 8 -bootclasspath "$tools/core-lambda-stubs.jar:$jarfile" \
    -d "$out/classes" src/*.java "$out/org/paperleaf/notes/R.java"
d8 --release --min-api 28 --lib "$jarfile" --output "$out/dex" "$out"/classes/org/paperleaf/notes/*.class
zip -qj "$out/base.apk" "$out/dex/classes.dex"
zipalign -f 4 "$out/base.apk" "$out/app.apk"

if [[ ! -f .keys/app.p12 && ! -f .keys/password ]]; then
    openssl rand -hex 24 > .keys/password
    keytool -genkeypair -keystore .keys/app.p12 -storepass:file .keys/password \
        -alias paperleaf -keyalg RSA -keysize 3072 -validity 10000 -dname CN=scannie
elif [[ ! -s .keys/app.p12 || ! -s .keys/password ]]; then
    echo "Incomplete signing files. Restore your .keys backup before building." >&2
    exit 1
fi
apk="scannie-1.4.apk"
apksigner sign --ks .keys/app.p12 --ks-pass file:.keys/password --v4-signing-enabled false \
    --out "$out/$apk" "$out/app.apk"
apksigner verify --verbose "$out/$apk"
mv "$out/$apk" "$apk"
