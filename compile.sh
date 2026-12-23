#!/bin/bash
set -euo pipefail
project_dir="$(cd "$(dirname "$0")" && pwd)"
sdk_dir="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}"
build_tools_dir="$sdk_dir/build-tools/36.1.0"
android_jar="$sdk_dir/platforms/android-36/android.jar"
build_dir="$project_dir/build"
mkdir -p "$build_dir/generated" "$build_dir/classes"
"$build_tools_dir/aapt2" compile --dir "$project_dir/res" -o "$build_dir/resources.zip"
"$build_tools_dir/aapt2" link -I "$android_jar" --manifest "$project_dir/AndroidManifest.xml" \
    --custom-package cn.lin.wificalling --java "$build_dir/generated" -o "$build_dir/base.apk" "$build_dir/resources.zip"
"$build_tools_dir/aidl" --lang=java --min_sdk_version=33 -I "$project_dir/src" \
    -p "$sdk_dir/platforms/android-36/framework.aidl" -o "$build_dir/generated" \
    "$project_dir/src/cn/lin/wificalling/IPrivilegedService.aidl"
generated=()
while IFS= read -r -d '' path; do generated+=("$path"); done < <(find "$build_dir/generated" -type f -name '*.java' -print0)
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" --release 8 -encoding UTF-8 -cp "$android_jar:$project_dir/libs/*" \
    -d "$build_dir/classes" "${generated[@]}"
classpath="$android_jar:$build_dir/classes"
for library in "$project_dir"/libs/*.jar; do classpath="$classpath:$library"; done
sources=()
while IFS= read -r -d '' path; do sources+=("$path"); done < <(find "$project_dir/src" -type f -name '*.kt' -print0)
bash "$project_dir/tools/kotlinc.sh" -classpath "$classpath" -d "$build_dir/classes" "${sources[@]}"
