#!/bin/sh
# Build nxDumpMerger APK from source.
# Needs: openjdk (javac, keytool), d8, aapt2, apksigner, python3, android.jar (API 33).
# Produces: nxdumpmerger-app/build/nxdumpmerger.apk
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_HOME:-$HOME/android-sdk}"
BT="$SDK/build-tools/35.0.0"
JAR="$SDK/platforms/android-33/android.jar"

export ANDROID_HOME="$SDK"

# Locate build-tools: prefer the SDK directory, fall back to PATH (d8's dir)
if [ ! -d "$BT" ]; then
  D8_PATH="$(command -v d8 2>/dev/null || true)"
  if [ -n "$D8_PATH" ]; then
    BT="$(dirname "$D8_PATH")"
  fi
fi

# Locate android.jar
if [ ! -f "$JAR" ]; then
  JAR="$(find "$SDK/platforms" -name android.jar 2>/dev/null | head -1 || true)"
fi

for tool in javac keytool python3; do
  if ! command -v "$tool" > /dev/null 2>&1; then
    echo "ERROR: required tool '$tool' not found in PATH" >&2
    exit 1
  fi
done

# Add build-tools to PATH so d8, aapt2, apksigner are found
if [ -d "$BT" ]; then
  export PATH="$BT:$PATH"
fi

for tool in d8 aapt2 apksigner; do
  if ! command -v "$tool" > /dev/null 2>&1; then
    echo "ERROR: required tool '$tool' not found (expected in $BT)" >&2
    exit 1
  fi
done

if [ -z "$JAR" ] || [ ! -f "$JAR" ]; then
  echo "ERROR: android.jar not found in $SDK/platforms" >&2
  exit 1
fi

STAGE="$ROOT/build/apk"
APK="$ROOT/build/nxdumpmerger.apk"

rm -rf "$STAGE"
mkdir -p "$STAGE/classes" "$STAGE/lib/arm64-v8a"

echo "[1/6] Compiling Java sources..."
javac -Xlint:-options --release 11 -encoding UTF-8 \
  -classpath "$JAR" -d "$STAGE/classes" \
  $(find "$ROOT/src" -name '*.java')

echo "[2/6] Converting to DEX (d8)..."
d8 --release --min-api 21 --lib "$JAR" --output "$STAGE" \
  $(find "$STAGE/classes" -name '*.class')

echo "[3/6] Compiling resources (aapt2 compile)..."
"$BT/aapt2" compile --dir "$ROOT/res" -o "$STAGE/res.zip" 2>/dev/null || \
"$BT/aapt2" compile -o "$STAGE/res.zip" "$ROOT/res/values/strings.xml"

echo "[4/6] Linking resources + manifest (aapt2 link)..."
"$BT/aapt2" link --manifest "$ROOT/AndroidManifest.xml" -I "$JAR" \
  -R "$STAGE/res.zip" --auto-add-overlay --debug-mode -o "$STAGE/base.apk"

echo "[5/6] Packaging classes.dex into APK..."
python3 -c "import zipfile, os; os.chdir('$STAGE'); zf = zipfile.ZipFile('base.apk', 'a'); zf.write('classes.dex'); zf.close()"
# zipalign not available; skip (alignment is optional)
cp "$STAGE/base.apk" "$STAGE/aligned.apk"

echo "[6/6] Signing APK..."
DEBUG_KS="$HOME/.android/debug.keystore"
if [ ! -f "$DEBUG_KS" ]; then
  mkdir -p "$(dirname "$DEBUG_KS")"
  keytool -genkeypair -keystore "$DEBUG_KS" -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US" > /dev/null 2>&1 || true
fi
apksigner sign --ks "$DEBUG_KS" --ks-pass pass:android --key-pass pass:android \
  --out "$APK" "$STAGE/aligned.apk" 2>/dev/null || \
apksigner sign --ks "$DEBUG_KS" --ks-pass pass:android --key-pass pass:android "$APK" "$STAGE/aligned.apk"

echo ""
echo "APK built: $APK"
ls -la "$APK"
