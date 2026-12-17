# 核体（HeTi）— Tauri 客户端架构方案与路线图

> 2026-12 更新：桌面客户端技术栈从 KMP + Compose Multiplatform 迁移至
> **Tauri 2 + Vue3 + Vite + Rust**。本文档是新客户端的架构方案、能力封装规范
> 与迁移路线图，同时保留与运营后台/网关/小程序相关的既有约定。
> 旧 KMP 客户端（`heti/desktop/`）已于 T0 验收后删除，`opencode-runtimes/`
> 移至 `heti/client/opencode-runtimes/`；历史版本可从 git（commit 277ac18 及之前）查阅。
> 注：`docs/`（含验收记录与界面截图）与 `brand/` 已按仓库清理决策移除。

---

## 一、迁移决策与理由

| 项 | 旧方案（KMP + CMP） | 新方案（Tauri 2） |
| --- | --- | --- |
| UI | Compose Multiplatform，全原生绘制 | Vue3 + Vite + TypeScript，系统 WebView 渲染 |
| 进程后端 | Kotlin/JVM | Rust（Tauri core） |
| 安装包 | jlink 裁剪 JRE，deb 174MB / 镜像 273MB | 无需 JRE，预期 20~40MB 量级 |
| 打包 | Gradle + 平台打包 | `tauri build` 产出 DMG/MSI/deb/rpm/AppImage |
| 目标平台 | Windows、macOS、麒麟 Linux | **macOS（arm64/x64）、Windows（x64/arm64）、麒麟 V10、Ubuntu、openEuler**（x64/arm64） |
| 内存占用 | JVM 常驻（数百 MB） | WebView 进程模型，显著更低 |

不变的部分：运营后台 + 移动网关（`backend/`）、管理前端（`admin-ui/`）、
微信小程序（`miniapp/`）、OpenCode sidecar 集成方式
（`client/opencode-runtimes/` 六平台二进制继续复用）、全部网关接口契约。

## 二、总体架构

```
┌───────────────────────────────────────────────────────────────┐
│ Tauri 客户端（heti/client/）                                    │
│  ┌────────────────────────┐   ┌────────────────────────────┐  │
│  │ 前端 WebView（Vue3）     │   │ Rust 核心（src-tauri/）      │  │
│  │ 登录/任务列表/聊天/设置    │◄──┤ invoke 命令 + 事件推送        │  │
│  │ 微信电脑端风格 UI         │   │ ├ sidecar 管理（OpenCode）    │  │
│  └────────────────────────┘   │ ├ 网关客户端（HTTP + WS）      │  │
│                               │ ├ 认证与安全存储（keyring）    │  │
│                               │ ├ 本地任务库（SQLite）         │  │
│                               │ └ 能力 MCP 服务（127.0.0.1）   │  │
│                               └────────────────────────────┘  │
└──────────────┬────────────────────────────┬───────────────────┘
               │ 127.0.0.1 HTTP/SSE          │ 出站 WS（心跳 20s）
┌──────────────▼──────────────┐  ┌──────────▼───────────────────┐
│ OpenCode sidecar v1.19.6     │  │ 运营后台 + 移动网关（不变）      │
│ 仅监听回环，Basic Auth 随机密码 │  │ …/ws/device、/api/mobile/*   │
└─────────────────────────────┘  │ /api/gateway/*（任务同步）      │
                                 └──────────────────────────────┘
```

要点：
- 前端**不直接**访问 OpenCode / 网关，一律经 Rust 命令（`#[tauri::command]`）转发，
  便于统一注入 Basic Auth / Bearer token、处理 SSE 聚合与断线重连，且无 CORS 问题。
- sidecar 经 Tauri `shell` 插件 sidecar 机制（或显式 `Command`）拉起，
  启动参数与旧版一致：`serve --hostname 127.0.0.1 --port <随机>` +
  `OPENCODE_SERVER_PASSWORD` 环境变量注入随机 UUID；健康检查走 Basic Auth。
