#!/bin/bash
set -euo pipefail
repo="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf -- "$tmp"' EXIT
source_dir="$tmp/source with spaces"
caller="$tmp/caller with spaces"
mkdir -p "$source_dir" "$caller/build" "$caller/build64" "$tmp/bin"
cp "$repo/app/native/ipc/sysvshm/build.sh" "$source_dir/"
printf 'do not touch\n' > "$caller/build/keep"
cp "$caller/build/keep" "$caller/build64/keep"
export SOURCE="$source_dir" LOG="$tmp/calls"
cat > "$tmp/bin/cmake" <<'MOCK'
#!/bin/bash
set -eu
printf '%s\n' "$*" >> "$LOG"
if [[ "$1" == "-S" ]]; then
    [[ "$2" == "$SOURCE" && "$3" == "-B" ]]
    [[ "$4" == "$SOURCE/build" || "$4" == "$SOURCE/build64" ]]
    [[ "$5" == "-DCMAKE_TOOLCHAIN_FILE=$SOURCE/cross-arm64.cmake" ||
       "$5" == "-DCMAKE_TOOLCHAIN_FILE=$SOURCE/cross-armhf.cmake" ]]
else
    [[ "$1" == "--build" && ( "$2" == "$SOURCE/build" || "$2" == "$SOURCE/build64" ) ]]
fi
if [[ "${FAIL_CALL:-0}" == "$(wc -l < "$LOG")" ]]; then exit 19; fi
MOCK
chmod +x "$tmp/bin/cmake"
export PATH="$tmp/bin:$PATH"
for cwd in "$repo" "$source_dir" "$caller"; do
    : > "$LOG"
    (cd "$cwd" && bash "$source_dir/build.sh")
    [[ $(wc -l < "$LOG") == 4 ]]
done
for fail in 1 2 3 4; do
    : > "$LOG"
    result=0
    (cd "$caller" && FAIL_CALL="$fail" bash "$source_dir/build.sh") || result=$?
    [[ "$result" == 19 && $(wc -l < "$LOG") == "$fail" ]]
done
cmp "$caller/build/keep" "$caller/build64/keep"
[[ "$(cat "$caller/build/keep")" == "do not touch" ]]
echo "SysVSHM: isolated paths, both ABIs and all four failure points passed"
