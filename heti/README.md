# 核体（HeTi）— 企业级智能体工作台

基于 OpenCode（MIT License）构建的智能体桌面与移动产品完整工程，覆盖 **桌面客户端、微信小程序、微信服务号通知、移动网关、运营管理后台、品牌 Logo 与部署文档**。

> 完整需求方案见 `/home/workspace/HeTi.md`；验收记录见 `docs/ACCEPTANCE.md`。

## 仓库结构

| 目录 | 内容 | 当前验证状态 |
| --- | --- | --- |
| `backend/` | 运营管理后台 + 移动网关 + 微信消息服务（Ktor，单可执行 JAR，内置前端静态资源） | 构建通过；E2E **108/108** 通过 |
| `admin-ui/` | 管理后台前端（Vue3 + Vite + TypeScript + Pinia + Element Plus + ECharts） | 构建通过；Playwright 验收通过 |
| `desktop/` | 桌面客户端（Kotlin 2.2 + Compose Multiplatform 1.7.3，Windows/macOS/麒麟 Linux） | 编译通过；**15/15** 测试通过；deb/rpm/AppImage 已产出 |
| `miniapp/` | 原生微信小程序（无 TabBar，左上角抽屉导航，操作入口） | 静态校验全部通过 |
| `brand/` | 品牌 Logo（Canvas 源 + SVG + 全尺寸 PNG/ICO） | 25 项校验通过 |
| `contracts/` | OpenAPI 契约、PostgreSQL DDL、设计令牌 | 基准文档 |
| `scripts/` | E2E 冒烟测试、浏览器验收、小程序校验、Mock 模型、打包脚本 | — |
| `docs/` | 架构、部署、验收、截图 | — |

## 核心功能

### 运营后台 + 移动网关（`backend/`）
- **用户与组织**：手机号账户管理（姓名/状态/所属组织）、组织树新增/删除/修改、用户归属调整；按手机号发送运营通知。
- **智能体客户端管理**：客户端注册/在线状态/启停/删除；任务列表与详情、停止任务。
- **任务与交付物**：交付物元数据与真实文件存储，后台任务详情支持交付物**下载**；设备可上传真实交付物文件。
- **用户审计**：全链路审计事件（客户端、任务、指令、上传文件、外部 API、数据库与 SQL、交付物生成、查看/下载、大模型调用与 Token），支持时间范围总览、审计明细、按用户统计、单用户按任务详情。
- **模型/API/数据库集成**：模型预设（内置 OpenAI/Anthropic/Google 以及 DeepSeek、通义千问、Kimi、智谱 GLM、百度千帆文心、字节豆包、腾讯混元、讯飞星火、MiniMax、阶跃星辰、百川智能、零一万物、硅基流动、商汤日日新等国内常用厂商与接入地址；新库自动种子、旧库幂等补齐）、外部 API 连接器（支持 none/bearer/apiKey/basic/oauth2 动态认证参数与在线测试）、数据库连接模板（在线预览表列表/只读 SQL）。
- **密钥管理**：模型 API Key、外部 API 认证配置、数据库密码使用 AES-256-GCM 加密落库，管理端只返回掩码；通过登录令牌接口下发给客户端使用。
- **移动网关**：设备 WebSocket 长连接、指令路由、离线队列补发、任务/交付物事件上报、离线缓存、审计上报；设备端真实数据同步接口（任务元数据/消息快照/交付物文件上传/删除），后台设备列表实时反映客户端在线/离线。
- **系统设置**：站点名称（用于登录页/侧栏品牌/页面标题）、网关地址（用于客户端注册 WS 地址）、短信通道（Mock/阿里云）、微信小程序/服务号配置、管理员密码修改。
- **管理后台前端**：Vue3 前端已重新编译并由 `backend` 构建任务同步打包进 `heti-admin.jar`，管理后台登录页/布局页均不再包含“基于 OpenCode（MIT License）构建”字样（仅客户端关于对话框保留 OpenCode 许可声明）。