- 多平台 OpenCode 运行时取自 `client/opencode-runtimes/`，构建前由脚本按
  `rustc -vV` 的 host triple 拷贝到 `src-tauri/binaries/opencode` 并同步安装
  `~/.heti/bin/opencode`；损坏自检（`--version`、重释放）沿用旧版。

## 三、目录规划

```
heti/client/
├── package.json / vite.config.ts / tsconfig.json / index.html
├── src/                          # Vue3 前端
│   ├── main.ts / App.vue
│   ├── api/                      # invoke 封装（auth.ts / tasks.ts / chat.ts / settings.ts）
│   ├── stores/                   # Pinia：auth / tasks / chat / settings / theme
│   ├── views/
│   │   ├── LoginView.vue         # 手机号+验证码 / 密码，服务器地址配置
│   │   └── MainView.vue          # 左侧任务列表 + 右侧聊天（微信电脑端布局）
│   └── components/               # TaskSidebar / ChatPanel / MessageBubble /
│   │                             # ArtifactDrawer / ToolCallCard / SettingsDialog /
│   │                             # PermissionDialog / AboutDialog ...
└── src-tauri/
    ├── Cargo.toml / tauri.conf.json / build.rs
    ├── binaries/                 # （构建时生成）opencode-<triple> sidecar
    └── src/
        ├── main.rs / lib.rs      # 命令注册、状态装配
        ├── state.rs              # 全局 AppState（token、sidecar 句柄、任务库）
        ├── gateway/              # auth.rs（登录/刷新）/ http.rs / ws.rs（心跳/重连/指令）
        ├── opencode/             # sidecar.rs / client.rs（SSE、会话、消息、附件）/ config.rs
        ├── sync/                 # 任务/消息/交付物同步上报，集成配置同步
        ├── store/                # keyring 安全存储 + SQLite 任务库
        └── capabilities/         # 能力 MCP 服务（axum，仅 127.0.0.1）
            ├── server.rs         # JSON-RPC over HTTP，X-Heti-Token 鉴权
            ├── docs.rs           # 文档解析/生成（docx/xlsx/pptx/pdf/txt/md/csv/json）
            ├── db.rs             # 外部数据库连接/结构/查询/写预览
            ├── api.rs            # 外部 API 连接器调用
            └── image.rs          # OCR（tesseract）与本地 PNG 生成
```

## 四、UI 规范（历史版本见 git 277ac18）

- **布局**：左侧任务栏（宽 300dp 可折叠：顶部 Logo+昵称+在线状态单行、
  搜索框 75% + “+”按钮 25%、任务列表、右上角“⋯”菜单锚定触发按钮、项间 0.5dp 分隔线）；
  右侧聊天区（顶部任务名+状态徽标+模型下拉+工具开关统一 24dp 高；
  消息流双侧头像气泡，流式回复指示，工具折叠卡，代码块复制，Markdown；
  上滑看历史不再强制回底，右下角“↓ 回到底部”；底部输入区 Enter 发送、
  Shift+Enter 换行、10 行自动增高上限、附件按钮、交付物抽屉）。
- **配色**（与旧版一致）：
  - 浅色：bg `#F5F5F5`、侧栏 `#EDEDED`、卡片 `#FFFFFF`、边框 `#E5E5E5`、
    文字 `#191919` / 次要 `#888888`；
  - 深色：bg `#191919`、侧栏 `#232323`、卡片 `#2A2A2A`、边框 `#3A3A3A`、
    文字 `#E0E0E0` / 次要 `#888888`；
  - 品牌绿 `#07C160`（强调/按钮/在线）、用户气泡 `#95EC69`（深色 `#2E7D4F`）、
    危险 `#FA5151`、警告 `#FF9F0A`、头像蓝 `#5B8FF9`；跟随系统深浅色。
