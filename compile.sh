#!/bin/bash
set -euo pipefail
project_dir="$(cd "$(dirname "$0")" && pwd)"
source "$project_dir/tools/target.sh"
mkdir -p "$build_dir/generated" "$build_dir/classes"
"$build_tools_dir/aapt2" compile --dir "$project_dir/res" -o "$build_dir/resources.zip"
"$build_tools_dir/aapt2" link -I "$android_jar" --manifest "$manifest" "${link_options[@]}" \
    --java "$build_dir/generated" -o "$build_dir/base.apk" "$build_dir/resources.zip"
if [[ "$target" == full ]]; then
    "$build_tools_dir/aidl" --lang=java --min_sdk_version=33 -I "$project_dir/src" \
        -p "$sdk_dir/platforms/android-36/framework.aidl" -o "$build_dir/generated" \
        "$project_dir/src/cn/lin/wificalling/IPrivilegedService.aidl"
fi
classpath="$android_jar"
for library in "${libraries[@]}"; do classpath="$classpath:$library"; done
generated=()
while IFS= read -r -d '' path; do generated+=("$path"); done < <(find "$build_dir/generated" -type f -name '*.java' -print0)
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" --release 8 -encoding UTF-8 -cp "$classpath" \
    -d "$build_dir/classes" "${generated[@]}"
classpath="$classpath:$build_dir/classes"
sources=()
if [[ "$target" == full ]]; then
    while IFS= read -r -d '' path; do sources+=("$path"); done < <(find "$project_dir/src" -type f -name '*.kt' -print0)
else
    sources=("$project_dir/recorder/MainActivity.kt")
    for source in PixelActivity NetworkState Readings CellRadioInfo RadioSpectrum CoverageViews \
        SessionNotice ReportExport WatchArchive WatchChanges WatchExample WatchLog WatchPage WatchService WatchText; do
        sources+=("$project_dir/src/cn/lin/wificalling/$source.kt")
    done
fi
bash "$project_dir/tools/kotlinc.sh" -classpath "$classpath" -d "$build_dir/classes" "${sources[@]}"
