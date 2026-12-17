#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
root=$PWD
classes="$root/app/build/tmp/kotlin-classes/${1:-debug}"
test -r "$classes/com/winlite/core/NativeArchive.class" || { echo "Compile the Android variant first"; exit 2; }
jdk=${JAVA_HOME:-$(dirname "$(dirname "$(realpath "$(command -v javac)")")")}
jni=${JNI_INCLUDE:-$jdk/include}
ct="$root/app/native"
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT

tar -xf "$ct/third_party/archive/libarchive.tar.gz" --strip-components=2 -C "$work" libarchive-3.8.5/libarchive/{archive,archive_entry}.h
inc=(-I"$work" -std=c++20 -O1 -shared -fPIC -Wl,-z,defs -Iapp/native/core -I"$ct" -I"$ct/files" -I"$jni" -I"$jni/linux")
link=("$ct/platform/owned_descriptor.cpp" -l:libarchive.so.13 -lz -pthread -ldl)
c++ "${inc[@]}" "$ct/files/"{tar,shortcut,index}.cpp "${link[@]}" -o "$work/libwinlite_files.so"
c++ "${inc[@]}" app/native/core/save/*.cpp app/native/jni/save*cpp "$ct/files/zip.cpp" \
    app/native/jni/game_session_jni.cpp app/native/core/session/game_session.cpp app/native/core/process/process_runtime.cpp \
    "${link[@]}" -o "$work/libwinlite_core.so"

# Reuse the compiler already resolved by the Android build. No additional Gradle module.
cache="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1"
version=$(python3 - <<'PYTHON'
import tomllib
with open('gradle/libs.versions.toml', 'rb') as catalog:
    print(tomllib.load(catalog)['versions']['kotlin'])
PYTHON
)
jar() {
    local found
    found=$(find "$cache/$1/$2/$3" -name "$2-$3.jar" -print -quit)
    test -n "$found" || { echo "Missing $2 $3" >&2; exit 2; }
    echo "$found"
}
stdlib=$(jar org.jetbrains.kotlin kotlin-stdlib "$version")
compiler=$stdlib
for module in kotlin-compiler-embeddable kotlin-script-runtime; do
    compiler+=:$(jar org.jetbrains.kotlin "$module" "$version")
done
compiler+=:$(find "$cache/org.jetbrains.kotlin/kotlin-reflect" -name '*.jar' -print -quit)
compiler+=:$(find "$cache/org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm" -name '*.jar' -print -quit)
compiler+=:$(find "$cache/org.jetbrains.intellij.deps/trove4j" -name '*.jar' -print -quit)
compiler+=:$(find "$cache/org.jetbrains/annotations" -name '*.jar' -print -quit)
"$jdk/bin/java" -cp "$compiler" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect \
    -classpath "$classes:$stdlib" -Xfriend-paths="$classes" tools/tests/HostRegression.kt -d "$work"
cd "$work"
"$jdk/bin/java" -Djava.library.path=. -cp ".:$classes:$stdlib" HostRegressionKt "$root"/app/assets/fexcore/*.tzst
