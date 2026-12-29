# Sourced by setup.sh and build.sh. Changes nothing outside this project.
export APP="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
export ROOT="$(dirname "$APP")"
export TOOLS="$ROOT/.tools"
export NDK="$TOOLS/android-ndk-r21e"
export JAR="$TOOLS/android-4.4.2/android.jar"
[ -n "${JAVA_HOME:-}" ] && PATH="$JAVA_HOME/bin:$PATH"
export PATH="$TOOLS/android-14:$PATH"
for need in java javac keytool make curl unzip openssl python3; do
    command -v "$need" >/dev/null || { echo "Missing: $need (Java needs a JDK, version 17 is tested)" >&2; exit 1; }
done