- **对话框**：统一 14dp 圆角卡片风格（新建/重命名/删除/权限确认/关于/设置/交付物预览）。
- **登录页**：仿后台登录风格，验证码/密码双 Tab，“配置 → 服务器地址”未登录可用。

## 五、网关接口契约（不变，从旧客户端移植）

| 能力 | 端点 |
| --- | --- |
| 发验证码 | `POST /api/mobile/auth/sms/send` `{phone, purpose}` → `{sent, devCode, cooldownSeconds, message}` |
| 登录 | `POST /api/mobile/auth/login` `{phone, code?|password?}` → `{token|accessToken, refreshToken, user{id,phone,nickname}}` |
| 刷新 | `POST /api/mobile/auth/refresh` `{refreshToken}` |
| 重置密码 | `POST /api/mobile/auth/password/reset` `{phone, code, newPassword}` |
| 集成配置 | `GET /api/mobile/integrations`（Bearer）→ `{models[{id,provider,name,baseUrl,defaultModel,apiKey}], apiConnectors[{id,name,baseUrl,authType,authConfig,endpoints}], dbTemplates[{id,name,dbType,host,port,databaseName,username,password,readOnly}]}` |
| 设备注册 | `POST /api/gateway/devices/register` → deviceToken |
| 长连接 | `WS /ws/device?deviceId&token`，心跳 20s，指令 `task.create` / `task.message` / `task.stop` |
| 任务同步 | `POST /api/gateway/tasks/sync`、`POST /api/gateway/tasks/{id}/messages/sync`、`POST /api/gateway/tasks/{id}/artifacts/upload`、`DELETE /api/gateway/tasks/{id}` |

OpenCode sidecar API（127.0.0.1，Basic `opencode:<uuid>`）：
`POST /session`（创建）、`GET /session`（列表）、`POST /session/{id}/message`、
`POST /session/{id}/abort`、`POST /session/{id}/attachment`、
`POST /session/permission/{id}/reply`、`GET /event`（SSE 全局事件）。

## 六、能力封装（客户端必须向 OpenCode 提供的 10 个 MCP 工具）

能力 MCP 服务：axum HTTP 服务，仅监听 `127.0.0.1`，随机端口 + `X-Heti-Token` 鉴权，
通过 `~/.heti/opencode-home/opencode-config.json`（权限 600）注入
`mcp.heti-capabilities`。工具名与语义与旧版一致：

1. `heti_db_list_connections` — 列数据库连接（名称/类型/主机/只读），不返回密码。
2. `heti_db_inspect_schema` — 表、列、主键、外键。
3. `heti_db_query` — 只读 SQL（SELECT/EXPLAIN/SHOW/DESCRIBE），JSON 结果集，默认 200 行。
4. `heti_db_execute` — 可写连接写操作：首次返回预览，确认后 `confirm=true` 执行。
5. `heti_api_list` — 列外部 API 连接器与端点。
6. `heti_api_call` — 调用外部业务系统端点。
7. `heti_document_parse` — DOCX/XLSX/PPTX/DOC/XLS/PDF/TXT/MD/CSV/JSON → Markdown，图片自动 OCR。
8. `heti_document_generate` — 生成 Word/Excel/PPT 交付文档（`#` 标题、`-` 列表、`|` 表格行）。
9. `heti_image_ocr` — 图片 OCR（`chi_sim+eng`，系统 tesseract）。
10. `heti_image_generate` — 本地生成品牌卡片风格 PNG。

Rust 实现选型与约束：
- **数据库**：`sqlx`（PostgreSQL/MySQL/SQLite，rustls）+ `tiberius`（SQL Server）。
  **Oracle 明确不支持**（Rust 侧需 Oracle Instant Client，违背自包含原则），
  文档与 UI 中标注；企业需要时列为商业扩展项。
