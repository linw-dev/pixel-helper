# Shared by build.sh and compile.sh. Keep both editions in separate output directories.
sdk_dir="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}"
build_tools_dir="$sdk_dir/build-tools/36.1.0"
android_jar="$sdk_dir/platforms/android-36/android.jar"
manifest="$project_dir/AndroidManifest.xml"
version="$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' "$manifest")"
build_dir="$project_dir/build"
link_options=(--custom-package cn.lin.wificalling)
target="${1:-full}"
case "$target" in
    full)
        libraries=("$project_dir"/libs/*.jar)
        rules="$project_dir/tools/release.pro"
        apk="$build_dir/pixel-helper-$version.apk"
        ;;
    recorder|recorder-unsigned)
        build_dir="$build_dir/$target"
        libraries=("$project_dir"/libs/kotlin-stdlib-2.2.0.jar)
        rules="$project_dir/recorder/recorder.pro"
        apk="$build_dir/pixel-helper-recorder-$version.apk"
        code="$(sed -n 's/.*android:versionCode="\([^"]*\)".*/\1/p' "$manifest")"
        manifest="$project_dir/recorder/AndroidManifest.xml"
        link_options+=(--version-code "$code" --version-name "$version")
        if [[ "$target" == recorder ]]; then
            link_options+=(--rename-manifest-package io.github.linw_dev.pixelhelper.recorder.local)
        fi
        ;;
    *)
        printf 'Usage: %s [full|recorder|recorder-unsigned]\n' "$0" >&2
        exit 1
        ;;
esac
if [[ ! -f "$android_jar" || ! -x "$build_tools_dir/aapt2" ]]; then
    printf 'Install Android SDK Platform 36 and Build Tools 36.1.0 under %s or set ANDROID_SDK_ROOT.\n' "$sdk_dir" >&2
    exit 1
fi
