#!/usr/bin/env node
// 按当前平台/架构选择 OpenCode 运行时并拷贝到 src-tauri/binaries/ 与 ~/.heti/bin/
// 供 Tauri resource 打包与开发运行使用。二进制源位于 client/opencode-runtimes/（Git 管理）。
// 与 stage-sidecar.sh 等价，但跨平台（Windows 无需 WSL/Git Bash）。
import { copyFileSync, chmodSync, existsSync, mkdirSync, readFileSync, statSync } from "node:fs";
import { execFileSync } from "node:child_process";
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

// Git LFS 仓库在未执行 smudge / git lfs pull 时，工作区里是 134 字节的指针文本。
// 直接拷贝指针会导致 sidecar 启动后立即退出，这里改为解析并取本地 LFS 对象。
function resolveLfsObject(pointerPath) {
  let text = "";
  try {
    const stat = statSync(pointerPath);
    if (stat.size > 4096) return null;
    text = readFileSync(pointerPath, "utf8");
  } catch {
    return null;
  }
  if (!text.startsWith("version https://git-lfs.github.com/spec/v1")) return null;
  const oid = /^oid sha256:([a-f0-9]{64})$/m.exec(text)?.[1];
  const size = Number(/^size (\d+)$/m.exec(text)?.[1] || 0);
  if (!oid || !size) return null;

  let repoRoot = resolve(clientRoot, "..", "..");
  let gitDir = join(repoRoot, ".git");
  try {
    const raw = execFileSync("git", ["rev-parse", "--git-dir"], { cwd: clientRoot, encoding: "utf8" }).trim();
    gitDir = resolve(clientRoot, raw);
  } catch {
    // 非 git 环境按默认仓库结构查找
  }
  const objectPath = join(gitDir, "lfs", "objects", oid.slice(0, 2), oid.slice(2, 4), oid);
  if (existsSync(objectPath) && statSync(objectPath).size === size) {
    return objectPath;
  }
  // 本地对象缺失时尝试按当前平台拉取 LFS 对象
  try {
    const rel = resolve(pointerPath).slice(repoRoot.length + 1);
    execFileSync("git", ["lfs", "pull", "--include", rel], { cwd: repoRoot, stdio: "ignore" });
  } catch {
    // 交由下方统一报错
  }
  if (existsSync(objectPath) && statSync(objectPath).size === size) {
    return objectPath;
  }
  return null;
}

const lfsObject = resolveLfsObject(src);
const binarySrc = lfsObject || src;
if (lfsObject) {
  console.log(`[stage-sidecar] 检测到 Git LFS 指针，改用本地 LFS 对象：${lfsObject}`);
} else {
  try {
    if (
      statSync(binarySrc).size <= 4096 &&
      readFileSync(binarySrc, "utf8").startsWith("version https://git-lfs.github.com/spec/v1")
    ) {
      console.error(
        `[stage-sidecar] 运行时 ${src} 仍是 Git LFS 指针文件，未找到对应本地 LFS 对象。\n` +
          "[stage-sidecar] 请先执行 git lfs pull 拉取运行时二进制后重试。",
      );
      process.exit(1);
    }
  } catch {
    // 非文本文件，按普通二进制继续
  }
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
  if (isUpToDate(binarySrc, target)) {
    console.log(`[stage-sidecar] 已是最新，跳过：${target}`);
    continue;
  }
  try {
    copyFileSync(binarySrc, target);
  } catch (err) {
    // 目标可能正被运行中的 sidecar 占用（EBUSY/EPERM）。若已存在同样大小的运行时，
    // 说明文件本就在位，不应因拷贝失败中断 tauri dev。
    const busy = err && ["EBUSY", "EPERM", "EACCES"].includes(err.code);
    if (busy) {
      if (existsSync(target) && statSync(target).size === statSync(binarySrc).size) {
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
  console.log(`[stage-sidecar] ${binarySrc} -> ${target}`);
}

console.log("[stage-sidecar] 已就绪。");
