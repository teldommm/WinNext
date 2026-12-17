#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
root=app/kotlin
if grep -rnE '^(import )?(com\.winlite\.(ui\.|contentdialog\.|MainActivity|XServerDisplayActivity|widget\.InputControlsView|core\.DownloadProgressDialog)|androidx\.compose\.|android\.widget\.Toast)' \
    "$root"/{bridge,components,container,graphics,runtime,storage,platform/services} --include='*.kt'; then
    echo "Presentation dependency outside the UI" >&2
    exit 1
fi
if grep -nE 'com\.winlite\.contents\.|D7VKManager' "$root/storage/TarCompressorUtils.kt"; then
    echo "Archive extraction must not choose graphics components" >&2
    exit 1
fi
for symbol in core_DXVKConfig_nativeVkd3dFeatureLevel core_DXVKConfig_nativeAutoLodBias bridge_ProcessIcons_nativeIcons; do
    grep -q "Java_com_winlite_${symbol}(" app/native/jni/*.cpp
done
echo "Dependency boundaries passed"

# Pass an Android API jar and the JVM org.json jar to run the Kotlin regression tests.
if (( $# == 0 )); then exit 0; fi
if (( $# != 2 )); then echo "Usage: $0 [android.jar json.jar]" >&2; exit 2; fi
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
kotlinc -classpath "$2:$1" "$root"/{storage/LimitedRead,storage/network/DriverRepo,ui/FileSize,graphics/GraphicsDriverConfig,runtime/guest/ProcessInfo}.kt \
    tools/tests/DependencyRegression.kt -d "$work"
kotlin -classpath "$work:$2:$1" DependencyRegressionKt
