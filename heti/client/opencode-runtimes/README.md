# OpenCode sidecar 多平台运行时（v1.19.6，MIT License）

本目录随 Git 仓库提交，保证其他电脑 `git clone` 后可直接运行/打包对应平台的桌面客户端，无需再手工下载或预置 `~/.heti/bin/opencode`。

| 平台键 | 目录文件 | 架构 | 目标系统 |
| --- | --- | --- | --- |
| `linux-x64` | `linux-x64/opencode` | ELF x86-64 | 麒麟/openEuler/Ubuntu x86_64 |
| `linux-arm64` | `linux-arm64/opencode` | ELF aarch64 | 麒麟 Linux arm64 |
| `macos-arm64` | `macos-arm64/opencode` | Mach-O arm64 | Apple Silicon Mac |
| `macos-x64` | `macos-x64/opencode` | Mach-O x86_64 | Intel Mac |
| `windows-x64` | `windows-x64/opencode.exe` | PE x86-64 | Windows x64 |
| `windows-arm64` | `windows-arm64/opencode.exe` | PE ARM64 | Windows ARM64 |

## 构建时如何选择

`desktop/composeApp/build.gradle.kts` 会根据当前构建主机的 `os.name/os.arch` 自动选择对应平台运行时，并复制为 jar 内资源 `/sidecar/opencode`。因此：

- 在 Mac（Intel/Apple Silicon）执行 `./gradlew :composeApp:run` / `packageDmg` / `createDistributable` 会自动打包 Mach-O 版本；
- 在 Windows 执行 `./gradlew :composeApp:packageMsi` / `createDistributable` 会自动打包 PE 版本（运行后释放为 `~/.heti/bin/opencode.exe`）；
- 在 Linux 执行对应打包命令会自动打包 ELF 版本；
- 也可显式覆盖：`./gradlew :composeApp:stageSidecarRuntime -Pheti.sidecarPlatform=macos-arm64`。

## 校验

各平台二进制 SHA256 见同目录 `SHA256SUMS`；可通过 `scripts/fetch-opencode.sh [platform|all]` 重新下载并校验。
