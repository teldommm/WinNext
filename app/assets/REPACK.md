# Updating bundled archives

Run these commands from the WinNext repository root in Bash on Linux or WSL.
Use GNU tar, Zstandard 1.5.x and coreutils. Work on trusted archives in a staging
directory outside app/assets. Keep file names, case, symlinks and executable bits.
Do not place backup files or uncompressed staging folders in app/assets.

## Proton 9 ARM64EC

The wine repository builds the Android runtime with its Build Proton 9.0 arm64ec
workflow. Run the workflow or push to proton-9.0-arm64ec. The packaging step
sorts by file name across architectures and uses Zstd level 22 with a 128 MiB
window. It keeps bin, lib and share at the archive root.

Extract the GitHub Actions artifact and copy only `proton-9.0-arm64ec.tar.zst`
into `app/assets/`. For a local Wine build, run
`bash build-scripts/build-step-arm64ec.sh --package` after installation
and copy the archive from your home directory. Keep both container templates.
The bundled Proton has no prefixPack.txz.

Replace ImageFS directly at `app/assets/imagefs.tar.zst`. Keep both archive
names unchanged. Gradle packages the local files without downloading them.
For a release that must reinstall ImageFS on existing devices, increment
`LATEST_VERSION` in `app/kotlin/components/ImageFsInstaller.kt`.

## Recompress an existing DXVK, FEXCore, Box64 or VKD3D archive

This is an optional manual step. Adjust the input path for one component.
The two SHA-256 values cover the entire raw tar stream, including its links
and metadata. A larger result is discarded. The 8 MiB window limits memory
use when extracting a small component on Android.

```bash
set -euo pipefail
src=app/assets/dxwrapper/dxvk-2.3.1.tzst
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
zstd -dc --long=27 "$src" > "$tmp/component.tar"
tar -tf "$tmp/component.tar" > "$tmp/paths"
head "$tmp/paths"
zstd -19 --zstd=wlog=23 -T4 "$tmp/component.tar" -o "$tmp/new.tzst"
zstd -qt "$tmp/new.tzst"
before=$(sha256sum < "$tmp/component.tar")
after=$(zstd -dc "$tmp/new.tzst" | sha256sum)
test "$before" = "$after"
wc -c "$src" "$tmp/new.tzst"
if (( $(stat -c %s "$tmp/new.tzst") < $(stat -c %s "$src") )); then
    install -m 644 "$tmp/new.tzst" "$src"
fi
```

## Build a new component from a directory

Compare the existing archive layout with `tar -tf` first. For example, DXVK
normally contains system32 and syswow64 directly at the root. Preserve the
layout of the specific FEXCore variant when replacing it. Stage the contents
in a directory called payload. Do not include an extra payload directory.

```bash
set -euo pipefail
tar -C payload --owner=0 --group=0 --numeric-owner --mtime=@0 --sort=name -cf - . |
    zstd -19 --zstd=wlog=23 -T4 -o candidate.tzst
zstd -qt candidate.tzst
tar -tvf candidate.tzst
```

Check the DLL architectures, file modes and links before installing a new build.
When adding a version, update the corresponding entries in app/res/values/arrays.xml
or app/kotlin/platform/DefaultVersion.kt. Test an actual game on the target GPU.
For the common container template keep the Windows Fonts directory empty.
The v23 ImageFS uses Android system fonts. Wine's own bundled fonts remain in Proton.
