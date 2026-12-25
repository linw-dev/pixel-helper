#!/bin/bash
set -euo pipefail
project_dir="$(cd "$(dirname "$0")" && pwd)"
source "$project_dir/tools/target.sh"
keystore_path=""
if [[ "$target" == full ]]; then
    keystore_path="${KEYSTORE_PATH:-}"
    if [[ -z "$keystore_path" && -f "$project_dir/.signing/keystore-path" ]]; then
        keystore_path="$(cat "$project_dir/.signing/keystore-path")"
    fi
fi
if [[ -n "$keystore_path" && ! -f "$keystore_path" ]]; then
    printf 'Signing key unavailable. Check KEYSTORE_PATH or .signing/keystore-path.\n' >&2
    exit 1
fi
rm -rf "$build_dir/generated" "$build_dir/classes" "$build_dir/dex" "$build_dir/assets"
bash "$project_dir/compile.sh" "$target"
mkdir -p "$build_dir/dex" "$build_dir/assets/licenses"
cp "$project_dir/LICENSE" "$build_dir/assets/licenses/LICENSE-Pixel-Helper.txt"
cp "$project_dir"/libs/LICENSE-*.txt "$project_dir/libs/THIRD-PARTY-NOTICES.txt" "$build_dir/assets/licenses/"
"${JAVA_HOME:+$JAVA_HOME/bin/}jar" cf "$build_dir/classes.jar" -C "$build_dir/classes" .
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$build_tools_dir/lib/d8.jar" com.android.tools.r8.R8 \
    --release --min-api 33 --lib "$android_jar" --output "$build_dir/dex" \
    --pg-conf "$rules" --no-data-resources \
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
if [[ "$target" == recorder-unsigned ]]; then
    printf 'Unsigned recorder for external signing: %s\n' "$build_dir/aligned.apk"
    exit 0
fi
if [[ "$target" == recorder ]]; then
    keystore_path="$project_dir/.signing/recorder-local.p12"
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
"$build_tools_dir/apksigner" sign --ks "$keystore_path" --ks-key-alias androiddebugkey \
    --ks-pass pass:android --key-pass pass:android --out "$apk" "$build_dir/aligned.apk"
"$build_tools_dir/apksigner" verify "$apk"
printf 'APK ready: %s\n' "$apk"
