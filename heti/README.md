# 核体（HeTi）— 企业级智能体工作台

基于 OpenCode（MIT License）构建的智能体桌面与移动产品完整工程，覆盖 **桌面客户端、微信小程序、微信服务号通知、移动网关、运营管理后台、品牌 Logo 与部署文档**。

> 完整需求方案见 `/home/workspace/HeTi.md`；验收记录见 `docs/ACCEPTANCE.md`。

## 仓库结构

| 目录 | 内容 | 当前验证状态 |
| --- | --- | --- |
| `backend/` | 运营管理后台 + 移动网关 + 微信消息服务（Ktor，单可执行 JAR，内置前端静态资源） | 构建通过；E2E **98/98** 通过 |
| `admin-ui/` | 管理后台前端（Vue3 + Vite + TypeScript + Pinia + Element Plus + ECharts） | 构建通过；Playwright 验收通过 |
| `desktop/` | 桌面客户端（Kotlin 2.2 + Compose Multiplatform 1.7.3，Windows/macOS/麒麟 Linux） | 编译通过；**13/13** 测试通过；deb/rpm/AppImage 已产出 |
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
- **模型/API/数据库集成**：模型预设、外部 API 连接器（支持 none/bearer/apiKey/basic/oauth2 动态认证参数与在线测试）、数据库连接模板（在线预览表列表/只读 SQL）。
- **密钥管理**：模型 API Key、外部 API 认证配置、数据库密码使用 AES-256-GCM 加密落库，管理端只返回掩码；通过登录令牌接口下发给客户端使用。
- **移动网关**：设备 WebSocket 长连接、指令路由、离线队列补发、任务/交付物事件上报、离线缓存、审计上报。
- **系统设置**：站点名称（用于登录页/侧栏品牌/页面标题）、网关地址（用于客户端注册 WS 地址）、短信通道（Mock/阿里云）、微信小程序/服务号配置、管理员密码修改。

### 桌面客户端（`desktop/`）
- **登录与认证**：手机号验证码登录 / 密码登录；支持“忘记密码 / 首次设置密码”（短信验证码重置）；退出登录完整清理会话并重启本地运行时。
- **服务器地址配置**：顶部菜单 `配置 → 服务器地址…`，未登录也可修改网关地址；设置页“账户”中登录后同样可配置；其它配置项在登录前不可见。
- **顶部主菜单**：`核体 → 关于核体 / 系统设置 / 退出登录`；`配置 → 服务器地址…`；关于对话框展示 Logo、“核体 HeTi v1.0.0 · 基于 OpenCode（MIT License）构建”等完整信息。
- **微信电脑端风格主界面**：左侧任务列表（搜索 75% + 新建 25%、状态色块+中文状态名、右键/“⋯”菜单、可折叠）、右侧聊天区（双侧头像气泡、Markdown、代码复制、工具折叠卡、流式回复指示）。
- **消息与附件**：Enter 发送 / Shift+Enter 换行，多行自适应；真实文件选择器上传图片/Office/文本，图片缩略图展示；sidecar 上传失败时以 data URL 回退。
- **交付物抽屉**：聊天顶部可折叠抽屉，有交付物默认展开；卡片点击弹窗在线查看（文本/Office 预览、图片显示）、**下载**、复制路径、打开文件。
- **集成配置只读使用**：后台下发的模型预设、外部 API 连接器、数据库连接自动同步并存入安全存储；客户端不显示、不可修改密钥；支持模型测试/设为默认、API 在线测试/调用、数据库测试连接/只读查询预览/查看表结构。
- **本地运行时**：随包分发 OpenCode v1.19.6 sidecar（仅监听 127.0.0.1，随机密码，独立数据目录），Apache POI 本地 Office 读写，JDBC 直连外部数据库，SQLDelight/SQLite 本地缓存。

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

- OpenCode sidecar 二进制已随仓库放入 `desktop/composeApp/src/desktopMain/resources/sidecar/opencode`（可用 `scripts/fetch-opencode.sh` 重新获取），首次启动释放至 `~/.heti/bin/opencode`。
- 默认网关地址 `http://127.0.0.1:8080`（可用 `HETI_GATEWAY_URL` 覆盖或通过顶部菜单 `配置 → 服务器地址…` 修改）。
- 安装包产物：`desktop/composeApp/build/compose/binaries/main/{deb,rpm,appimage}/`。

### 3. 微信小程序

使用微信开发者工具导入 `miniapp/`，修改 `miniapp/config.js` 中的 `baseUrl` 为网关地址（真机需 HTTPS 合法域名）。

### 4. 验证命令

```bash
# 后台 E2E（98 项：登录、设备、WS、任务、通知、集成测试、DB 预览、组织树、密钥下发、交付物下载、用户审计、搜索分页、密码登录、Mock 验证码）
BASE=http://127.0.0.1:8080 node scripts/e2e.mjs

# 桌面端编译与测试（13 项：协议、缓存、SQLite、Office、DB 防护、真实 PostgreSQL、真实 OpenCode 会话与多轮流式）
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
- 真实大模型对话需在后台配置可用模型 API Key；仓库自带 `scripts/mock-llm.mjs` 可用于验证 OpenCode 多轮工具调用与流式回传。
- 当前管理后台在线预览数据库模板仅支持 PostgreSQL（其它类型请在客户端数据库连接中测试与查询）。

## 文档

- [架构说明](docs/ARCHITECTURE.md)
- [安装部署手册](docs/DEPLOYMENT.md)
- [验收记录与已知限制](docs/ACCEPTANCE.md)
- [接口契约](contracts/openapi.yaml)
- [数据库结构](contracts/schema.sql)
- [设计令牌](contracts/design-tokens.md)
- 客户端截图：`docs/screenshots/client/`

## 许可证

本项目代码以 MIT 发布（见 `LICENSE`）。OpenCode 及其衍生部分遵循其原始 MIT 许可证，详见 `THIRD_PARTY_NOTICES.md`。
