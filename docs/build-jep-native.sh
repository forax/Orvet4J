#!/usr/bin/env bash
# Builds libjep.so against a python-build-standalone CPython distribution.
#
# The JEP native library must be built against the exact CPython distribution that
# Orvet ships: the same version, ABI and shared libpython library. The result is copied
# into src/main/resources/native/<platform>/libjep.so so it is bundled in the application
# jar and extracted into the runtime cache by ForeignPythonRuntime.
#
# Usage:
#   docs/build-jep-native.sh <python-version> <python-release> <platform-tag>
#
# Example (the default configuration of the project):
#   docs/build-jep-native.sh 3.14.10 20261110 x86_64-unknown-linux-gnu
#
# Requirements: a JDK (JAVA_HOME), gcc, and network access to download the
# python-build-standalone distribution and the JEP sources.
set -euo pipefail

PYTHON_VERSION="${1:-3.14.10}"
PYTHON_RELEASE="${2:-20261110}"
PLATFORM_TAG="${3:-x86_64-unknown-linux-gnu}"

: "${JAVA_HOME:?JAVA_HOME must point to a JDK}"

WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT

PROJECT_ROOT=$(cd "$(dirname "$0")/.." && pwd)
PLATFORM=${PLATFORM_TAG%%-unknown-*}
PLATFORM=${PLATFORM%%-apple-*}
ARCH=${PLATFORM_TAG%%-*}
case "$PLATFORM_TAG" in
  x86_64-unknown-linux-gnu) BUNDLE=linux-x86_64 ;;
  aarch64-unknown-linux-gnu) BUNDLE=linux-aarch64 ;;
  x86_64-apple-darwin) BUNDLE=macos-x86_64 ;;
  aarch64-apple-darwin) BUNDLE=macos-aarch64 ;;
  *) echo "unknown platform tag: $PLATFORM_TAG" >&2; exit 1 ;;
esac

echo "==> Downloading CPython ${PYTHON_VERSION}+${PYTHON_RELEASE} (${PLATFORM_TAG})"
curl -sL -o "$WORK/python.tar.gz" \
  "https://github.com/astral-sh/python-build-standalone/releases/download/${PYTHON_RELEASE}/cpython-${PYTHON_VERSION}%2B${PYTHON_RELEASE}-${PLATFORM_TAG}-install_only.tar.gz"
mkdir -p "$WORK/python-dist"
tar -xzf "$WORK/python.tar.gz" -C "$WORK/python-dist"

LIBPYTHON=$(find "$WORK/python-dist" -name 'libpython*.so*' -o -name 'libpython*.dylib' | head -1)
if [ -z "$LIBPYTHON" ]; then
  echo "the distribution does not contain a shared libpython library" >&2
  exit 1
fi
LIBDIR=$(dirname "$LIBPYTHON")
echo "    libpython: $LIBPYTHON"

echo "==> Checking out JEP 4.4.0"
git clone --depth 1 --branch v4.4.0 https://github.com/ninia/jep.git "$WORK/jep"

echo "==> Generating the JNI headers"
mkdir -p "$WORK/jep/build/include" "$WORK/jep/build/classes"
find "$WORK/jep/src/main/java" -name '*.java' > "$WORK/jep-sources.txt"
"$JAVA_HOME/bin/javac" -h "$WORK/jep/build/include" -d "$WORK/jep/build/classes" @"$WORK/jep-sources.txt"

echo "==> Building libjep.so"
cd "$WORK/jep"
# the standalone distributions are built with clang, override the compiler with gcc
CC=gcc CXX=g++ LDSHARED="gcc -shared -pthread" LDFLAGS="-L$LIBDIR" \
  "$WORK/python-dist/python/bin/python3" setup.py build_ext --inplace

echo "==> Bundling the native library and the JEP Python package"
NATIVE_DIR="$PROJECT_ROOT/src/main/resources/native/$BUNDLE"
mkdir -p "$NATIVE_DIR"
cp build/lib.*/jep/jep*.so "$NATIVE_DIR/libjep.so"
cp -R "$WORK/jep/src/main/python/jep/" "$PROJECT_ROOT/src/main/resources/native/jep-python/"

echo "==> Done: $NATIVE_DIR/libjep.so"
echo "    rebuild the application jar with: mvn package"