- **文档解析**：docx/pptx = zip + XML（`zip` + `quick-xml`/`roxmltree`）；
  xlsx/xls = `calamine`；pdf = `pdf-extract`；其余纯文本直读。
- **文档生成**：docx = `docx-rs`；xlsx = `rust_xlsxwriter`；
  **pptx 无成熟 crate**，采用"内置模板 pptx + 改写 slide XML"方案（风险项，见第九节）。
- **OCR**：调用系统 `tesseract` CLI（麒麟/openEuler：`dnf install tesseract tesseract-langpack-chi_sim`；
  Ubuntu：`apt install tesseract-ocr tesseract-ocr-chi-sim`；macOS：`brew install tesseract`；
  缺失时该工具返回明确错误并提示安装命令）。
- **图片生成**：`image` + `tiny-skia` 本地绘制品牌卡片。
- 凭据隔离、只读默认、写入预览确认、SQL 单语句/长度/行数/超时限制、审计脱敏
  ——全部沿用旧版安全约束（见第八节）。

## 七、目标平台与打包

| 平台 | 产物 | WebView | 验证要点 |
| --- | --- | --- | --- |
| macOS arm64/x64 | DMG + app bundle | WKWebView（系统） | Gatekeeper、未签名提示、sidecar 释放 |
| Windows x64/arm64 | MSI/NSIS | WebView2（引导安装） | WebView2 bootstrapper、SmartScreen |
| Ubuntu 20.04+/22.04/24.04 | deb + AppImage | webkit2gtk-4.1 | glibc、fcitx5 输入、托盘 |
| 麒麟 V10（x64/arm64） | deb + AppImage（+rpm） | webkit2gtk-4.1 | **关键风险：仓库是否提供 webkit2gtk-4.1（libsoup3），需实测** |
| openEuler | rpm | webkit2gtk-4.1 | 同上 |

Linux 侧统一约束：X11 与 XWayland、fcitx5 中文输入、`.desktop` 与图标、
AppImage 用较老基础镜像保证 glibc 兼容（沿用旧版经验，麒麟 V10 = glibc 2.28）。
自动更新接口预留（`tauri-plugin-updater`），首发可后置。

## 八、安全约束（沿用，全部保留）

1. sidecar 与能力 MCP 只监听 127.0.0.1；密码/令牌随机生成、仅内存传递。
2. accessToken/refreshToken/模型 API Key/数据库密码/外部 API 凭证 →
   `keyring` crate（macOS Keychain / Windows Credential Manager / Linux Secret Service，
   麒麟缺失 libsecret 时降级加密文件并提示）。不入 SQLite、不入日志。
3. 数据库连接默认只读；`db_execute` 需 previewToken 确认；单语句、SQL ≤10000 字符、
   默认 200 行/上限 5000、结果 ≤5MB、查询 30s 超时。
4. 审计：本地记录时间/连接/操作/SQL 摘要（脱敏截断）/耗时/行数，可上报后台。
5. 登录仅手机号（验证码/密码）；小程序约束不变；管理后台单 JAR 约束不变。
6. 保留 OpenCode MIT 声明（关于对话框、`THIRD_PARTY_NOTICES.md`）。

## 九、风险与缓解

| 风险 | 影响 | 缓解 |
| --- | --- | --- |
| 麒麟 V10 / openEuler 缺 webkit2gtk-4.1 | Linux 安装包无法运行 | T3 阶段第一时间在真实系统验证；必要时随包分发 webkit2gtk（AppImage）或与系统源沟通；极端情况麒麟走旧 KMP 包过渡 |
| PPTX 生成无成熟 Rust crate | `heti_document_generate` 的 PPT 分支 | 模板 pptx + zip 改写 slide XML；先支持标题/正文/图片页三版式 |
| Oracle 直连 | 企业场景缺失 | 明确标注不支持；后续以独立网关组件（服务端 JDBC）作为商业扩展 |
| WebView 渲染差异（五平台） | UI 细节不一致 | 统一 WebView 内核检测页 + 截图回归；避免依赖非标准 API |
| tesseract 未安装 | OCR 工具失败 | 工具返回结构化错误 + 安装指引；设置页增加"能力自检" |

