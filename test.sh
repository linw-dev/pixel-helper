#!/bin/bash
set -euo pipefail

project_dir="$(cd "$(dirname "$0")" && pwd)"
sdk_dir="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}"
android_jar="$sdk_dir/platforms/android-36/android.jar"
json_jar="${JSON_JAR:-$HOME/.m2/repository/com/vaadin/external/google/android-json/0.0.20131108.vaadin1/android-json-0.0.20131108.vaadin1.jar}"
build_dir="$project_dir/build"

if [[ ! -f "$build_dir/classes/cn/lin/wificalling/RootBridge.class" ]]; then
    printf 'Run ./compile.sh or ./build.sh before ./test.sh.\n' >&2
    exit 1
fi
if [[ ! -f "$json_jar" ]]; then
    printf 'Set JSON_JAR to an Android-compatible org.json JVM implementation.\n' >&2
    exit 1
fi
if [[ ! -f "$android_jar" ]]; then
    printf 'Missing compile SDK: %s\n' "$android_jar" >&2
    exit 1
fi

# Keep the actual org.json implementation before the Android SDK's runtime stubs.
classpath="$json_jar:$android_jar:$build_dir/classes:$project_dir/libs/*"
test_sources=()
if (( $# )); then
    for name in "$@"; do
        test_sources+=("$project_dir/tests/${name%Test}Test.java")
    done
else
    test_sources=("$project_dir"/tests/*Test.java)
fi
mkdir -p "$build_dir/tests"
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" --release 8 -encoding UTF-8 -cp "$classpath" \
    -d "$build_dir/tests" "${test_sources[@]}"

cd "$project_dir"
for source in "${test_sources[@]}"; do
    suite="${source##*/}"
    suite="${suite%.java}"
    "${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$build_dir/tests:$classpath" "cn.lin.wificalling.$suite"
done
printf 'Passed: %s test classes.\n' "${#test_sources[@]}"
