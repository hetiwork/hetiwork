#!/usr/bin/env bash
# 获取多平台 OpenCode sidecar（v1.19.6，MIT）到 desktop/opencode-runtimes/
# 用法：scripts/fetch-opencode.sh [linux-x64|linux-arm64|macos-arm64|macos-x64|windows-x64|windows-arm64|all]
set -euo pipefail
VERSION="${OPENCODE_VERSION:-1.19.6}"
TARGET="${1:-all}"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DEST="$ROOT/desktop/opencode-runtimes"
mkdir -p "$DEST"

asset_for() {
  case "$1" in
    linux-x64) echo "opencode-linux-x64.tar.gz" ;;
    linux-arm64) echo "opencode-linux-arm64.tar.gz" ;;
    macos-arm64) echo "opencode-darwin-arm64.zip" ;;
    macos-x64) echo "opencode-darwin-x64.zip" ;;
    windows-x64) echo "opencode-windows-x64.zip" ;;
    windows-arm64) echo "opencode-windows-arm64.zip" ;;
    *) echo "不支持的平台: $1" >&2; exit 1 ;;
  esac
}
bin_for() { case "$1" in windows-*) echo "opencode.exe" ;; *) echo "opencode" ;; esac; }

fetch_one() {
  local platform="$1" asset archive tmp dir file expected actual
  asset="$(asset_for "$platform")"
  file="$(bin_for "$platform")"
  expected="$(awk -v p="$platform/$file" '$2==p {print $1}' "$DEST/SHA256SUMS")"
  tmp="$(mktemp -d)"
  archive="$tmp/$asset"
  echo "下载 [$platform] https://github.com/anomalyco/opencode/releases/download/v${VERSION}/${asset}"
  curl -fL --retry 3 -o "$archive" "https://github.com/anomalyco/opencode/releases/download/v${VERSION}/${asset}"
  case "$asset" in
    *.zip) unzip -qo "$archive" -d "$tmp" ;;
    *.tar.gz) tar xzf "$archive" -C "$tmp" ;;
  esac
  mkdir -p "$DEST/$platform"
  if [[ "$file" == "opencode.exe" ]]; then
    install -m 0644 "$tmp/$file" "$DEST/$platform/$file"
  else
    install -m 0755 "$tmp/$file" "$DEST/$platform/$file"
  fi
  actual="$(sha256sum "$DEST/$platform/$file" | awk '{print $1}')"
  if [[ -n "$expected" && "$actual" != "$expected" ]]; then
    echo "校验失败 [$platform] 期望 $expected 实际 $actual" >&2; rm -rf "$tmp"; exit 1
  fi
  rm -rf "$tmp"
  echo "完成 [$platform] $DEST/$platform/$file ($(du -h "$DEST/$platform/$file" | cut -f1))"
}

if [[ "$TARGET" == "all" ]]; then
  for p in linux-x64 linux-arm64 macos-arm64 macos-x64 windows-x64 windows-arm64; do fetch_one "$p"; done
else
  fetch_one "$TARGET"
fi
