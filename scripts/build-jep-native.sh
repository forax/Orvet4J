#!/usr/bin/env bash
# Builds the JEP native library against a python-build-standalone CPython distribution.
#
# The JEP native library must be built against the exact CPython distribution that
# Orvet ships: the same version, ABI and shared libpython library. The result is copied
# into src/main/resources/native/<platform>/libjep.so (libjep.dylib on macOS) so it is
# bundled in the application jar and extracted into the runtime cache by
# ForeignPythonRuntime.
#
# Usage:
#   scripts/build-jep-native.sh [python-version] [python-release] [platform-tag]
#
# The platform tag defaults to the platform of the current machine, one of:
#   x86_64-unknown-linux-gnu, aarch64-unknown-linux-gnu,
#   x86_64-apple-darwin, aarch64-apple-darwin
#
# Example (the default configuration of the project):
#   scripts/build-jep-native.sh 3.14.10 20261110 x86_64-unknown-linux-gnu
#
# The same build can be triggered from Maven with:
#   mvn package -Pbuild-jep-native
#
# Requirements: a JDK (JAVA_HOME, or a 'java' command on the PATH that belongs to a JDK),
# a C compiler (gcc on Linux, the clang of the Xcode Command Line Tools on macOS) and
# network access to download the python-build-standalone distribution and the JEP sources.
set -euo pipefail

PYTHON_VERSION="${1:-3.14.10}"
PYTHON_RELEASE="${2:-20261110}"
PLATFORM_TAG="${3:-}"

# ---------------------------------------------------------------------------------------------
# JDK resolution: honor JAVA_HOME, otherwise derive it from the 'java' of the PATH
# (a JDK started from Maven does not always export JAVA_HOME).
if [ -z "${JAVA_HOME:-}" ] || [ ! -d "${JAVA_HOME:-}" ]; then
  if ! command -v java > /dev/null 2>&1; then
    echo "no JDK found: set JAVA_HOME to a JDK or put a 'java' command on the PATH" >&2
    exit 1
  fi
  JAVA_HOME=$(java -XshowSettings:properties -version 2>&1 | sed -n 's/^[[:space:]]*java\.home = //p')
fi
if [ ! -x "$JAVA_HOME/bin/javac" ]; then
  echo "JAVA_HOME '$JAVA_HOME' does not point to a JDK (no bin/javac found)" >&2
  exit 1
fi
export JAVA_HOME

WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT

PROJECT_ROOT=$(cd "$(dirname "$0")/.." && pwd)

# ---------------------------------------------------------------------------------------------
# Platform resolution: use the tag given as argument, or detect it from the current machine.
if [ -z "$PLATFORM_TAG" ]; then
  case "$(uname -s)" in
    Linux) OS_TAG=unknown-linux-gnu ;;
    Darwin) OS_TAG=apple-darwin ;;
    *) echo "unsupported operating system '$(uname -s)', provide a platform tag" >&2; exit 1 ;;
  esac
  case "$(uname -m)" in
    x86_64|amd64) ARCH_TAG=x86_64 ;;
    aarch64|arm64) ARCH_TAG=aarch64 ;;
    *) echo "unsupported architecture '$(uname -m)', provide a platform tag" >&2; exit 1 ;;
  esac
  PLATFORM_TAG="${ARCH_TAG}-${OS_TAG}"
fi
case "$PLATFORM_TAG" in
  x86_64-unknown-linux-gnu) BUNDLE=linux-x86_64 ;;
  aarch64-unknown-linux-gnu) BUNDLE=linux-aarch64 ;;
  x86_64-apple-darwin) BUNDLE=macos-x86_64 ;;
  aarch64-apple-darwin) BUNDLE=macos-aarch64 ;;
  *) echo "unknown platform tag: $PLATFORM_TAG" >&2; exit 1 ;;
esac
IS_MACOS=0
case "$PLATFORM_TAG" in
  *apple-darwin) IS_MACOS=1 ;;
esac

echo "==> Downloading CPython ${PYTHON_VERSION}+${PYTHON_RELEASE} (${PLATFORM_TAG})"
curl -sfL -o "$WORK/python.tar.gz" \
  "https://github.com/astral-sh/python-build-standalone/releases/download/${PYTHON_RELEASE}/cpython-${PYTHON_VERSION}%2B${PYTHON_RELEASE}-${PLATFORM_TAG}-install_only.tar.gz"
mkdir -p "$WORK/python-dist"
tar -xzf "$WORK/python.tar.gz" -C "$WORK/python-dist"

# libpython may be a .so (Linux) or a .dylib (macOS); '|| true' protects against a
# spurious SIGPIPE failure of find when 'head' exits first.
LIBPYTHON=$( { find "$WORK/python-dist" \( -name 'libpython*.so*' -o -name 'libpython*.dylib' \) -print 2>/dev/null; } | head -1 || true)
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

echo "==> Building the JEP native library"
cd "$WORK/jep"
PYTHON_BIN="$WORK/python-dist/python/bin/python3"
if [ ! -x "$PYTHON_BIN" ]; then
  echo "python executable not found: $PYTHON_BIN" >&2
  exit 1
fi
# recent python-build-standalone distributions do not ship setuptools, but the
# setup.py of JEP requires it
if ! "$PYTHON_BIN" -c "import setuptools" > /dev/null 2>&1; then
  echo "==> Bootstrapping setuptools into the CPython distribution"
  "$PYTHON_BIN" -m pip install --no-input --quiet setuptools
fi
if [ "$IS_MACOS" = 1 ]; then
  # On macOS, let the sysconfig of the distribution drive the build: Python extensions
  # are linked as bundles (clang -bundle) and the standalone distributions are built
  # with clang, so overriding the compiler like on Linux breaks the link step.
  LDFLAGS="-L$LIBDIR" "$PYTHON_BIN" setup.py build_ext --inplace
else
  # the standalone distributions are built with clang, override the compiler with gcc
  CC=gcc CXX=g++ LDSHARED="gcc -shared -pthread" LDFLAGS="-L$LIBDIR" \
    "$PYTHON_BIN" setup.py build_ext --inplace
fi

echo "==> Bundling the native library and the JEP Python package"
NATIVE_DIR="$PROJECT_ROOT/src/main/resources/native/$BUNDLE"
# the extension is built into build/lib.*/jep/ and, with --inplace, also copied
# into src/main/python/
LIBJEP=$( { find build src/main/python \( -name 'jep*.so' -o -name 'jep*.dylib' \) -print 2>/dev/null; } | head -1 || true)
if [ -z "$LIBJEP" ]; then
  echo "the JEP build did not produce a native library" >&2
  exit 1
fi
mkdir -p "$NATIVE_DIR"
# the resource is named libjep.dylib on macOS, libjep.so elsewhere, to match ForeignPythonRuntime
LIBJEP_RESOURCE=libjep.so
if [ "$IS_MACOS" = 1 ]; then
  LIBJEP_RESOURCE=libjep.dylib
fi
cp "$LIBJEP" "$NATIVE_DIR/$LIBJEP_RESOURCE"
# '/.' copies the content of the package, not the directory itself (BSD cp semantics)
cp -R "$WORK/jep/src/main/python/jep/." "$PROJECT_ROOT/src/main/resources/native/jep-python/"

echo "==> Done: $NATIVE_DIR/$LIBJEP_RESOURCE"
echo "    rebuild the application jar with: mvn package"
