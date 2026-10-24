#!/usr/bin/env bash
set -euo pipefail
module_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
android_sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}"
jdk_dir="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
cmake_bin="${CMAKE_BIN:-$android_sdk/cmake/3.22.1/bin/cmake}"
work_dir="$(mktemp -d "${TMPDIR:-/tmp}/eyue-mobi-host.XXXXXX")"
trap 'rm -rf "$work_dir"' EXIT
verify_sha() { printf '%s  %s\n' "$1" "$2" | shasum -a 256 -c -; }
archive="$work_dir/libmobi-v0.12.tar.gz"
if [[ -n "${MOBI_UPSTREAM_ARCHIVE:-}" ]]; then cp "$MOBI_UPSTREAM_ARCHIVE" "$archive";
else curl --fail --location --silent --show-error https://github.com/bfabiszewski/libmobi/archive/refs/tags/v0.12.tar.gz -o "$archive"; fi
verify_sha 78826d161c02ce93ff1cd62838b4d749df754f52185474b82e4093badf4689c1 "$archive"
tar -xzf "$archive" -C "$work_dir"
jsoup="$work_dir/jsoup.jar"
if [[ -n "${MOBI_JSOUP_JAR:-}" ]]; then cp "$MOBI_JSOUP_JAR" "$jsoup";
else curl --fail --location --silent --show-error https://repo.maven.apache.org/maven2/org/jsoup/jsoup/1.18.3/jsoup-1.18.3.jar -o "$jsoup"; fi
verify_sha 5be1ccd3228ae5fd6eed1bd6d827bac2bc65b91c20e9957d16ea65f739f15302 "$jsoup"
# Studio's JBR omits JNI development headers. The NDK JNI C ABI is VM-neutral and works on
# the host too; copy only this header so Android's libc headers never shadow host headers.
mkdir -p "$work_dir/include" "$work_dir/classes" "$work_dir/results"
cp "$android_sdk/ndk/27.1.12297006/toolchains/llvm/prebuilt/$(uname -s | tr '[:upper:]' '[:lower:]')-x86_64/sysroot/usr/include/jni.h" "$work_dir/include/"
"$cmake_bin" -S "$module_dir/src/main/cpp" -B "$work_dir/native" -DCMAKE_BUILD_TYPE=Debug -DEYUE_HOST_JNI_INCLUDE="$work_dir/include"
"$cmake_bin" --build "$work_dir/native" -j 4
"$jdk_dir/bin/javac" --release 17 -cp "$jsoup" -d "$work_dir/classes" "$module_dir"/src/main/java/com/eyue/reader/mobi/*.java "$module_dir/src/test/java/com/eyue/reader/mobi/ConverterHostTest.java"
"$jdk_dir/bin/java" -Djava.library.path="$work_dir/native" -cp "$work_dir/classes:$jsoup" com.eyue.reader.mobi.ConverterHostTest "$work_dir/libmobi-0.12/tests/samples" "$work_dir/results"
if [[ -n "${EPUBCHECK_JAR:-}" ]]; then
    for epub in "$work_dir/results/"*.epub; do "$jdk_dir/bin/java" -jar "$EPUBCHECK_JAR" "$epub"; done
fi
if [[ -n "${MOBI_TEST_ARTIFACTS_DIR:-}" ]]; then
    mkdir -p "$MOBI_TEST_ARTIFACTS_DIR"
    cp "$work_dir/results/"*.epub "$MOBI_TEST_ARTIFACTS_DIR/"
fi