### 桌面客户端（`desktop/`）
- **登录与认证**：手机号验证码登录 / 密码登录；支持“忘记密码 / 首次设置密码”（短信验证码重置）；退出登录完整清理会话并重启本地运行时。
- **服务器地址配置**：顶部菜单 `配置 → 服务器地址…`，未登录也可修改网关地址；设置页“账户”中登录后同样可配置；其它配置项在登录前不可见。
- **顶部主菜单**：`核体 → 关于核体 / 系统设置 / 退出登录`；`配置 → 服务器地址…`；关于对话框展示 Logo、“核体 HeTi v1.0.0 · 基于 OpenCode（MIT License）构建”等完整信息。
- **真实在线状态与前后台同步**：登录后注册智能体客户端并建立出站 WebSocket 长连接（`/ws/device`），心跳 20 秒、断线自动重连；左上角单行显示“姓名 · 在线/离线”（无演示模式）；桌面端任务、消息、状态与交付物（含真实文件上传）自动同步至运营后台，后台/小程序下发的 `task.create / task.message / task.stop` 指令由本机 OpenCode 真实执行并回传结果。
- **真实智能体运行时**：彻底移除演示模式回退；登录后先把后台模型预设/API Key 写入 OpenCode 配置（独立数据目录、权限 600），再启动内置 OpenCode v1.19.6 sidecar（仅监听 127.0.0.1，随机密码），真实执行模型多轮工具调用与 SSE 流式回复。
- **微信电脑端风格主界面**：左上角顶部单行依次为 Logo、昵称、在线/离线状态、刷新、设置图标、折叠箭头（昵称与在线状态垂直居中；已去掉底部“设置/智能体客户端”入口）；左侧任务列表（搜索 75% + “+”按钮 25%、38×38 正方形状态头像+中文状态名、任务间细分隔线、右上角“⋯”下拉菜单锚定触发按钮、可折叠）、右侧聊天区（双侧头像气泡、Markdown、代码复制、工具折叠卡、流式回复指示；右上角状态/模型/工具开关统一 24dp 高度居中对齐；消息流默认定位最新信息，支持上下滚动查看历史，上滑后显示“↓ 回到底部”）。
- **消息与附件**：Enter 发送 / Shift+Enter 在光标处换行，输入框随多行内容自动增高并最多显示 10 行，超出后出现上下滚动条；真实文件选择器上传图片/Office/文本，图片缩略图展示；sidecar 上传失败时以 data URL 回退。
- **交付物抽屉**：聊天顶部可折叠抽屉，标题区与内容区统一卡片底色，交付物仅展示在抽屉中；卡片点击弹窗在线查看（文本/Office 预览、图片显示）、**下载**、复制路径、打开文件。
- **集成配置只读使用**：后台下发的模型预设、外部 API 连接器、数据库连接自动同步并存入安全存储；客户端不显示、不可修改密钥；支持模型测试/设为默认、API 在线测试/调用、数据库测试连接/只读查询预览/查看表结构。
- **本地运行时与能力 MCP**：随包分发 OpenCode v1.19.6 sidecar（仅监听 127.0.0.1，随机密码，独立数据目录）；本机启动能力 MCP 服务（`heti-capabilities`，仅监听 127.0.0.1）向 OpenCode 注入 10 个工具：数据库连接/结构查看/只读查询/写操作预览确认、外部 API 连接器列表与调用、文档解析（DOCX/XLSX/PPTX/DOC/XLS/PDF/TXT/MD/CSV/JSON）、图片 OCR（tesseract `chi_sim+eng`）、Word/Excel/PPT 文档生成、PNG 图片生成。Apache POI 本地 Office 读写，JDBC 直连外部数据库，SQLDelight/SQLite 本地缓存。
- **统一对话框风格**：新建/重命名/删除/权限确认/关于/服务器配置/交付物预览/设置等均使用一致的卡片圆角（14dp）、配色、字体与按钮样式。

### 微信小程序（`miniapp/`）
- 首页任务列表（按更新时间倒序、客户端筛选、下拉刷新、上拉加载更多）；聊天页（Markdown、交付物卡片、权限确认、快捷指令、重命名、查看交付物）；左上角“...”抽屉导航；登录绑定、设备、通知设置、账户安全、关于。
- 与客户端一致的绿色方形 Logo、圆角、分隔线、按压反馈与加载动画。

