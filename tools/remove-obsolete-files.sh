#!/usr/bin/env bash
set -euo pipefail

cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
manifest=tools/obsolete-files.tsv
if [[ ! -f settings.gradle || ! -f app/native/CMakeLists.txt || ! -f "$manifest" ]]; then
    printf '%s\n' 'Extract the cumulative ZIP into the WinNext repository root first.' >&2
    exit 1
fi

kept=0
while IFS=$'\t' read -r original replacement hashes; do
    [[ -e "$original" || -L "$original" ]] || continue

    path=$original
    while [[ "$path" != . && ! -L "$path" ]]; do
        path=$(dirname -- "$path")
    done
    if [[ "$path" != . || ! -f "$original" ]]; then
        printf 'Kept non-regular path %s\n' "$original" >&2
        kept=1
        continue
    fi
    if [[ "$replacement" != - && ! -f "$replacement" ]]; then
        printf 'Kept %s because %s is missing\n' "$original" "$replacement" >&2
        kept=1
        continue
    fi

    actual=$(sha256sum < "$original")
    actual=${actual%% *}
    if [[ ",$hashes," != *",$actual,"* ]]; then
        printf 'Kept locally changed file %s\n' "$original" >&2
        kept=1
        continue
    fi

    rm -- "$original"
    directory=$(dirname -- "$original")
    while [[ "$directory" != . ]] && rmdir -- "$directory" 2>/dev/null; do
        directory=$(dirname -- "$directory")
    done
done < "$manifest"

if (( kept )); then
    printf '%s\n' 'Review the retained files before building.' >&2
    exit 1
fi
printf '%s\n' 'WinNext repository cleanup complete.'
