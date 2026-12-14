#!/usr/bin/env bash
# 获取随桌面客户端分发的 OpenCode sidecar（v1.19.6，MIT）。
# 产物：desktop/composeApp/src/desktopMain/resources/sidecar/opencode
set -euo pipefail

VERSION="${OPENCODE_VERSION:-1.19.6}"
ARCH="${1:-x64}"
DEST_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)/desktop/composeApp/src/desktopMain/resources/sidecar"
BIN_SHA256="aab0a58cd7fc5a1f17495b76c08e79989d331653d8b63156aca2f6e9e36d1173"

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

url="https://github.com/anomalyco/opencode/releases/download/v${VERSION}/opencode-linux-${ARCH}.tar.gz"
echo "下载 $url"
curl -fL --retry 3 -o "$tmp/opencode.tar.gz" "$url"
tar xzf "$tmp/opencode.tar.gz" -C "$tmp"

if ! echo "${BIN_SHA256}  $tmp/opencode" | sha256sum -c - >/dev/null 2>&1; then
  echo "校验失败：二进制 SHA256 与预期不符" >&2
  sha256sum "$tmp/opencode" >&2
  exit 1
fi

mkdir -p "$DEST_DIR"
install -m 0755 "$tmp/opencode" "$DEST_DIR/opencode"
echo "已放置: $DEST_DIR/opencode ($(du -h "$DEST_DIR/opencode" | cut -f1))"