### 品牌（`brand/`）
- `brand/logo-canvas.html`、`brand/logo.svg`、`brand/exports/`（1024→32 PNG、favicon.ico、图标/启动图等）、`brand/BRAND.md`。

## 快速开始

### 环境要求
- JDK 21（桌面端 Gradle 内置配置指向 `/opt/tools/amazon-corretto-21.0.13.1.2-linux-x64`）
- Node.js 20+
- PostgreSQL 14+（开发与生产统一使用 PostgreSQL，已移除 H2）
- 图片 OCR 需要系统安装 `tesseract` 及简体中文语言包（openEuler/麒麟：`dnf install -y tesseract tesseract-langpack-chi_sim`；Debian/Ubuntu：`apt install -y tesseract-ocr tesseract-ocr-chi-sim`）

### 1. 启动运营后台

```bash
cd admin-ui && npm install && npm run build
cd ../backend && ./gradlew shadowJar
HETI_PORT=8080 java -jar build/libs/heti-admin.jar
# 打开 http://127.0.0.1:8080/admin/   默认管理员 admin / admin123
```

默认数据库：`jdbc:postgresql://192.168.0.14:5432/Heti-Agent`（`postgres / tockdata888`，库不存在时先 `CREATE DATABASE "Heti-Agent" WITH ENCODING 'UTF8';`）。首次启动自动建表、写入演示数据（用户/组织/客户端/任务/对话/审计事件/交付物文件）。

常用环境变量见 `backend/.env.example`：`HETI_PORT`、`HETI_DB_URL`、`HETI_DB_USER`、`HETI_DB_PASSWORD`、`HETI_JWT_SECRET`、`HETI_SMS_PROVIDER`（mock/aliyun）、`HETI_ALIYUN_SMS_*`、`HETI_WX_*`。

**Mock 验证码说明**：短信通道为 `mock`（默认）时，验证码固定为 **`123456`**，有效期 5 分钟；无需先点击“获取验证码”，直接输入手机号 + `123456` 即可登录/注册；点击“获取验证码”会自动填入并提示。种子用户（如 `13800138000`）初始密码为 `123456`（Playwright/E2E 测试可能将其重置，可在客户端登录页“忘记密码 / 首次设置密码”重新设置）。

### 2. 启动桌面客户端

```bash
cd desktop
./gradlew :composeApp:run                    # 开发运行
./gradlew :composeApp:createDistributable    # 自包含应用镜像
./gradlew :composeApp:packageDeb :composeApp:packageRpm
bash packaging/linux/build-appimage.sh
```

- OpenCode 多平台运行时（linux-x64 / linux-arm64 / macos-arm64 / macos-x64 / windows-x64 / windows-arm64）已随 Git 仓库放入 `desktop/opencode-runtimes/`（可用 `scripts/fetch-opencode.sh [platform|all]` 重新获取并校验 SHA256）；Gradle 按当前构建主机自动选择并打包进可执行文件/JAR，Mac / Windows / Linux 均可直接运行或打包，首次启动释放至 `~/.heti/bin/opencode`（Windows 为 `opencode.exe`）；每次启动前会执行 `--version` 自检，若本机残留文件损坏或不可执行（如 `exit=126`）会自动从安装包重新释放修复。
- 默认网关地址 `http://127.0.0.1:8080`（可用 `HETI_GATEWAY_URL` 覆盖或通过顶部菜单 `配置 → 服务器地址…` 修改）。
- **模型配置（必须）**：后台 `模型配置` 中新增/启用一个模型预设（Base URL、默认模型、API Key；本机 Ollama 可留空 Key）。客户端登录后会同步预设并写入 `~/.heti/opencode-home/opencode-config.json` 作为 OpenCode 默认模型；未配置可用模型时客户端会明确提示启动/使用失败，不会进入演示模式。本地联调可用 `node scripts/mock-llm.mjs 18999`，并在后台新增预设 `Base URL=http://127.0.0.1:18999/v1`、`默认模型=mock-model`、`API Key=sk-local-mock`。
- 安装包产物：`desktop/composeApp/build/compose/binaries/main/{deb,rpm,appimage}/`。
- 多平台 OpenCode 运行时由 `desktop/opencode-runtimes/` 统一管理，Gradle 自动按主机 OS/架构选择（也可 `./gradlew :composeApp:stageSidecarRuntime -Pheti.sidecarPlatform=macos-arm64` 显式指定）；Windows 打包会自动使用 `opencode.exe` 并释放到 `~/.heti/bin/opencode.exe`。

