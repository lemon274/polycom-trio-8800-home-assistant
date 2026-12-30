#!/usr/bin/env bash
# Builds and signs app/out/TrioLocal.apk for the addresses in config.env.
set -euo pipefail
umask 077
cd "$(dirname "$0")"
source ./env.sh
[ -f "$TOOLS/licenses/FLATBUFFERS-LICENSE" ] || { echo 'Run app/setup.sh first' >&2; exit 1; }
version=$(python3 "$ROOT/tools/settings.py" version)
number=$(python3 "$ROOT/tools/settings.py" number)
make -s -f native/Makefile ABI=armeabi-v7a -j"$(nproc)"
work="$APP/out/work"
rm -rf "$work"
mkdir -p "$work"/{archive/lib/armeabi-v7a,classes,gen/local/trio,assets/licenses} "$ROOT/keys"
python3 "$ROOT/tools/settings.py" java > "$work/gen/local/trio/Config.java"
python3 sounds/make.py "$work/assets/sounds" >/dev/null
cp "$TOOLS"/wake/*.tflite models/check.bin "$work/assets/"
cp "$TOOLS"/licenses/* "$work/assets/licenses/"
cp out/apk/lib/armeabi-v7a/libtrio.so "$work/archive/lib/armeabi-v7a/"
javac -encoding UTF-8 -source 8 -target 8 -bootclasspath "$JAR" -Xlint:-options -d "$work/classes" src/local/trio/*.java "$work/gen/local/trio/Config.java"
(cd "$work/classes"; python3 -m zipfile -c "$work/app.jar" .)
d8 --release --min-api 19 --lib "$JAR" --output "$work/archive" "$work/app.jar"
aapt package -f -M AndroidManifest.xml --version-code "$number" --version-name "$version" -A "$work/assets" -I "$JAR" -F "$work/raw.apk"
(cd "$work/archive"; aapt add "$work/raw.apk" classes.dex lib/armeabi-v7a/*.so >/dev/null)
zipalign -f 4 "$work/raw.apk" "$work/aligned.apk"
# Keep keys/ safe: Android only updates an app signed with the same key.
key="$ROOT/keys/app.p12"
password="$ROOT/keys/password"
if [ ! -f "$key" ]; then
    openssl rand -hex 24 > "$password"
    keytool -genkeypair -alias app -storetype PKCS12 -keyalg RSA -keysize 3072 -validity 9125 -dname 'CN=Trio Local' -keystore "$key" -storepass:file "$password" >/dev/null
fi
apksigner sign --ks "$key" --ks-pass "file:$password" --v1-signing-enabled true --v2-signing-enabled true --v4-signing-enabled false --out out/TrioLocal.apk "$work/aligned.apk"
apksigner verify --min-sdk-version 19 out/TrioLocal.apk
echo "$version-$number" > out/version
echo "Built app/out/TrioLocal.apk, version $version, build $number"
