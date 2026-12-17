# shellcheck shell=bash
# Pinned llvm-mingw setup for building the Windows Direct XInput DLLs.

LLVM_MINGW_VER=20250920
case "$(uname -m)" in
  aarch64|arm64)
    LLVM_MINGW_HOST=aarch64; HOST_SUFFIX=-aarch64
    LLVM_MINGW_SHA256=bce5cc755c613515fd44e1ee9523123d854103abae147571adb645450036274d ;;
  *)
    LLVM_MINGW_HOST=x86_64; HOST_SUFFIX=
    LLVM_MINGW_SHA256=8dd8c34fc051a50c2fae86015f35057f8aae93fe1e19b34537ef1269a8b4c772 ;;
esac
LLVM_MINGW_TAR="llvm-mingw-${LLVM_MINGW_VER}-ucrt-ubuntu-22.04-${LLVM_MINGW_HOST}.tar.xz"
LLVM_MINGW_URL="https://github.com/bylaws/llvm-mingw/releases/download/${LLVM_MINGW_VER}/${LLVM_MINGW_TAR}"
LLVM_MINGW="${LLVM_MINGW:-$HOME/.cache/llvm-mingw-bylaws-${LLVM_MINGW_VER}${HOST_SUFFIX}}"

toolchain() {
  if [ ! -x "$LLVM_MINGW/bin/x86_64-w64-mingw32-clang" ]; then
    say "fetching $LLVM_MINGW_TAR"
    local tmp; tmp="$(mktemp -d)"
    curl -fsSL --retry 5 --retry-delay 5 -o "$tmp/t.tar.xz" "$LLVM_MINGW_URL"
    echo "$LLVM_MINGW_SHA256  $tmp/t.tar.xz" | sha256sum -c -
    mkdir -p "$LLVM_MINGW"
    tar -xJf "$tmp/t.tar.xz" -C "$LLVM_MINGW" --strip-components=1
    rm -rf "$tmp"
  fi
  export PATH="$LLVM_MINGW/bin:$PATH"
  local t driver
  for t in x86_64 i686 arm64ec aarch64; do
    for driver in clang clang++; do
      command -v "$t-w64-mingw32-$driver" >/dev/null || die "llvm-mingw has no $t-w64-mingw32-$driver"
    done
  done
  for t in x86_64 i686 aarch64; do
    command -v "$t-w64-mingw32-windres" >/dev/null || die "llvm-mingw has no $t-w64-mingw32-windres"
  done
  say "llvm-mingw $LLVM_MINGW_VER: $(x86_64-w64-mingw32-clang --version | head -1)"
}
