#!/usr/bin/env bash
# Downloads the pinned build tools and models into .tools (about 1.3 GB to download, 3 GB on disk).
# Safe to run again: finished parts are skipped. Linux x86-64 only.
set -euo pipefail
cd "$(dirname "$0")"
source ./env.sh
mkdir -p "$TOOLS/downloads" "$TOOLS/wake" "$TOOLS/licenses"
cd "$TOOLS"
get() { # url file sha256
    if ! echo "$3  downloads/$2" | sha256sum -c --status 2>/dev/null; then
        echo "Downloading $2"
        curl -fsSL --retry 3 "$1" -o "downloads/$2"
        echo "$3  downloads/$2" | sha256sum -c --quiet
    fi
}
# Unpacks beside the target and renames at the end, so an interrupted run never leaves half a folder.
unpack() { # file folder-inside-archive target
    rm -rf unpacking
    mkdir unpacking
    case "$1" in
        *.zip) unzip -q "downloads/$1" -d unpacking ;;
        *) tar xzf "downloads/$1" -C unpacking ;;
    esac
    mv "unpacking/$2" "$3"
    rm -rf unpacking "downloads/$1"
}
google=https://dl.google.com/android/repository
raw=https://raw.githubusercontent.com
github=https://codeload.github.com
if [ ! -d android-14 ]; then
    get $google/build-tools_r34-linux.zip build-tools.zip e858c4b60069d0431051b225d384413b1643e1289b00a4825aed347f25bd510f
    unpack build-tools.zip android-14 android-14
fi
if [ ! -d android-4.4.2 ]; then
    get $google/android-19_r04.zip android-19.zip 5efc3a3a682c1d49128daddb6716c433edf16e63349f32959b6207524ac04039
    unpack android-19.zip android-4.4.2 android-4.4.2
fi
if [ ! -d android-ndk-r21e ]; then
    get $google/android-ndk-r21e-linux-x86_64.zip ndk.zip ad7ce5467e18d40050dc51b8e7affc3e635c85bd8c59be62de32352328ed467e
    unpack ndk.zip android-ndk-r21e android-ndk-r21e
fi
if [ ! -d opus-1.5.2 ]; then
    get https://downloads.xiph.org/releases/opus/opus-1.5.2.tar.gz opus.tar.gz 65c1d2f78b9f2fb20082c38cbe47c951ad5839345876e46941612ee87f9a7ce1
    unpack opus.tar.gz opus-1.5.2 opus-1.5.2
fi
# GitHub builds these two archives on request. If a checksum ever changes, compare the contents before updating it.
if [ ! -d wake/tflm ]; then
    esp=1d427287f97f1975ae1b51831923d8b1e43b175e
    get $github/espressif/esp-tflite-micro/tar.gz/$esp tflm.tar.gz 132ee2e394baa69d7ef85dee7c1b220fbef32c3866c5be8680f2b8d0aee8b902
    unpack tflm.tar.gz esp-tflite-micro-$esp wake/tflm
fi
if [ ! -d wake/kissfft-131.1.0 ]; then
    get $github/mborgerding/kissfft/tar.gz/refs/tags/131.1.0 kissfft.tar.gz 76c1aac87ddb7258f34b08a13f0eebf9e53afa299857568346aa5c82bcafaf1a
    unpack kissfft.tar.gz kissfft-131.1.0 wake/kissfft-131.1.0
fi
lib=tensorflow/lite/experimental/microfrontend/lib
mkdir -p wake/$lib
if ! (cd wake/$lib; sha256sum -c --status "$APP/microfrontend.sha256" 2>/dev/null); then
    awk '{print $2}' "$APP/microfrontend.sha256" | xargs -P 6 -I{} curl -fsSL --retry 3 $raw/tensorflow/tensorflow/v2.12.0/$lib/{} -o wake/$lib/{}
    (cd wake/$lib; sha256sum -c --quiet "$APP/microfrontend.sha256")
fi
models=$raw/esphome/micro-wake-word-models/40ff33f57f8fc6ad71a75ef085abbf742495b225
get $models/models/v2/okay_nabu.tflite nabu.tflite 0689abe1912a95a3318a0d8cb2e67bad0cbcfe3e24dd6e050c75debddfb6f891
cp downloads/nabu.tflite wake/
rm -f wake/hey.tflite
if [ "$(python3 "$ROOT/tools/settings.py" WITH_HEY_NABU)" = 1 ]; then
    get $raw/TaterTotterson/microWakeWords/022fd4bdf98a61570ce8fffa6fe52482e1629e9d/microWakeWords/hey_nabu.tflite hey.tflite 0e78215f1691d215384e9456097a568a6555c783253ab4de1f27a6c90ec58fb3
    cp downloads/hey.tflite wake/
fi
curl -fsSL --retry 3 $raw/tensorflow/tensorflow/v2.12.0/LICENSE -o licenses/TENSORFLOW-LICENSE
curl -fsSL --retry 3 $models/LICENSE -o licenses/MODEL-LICENSE
curl -fsSL --retry 3 $models/NOTICE -o licenses/MODEL-NOTICE
cp opus-1.5.2/COPYING licenses/OPUS-LICENSE
cp wake/kissfft-131.1.0/COPYING licenses/KISSFFT-NOTICE
cp wake/kissfft-131.1.0/LICENSES/BSD-3-Clause licenses/KISSFFT-LICENSE
cp wake/tflm/LICENSE licenses/TFLM-LICENSE
cp wake/tflm/third_party/flatbuffers/LICENSE licenses/FLATBUFFERS-LICENSE 2>/dev/null || cp wake/tflm/third_party/flatbuffers/LICENSE.txt licenses/FLATBUFFERS-LICENSE
echo "Ready. Next: app/build.sh"
