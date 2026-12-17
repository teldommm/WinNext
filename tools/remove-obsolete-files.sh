#!/usr/bin/env bash
set -euo pipefail

cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
if [[ ! -f settings.gradle || ! -f gradlew || ! -f app/build.gradle ]]; then
    printf '%s\n' 'Extract the cumulative ZIP into the WinNext repository root first.' >&2
    exit 1
fi

rm -f -- \
    .gitmodules \
    WinLite-3.0-Refactor.md \
    WinNext-DirectXInput-Cpp.patch \
    android_sysvshm/README.md \
    app/gradle.properties \
    app/gradle/wrapper/gradle-wrapper.jar \
    app/gradle/wrapper/gradle-wrapper.properties \
    app/gradlew \
    app/gradlew.bat \
    app/java_file_list.txt \
    app/local.properties \
    logo.png

# Remove obsolete wrapper directories only when they are empty.
rmdir -- app/gradle/wrapper 2>/dev/null || true
rmdir -- app/gradle 2>/dev/null || true
printf '%s\n' 'WinNext repository cleanup complete.'
