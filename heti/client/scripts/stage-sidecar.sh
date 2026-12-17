#!/usr/bin/env bash
# 按当前 rustc host triple 选择 OpenCode 运行时并拷贝到 src-tauri/binaries/opencode
# 供 Tauri resource 打包与开发运行使用。二进制源位于 client/opencode-runtimes/（Git 管理）。
set -euo pipefail

HOST=$(rustc -vV | grep '^host:' | awk '{print $2}')
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
RUNTIMES="$ROOT/client/opencode-runtimes"
OUT="$SCRIPT_DIR/../src-tauri/binaries"
mkdir -p "$OUT"

pick() {
  case "$HOST" in
    aarch64-apple-darwin)        echo "$RUNTIMES/macos-arm64/opencode" ;;
    x86_64-apple-darwin)         echo "$RUNTIMES/macos-x64/opencode" ;;
    aarch64-unknown-linux-gnu)   echo "$RUNTIMES/linux-arm64/opencode" ;;
    x86_64-unknown-linux-gnu)    echo "$RUNTIMES/linux-x64/opencode" ;;
    *)                           echo "" ;;
  esac
}

SRC=$(pick)
if [ -z "$SRC" ]; then
  echo "[stage-sidecar] 当前平台 $HOST 暂无对应运行时（Windows 由 CI/T3 处理），跳过。"
  exit 0
fi
if [ ! -f "$SRC" ]; then
  echo "[stage-sidecar] 未找到运行时 $SRC，跳过（客户端将无法启动 sidecar）。"
  exit 0
fi
cp -f "$SRC" "$OUT/opencode"
chmod +x "$OUT/opencode"
# 同时安装到 ~/.heti/bin/opencode（Rust 侧 resolve_binary 的默认查找路径）
HETI_BIN="$HOME/.heti/bin"
mkdir -p "$HETI_BIN"
cp -f "$SRC" "$HETI_BIN/opencode"
chmod +x "$HETI_BIN/opencode"
echo "[stage-sidecar] 已就绪：$SRC -> src-tauri/binaries/opencode + $HETI_BIN/opencode"