## 十、路线图

### T0：骨架与清理（已完成）
- 项目清理已由仓库维护者完成（`brand/`、`docs/` 移除，构建产物清理）。
- `heti/client/` 落成：Tauri 2 + Vue3 + Vite，登录页 + 微信风格主界面
  （任务列表/聊天/交付物抽屉/设置/权限确认/启动遮罩），Rust 侧 sidecar 管理、
  网关认证 + WS 指令、任务/消息同步上报、能力 MCP 服务（10 工具）；
  `vue-tsc` + `vite build` + `cargo build` 全部通过，图标全套生成。
- 旧 KMP 客户端 `heti/desktop/` 已删除；`opencode-runtimes/` 移至
  `client/opencode-runtimes/`（`stage-sidecar.sh` / `fetch-opencode.sh` 已同步更新）。

### T1：核心链路（1~2 周）
- 真实登录（验证码/密码/刷新/退出）、集成配置同步、设备注册 + WS 长连接
  （心跳/重连/指令执行）、OpenCode 会话 CRUD + SSE 流式聊天 + 附件上传、
  任务/消息/交付物上报后台、SQLite 本地持久化、keyring 安全存储。
- 与后台（backend/）、小程序（miniapp/）三方联调：桌面建任务 → 后台入库 →
  小程序可见并可下发指令；小程序下发 → 桌面执行 → 状态回传。
- 验收：对照旧版 14.3 节全链路场景在 Tauri 客户端复现。

### T2：能力服务 10 工具（2~3 周，可与 T1 部分并行）
- db 4 工具（sqlx/tiberius）、api 2 工具、docs 2 工具（含 pptx 模板方案）、
  ocr/图片 2 工具；审计与安全约束全量实现；工具级单测 + 真实 PostgreSQL 用例。

### T3：五平台打包（1~2 周）
- macOS DMG、Windows MSI、Ubuntu deb/AppImage、麒麟 deb/AppImage、openEuler rpm；
  webkit2gtk 可用性实测；fcitx5/托盘/文件选择器验证；安装包体积与启动耗时基线。

### T4：对齐验收与收尾（0.5 周）
- 逐项功能清单验收通过后更新 README/ARCHITECTURE/DEPLOYMENT，打 tag v2.0.0。
- （已完成）删除 `heti/desktop/`，`opencode-runtimes/` 移至 `client/` 管理。

## 十一、回归纪律（不变）

- 后台 `scripts/e2e.mjs`（108 项）不因客户端迁移而改动；
- Tauri 客户端新增自身测试：Rust 单测（`cargo test`）+ 前端 `vue-tsc` 构建；
- 每轮改动后：`npm run build`（vue-tsc 零错误）+ `cargo build`/`cargo test` 通过；
- 实测结果以新的验收记录文档归档（原 `docs/ACCEPTANCE.md` 已随 docs/ 移除，
  历史在 git 277ac18）。

## 十二、项目文件清单（清理后保留）

| 路径 | 状态 |
| --- | --- |
| `heti/client/` | Tauri 客户端（含 `opencode-runtimes/` sidecar 二进制源） |
| `heti/backend/`、`heti/admin-ui/` | 保留不变 |
| `heti/miniapp/` | 保留不变 |
| `heti/contracts/`、`heti/scripts/` | 保留不变 |
| `heti/desktop/` | 已删除（旧 KMP 客户端，历史在 git 277ac18） |
| `heti/brand/`、`heti/docs/` | 已移除（历史在 git；图标资产改用 `admin-ui/public/logo.svg` 等） |
| 构建产物（`*/build/`、`dist/`、`node_modules/`） | 不入 Git，本地可随时重建 |
