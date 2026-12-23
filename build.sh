#!/bin/bash
set -euo pipefail
project_dir="$(cd "$(dirname "$0")" && pwd)"
sdk_dir="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}"
build_tools_dir="$sdk_dir/build-tools/36.1.0"
android_jar="$sdk_dir/platforms/android-36/android.jar"
build_dir="$project_dir/build"
version="$(rg -o --replace '$1' 'android:versionName="([^"]+)"' "$project_dir/AndroidManifest.xml")"
apk="$build_dir/pixel-helper-$version.apk"
keystore_path="${KEYSTORE_PATH:-}"
if [[ -z "$keystore_path" && -f "$project_dir/.signing/keystore-path" ]]; then
    keystore_path="$(cat "$project_dir/.signing/keystore-path")"
fi
if [[ -n "$keystore_path" && ! -f "$keystore_path" ]]; then
    printf 'Signing key unavailable. Check KEYSTORE_PATH or .signing/keystore-path.\n' >&2
    exit 1
fi
keystore_path="${keystore_path:-$project_dir/.signing/local-debug.p12}"
if [[ ! -f "$keystore_path" ]]; then
    mkdir -p "$(dirname "$keystore_path")"
    "${JAVA_HOME:+$JAVA_HOME/bin/}keytool" -genkeypair -noprompt -storetype PKCS12 \
        -keystore "$keystore_path" -storepass android -keypass android \
        -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 3650 \
        -dname "CN=Pixel Helper Kotlin Local Debug, O=Local"
    chmod 600 "$keystore_path"
fi
rm -rf "$build_dir/generated" "$build_dir/classes" "$build_dir/dex" "$build_dir/assets"
bash "$project_dir/compile.sh"
mkdir -p "$build_dir/dex" "$build_dir/assets/licenses"
cp "$project_dir/LICENSE" "$build_dir/assets/licenses/LICENSE-Pixel-Helper.txt"
cp "$project_dir"/libs/LICENSE-*.txt "$project_dir/libs/THIRD-PARTY-NOTICES.txt" "$build_dir/assets/licenses/"
"${JAVA_HOME:+$JAVA_HOME/bin/}jar" cf "$build_dir/classes.jar" -C "$build_dir/classes" .
libraries=("$project_dir"/libs/*.jar)
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$build_tools_dir/lib/d8.jar" com.android.tools.r8.R8 \
    --release --min-api 33 --lib "$android_jar" --output "$build_dir/dex" \
    --pg-conf "$project_dir/tools/release.pro" --no-data-resources \
    "$build_dir/classes.jar" "${libraries[@]}"
cp "$build_dir/base.apk" "$build_dir/unsigned.apk"
(
    cd "$build_dir/dex"
    zip -0q "$build_dir/unsigned.apk" ./*.dex
)
(
    cd "$build_dir"
    zip -qr "$build_dir/unsigned.apk" assets
)
"$build_tools_dir/zipalign" -f -p 4 "$build_dir/unsigned.apk" "$build_dir/aligned.apk"
"$build_tools_dir/apksigner" sign --ks "$keystore_path" --ks-key-alias androiddebugkey \
    --ks-pass pass:android --key-pass pass:android --out "$apk" "$build_dir/aligned.apk"
"$build_tools_dir/apksigner" verify "$apk"
printf 'APK ready: %s\n' "$apk"
