#!/usr/bin/env node
// 按当前平台/架构选择 OpenCode 运行时并拷贝到 src-tauri/binaries/ 与 ~/.heti/bin/
// 供 Tauri resource 打包与开发运行使用。二进制源位于 client/opencode-runtimes/（Git 管理）。
// 与 stage-sidecar.sh 等价，但跨平台（Windows 无需 WSL/Git Bash）。
import { copyFileSync, chmodSync, existsSync, mkdirSync, statSync } from "node:fs";
import { homedir } from "node:os";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const scriptDir = dirname(fileURLToPath(import.meta.url));
const clientRoot = resolve(scriptDir, "..");
const runtimes = join(clientRoot, "opencode-runtimes");
const outDir = join(clientRoot, "src-tauri", "binaries");

const key = `${process.platform}-${process.arch}`;
const mapping = {
  "darwin-arm64": { dir: "macos-arm64", file: "opencode" },
  "darwin-x64": { dir: "macos-x64", file: "opencode" },
  "linux-arm64": { dir: "linux-arm64", file: "opencode" },
  "linux-x64": { dir: "linux-x64", file: "opencode" },
  "win32-arm64": { dir: "windows-arm64", file: "opencode.exe" },
  "win32-x64": { dir: "windows-x64", file: "opencode.exe" },
};

const entry = mapping[key];
if (!entry) {
  console.log(`[stage-sidecar] 当前平台 ${key} 暂无对应运行时，跳过。`);
  process.exit(0);
}

const src = join(runtimes, entry.dir, entry.file);
if (!existsSync(src)) {
  console.log(`[stage-sidecar] 未找到运行时 ${src}，跳过（客户端将无法启动 sidecar）。`);
  process.exit(0);
}

// 目标文件名：Windows 保留 .exe（Rust 侧 resolve_binary 会同时尝试无扩展名与 .exe）
const outName = process.platform === "win32" ? "opencode.exe" : "opencode";
const targets = [join(outDir, outName), join(homedir(), ".heti", "bin", outName)];

// 源与目标是否已同步：大小一致且目标不比源旧（copyFileSync 后目标 mtime 为拷贝时刻）
function isUpToDate(srcPath, dstPath) {
  try {
    const a = statSync(srcPath);
    const b = statSync(dstPath);
    return a.size === b.size && Math.floor(b.mtimeMs) >= Math.floor(a.mtimeMs);
  } catch {
    return false;
  }
}

for (const target of targets) {
  mkdirSync(dirname(target), { recursive: true });
  if (isUpToDate(src, target)) {
    console.log(`[stage-sidecar] 已是最新，跳过：${target}`);
    continue;
  }
  try {
    copyFileSync(src, target);
  } catch (err) {
    // 目标可能正被运行中的 sidecar 占用（EBUSY/EPERM）。若已存在同样大小的运行时，
    // 说明文件本就在位，不应因拷贝失败中断 tauri dev。
    const busy = err && ["EBUSY", "EPERM", "EACCES"].includes(err.code);
    if (busy) {
      if (existsSync(target) && statSync(target).size === statSync(src).size) {
        console.warn(`[stage-sidecar] 目标正被占用且已是同版本，跳过拷贝：${target}`);
        continue;
      }
      console.error(
        `[stage-sidecar] 目标被占用且与源文件不一致：${target}\n` +
          "[stage-sidecar] 请先退出正在运行的核体客户端（以及残留的 opencode 进程）后重试。",
      );
      process.exit(1);
    }
    throw err;
  }
  if (process.platform !== "win32") {
    chmodSync(target, 0o755);
  }
  console.log(`[stage-sidecar] ${src} -> ${target}`);
}

console.log("[stage-sidecar] 已就绪。");