### 3. 微信小程序

使用微信开发者工具导入 `miniapp/`，修改 `miniapp/config.js` 中的 `baseUrl` 为网关地址（真机需 HTTPS 合法域名）。

### 4. 验证命令

```bash
# 后台 E2E（108 项：登录、设备、WS、任务、通知、集成测试、DB 预览、组织树、密钥下发、交付物下载、用户审计、搜索分页、密码登录、Mock 验证码、设备真实数据同步）
BASE=http://127.0.0.1:8080 node scripts/e2e.mjs

# 桌面端编译与测试（15 项：协议、缓存、SQLite、Office、DB 防护、真实 PostgreSQL、真实 OpenCode 会话与多轮流式、OpenCode 配置生成、能力 MCP 工具）
cd desktop && ./gradlew :composeApp:desktopTest

# 管理后台浏览器验收（Playwright）
SHOTS=docs/screenshots node scripts/admin-ui-e2e.mjs

# 小程序静态校验
node scripts/miniapp-check.mjs

# 品牌资源校验
cd brand && node verify.mjs
```

## 配置说明

- **系统设置（后台）**：`站点名称` 用于管理后台登录页/侧栏品牌与浏览器标题；`网关地址` 用于智能体客户端注册下发的 WebSocket 地址；`短信通道/阿里云参数`、`微信小程序/服务号参数` 在“通知管理/系统设置”中配置，密钥字段仅显示掩码。
- **密钥同步**：后台保存的模型 API Key、外部 API 认证配置、数据库密码加密落库，通过 `GET /api/mobile/integrations`（需登录令牌）下发；桌面客户端登录后自动同步到本机安全存储，界面只读。
- **客户端服务器地址**：未登录可通过顶部菜单 `配置 → 服务器地址…` 修改；登录后可在 `设置 → 账户 → 服务器地址` 修改并立即重新同步。

## 已知限制

- Windows MSI / macOS DMG 需在对应系统构建；麒麟 arm64 需在 arm64 主机/QEMU 构建并验证。
- 微信小程序真机编译/微信开发者工具与微信服务号模板消息需真实 AppID/Secret/模板配置。
- 阿里云短信需配置真实 AccessKey；默认 Mock 模式验证码固定 `123456`。
- 真实大模型对话需在后台配置可用模型 Base URL / API Key（当前后台已配置 DeepSeek Flash 真实 Key，客户端自动选择 `deepseek/deepseek-flash`）；仓库自带 `scripts/mock-llm.mjs` 仅作本地联调 OpenAI 兼容服务。
- 真实 DeepSeek Flash 验证已覆盖：真实对话、外部数据库只读查询、外部 API 调用、上传 Markdown 文档问答、上传图片识别、调用 MCP 生成 Word 交付物并同步后台下载。
- 图片 OCR 依赖本机 `tesseract` 与 `chi_sim` 语言包；未安装时 OCR 工具会返回明确错误，其它能力不受影响。
- 当前管理后台在线预览数据库模板仅支持 PostgreSQL（其它类型请在客户端数据库连接中测试与查询）。

## 文档

- [架构说明](docs/ARCHITECTURE.md)
- [安装部署手册](docs/DEPLOYMENT.md)
- [验收记录与已知限制](docs/ACCEPTANCE.md)
- [接口契约](contracts/openapi.yaml)
- [数据库结构](contracts/schema.sql)
- [设计令牌](contracts/design-tokens.md)
- 客户端截图（仅客户端，不含后台截图）：`docs/screenshots/client/`

## 许可证

本项目代码以 MIT 发布（见 `LICENSE`）。OpenCode 及其衍生部分遵循其原始 MIT 许可证，详见 `THIRD_PARTY_NOTICES.md`。
