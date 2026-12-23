#!/bin/bash
set -euo pipefail
compiler_lib="${KOTLIN_COMPILER_LIB:-}"
if [[ -z "$compiler_lib" ]]; then
    for candidate in "$HOME"/.gradle/wrapper/dists/gradle-9.0.0-bin/*/gradle-9.0.0/lib; do
        if [[ -f "$candidate/kotlin-compiler-embeddable-2.2.0.jar" ]]; then compiler_lib="$candidate"; break; fi
    done
fi
if [[ ! -f "$compiler_lib/kotlin-compiler-embeddable-2.2.0.jar" ]]; then
    printf 'Kotlin 2.2.0 compiler not found. Set KOTLIN_COMPILER_LIB to the extracted gradle-9.0.0/lib directory.\n' >&2
    exit 1
fi
exec "${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$compiler_lib/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
    -no-stdlib -no-reflect -jvm-target 1.8 "$@"
