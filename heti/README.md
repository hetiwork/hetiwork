# 核体（HeTi）— 企业级智能体工作台

基于 OpenCode（MIT License）构建的智能体桌面与移动产品完整工程，覆盖 **桌面客户端、微信小程序、微信服务号通知、移动网关、运营管理后台、品牌 Logo 与部署文档**。

> 完整需求方案与 Tauri 迁移路线见根目录 `HeTi.md`；验收记录历史见 git（commit 277ac18 及之前的 `docs/ACCEPTANCE.md`）。

## 仓库结构

| 目录 | 内容 | 当前验证状态 |
| --- | --- | --- |
| `backend/` | 运营管理后台 + 移动网关 + 微信消息服务（Ktor，单可执行 JAR，内置前端静态资源） | 构建通过；E2E **108/108** 通过 |
| `admin-ui/` | 管理后台前端（Vue3 + Vite + TypeScript + Pinia + Element Plus + ECharts） | 构建通过；Playwright 验收通过 |
| `client/` | 桌面客户端（Tauri 2 + Vue3 + Vite + Rust，含 `opencode-runtimes/` 六平台 sidecar 二进制） | `vue-tsc` + `vite build` + `cargo build` 全部通过 |
| `miniapp/` | 原生微信小程序（无 TabBar，左上角抽屉导航，操作入口） | 静态校验全部通过 |
| `contracts/` | OpenAPI 契约、PostgreSQL DDL、设计令牌 | 基准文档 |
| `scripts/` | E2E 冒烟测试、浏览器验收、小程序校验、Mock 模型、sidecar 获取脚本 | — |

> 旧 KMP 桌面客户端（`desktop/`）与 `brand/`、`docs/` 已按迁移决策移除，历史在 git（commit 277ac18 及之前）；架构方案见根目录 `HeTi.md`。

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

### 桌面客户端（`client/`）
- **登录与认证**：手机号验证码登录 / 密码登录；支持“忘记密码 / 首次设置密码”（短信验证码重置）；退出登录完整清理会话并停止本地运行时。
- **服务器地址配置**：登录页“配置 → 服务器地址”未登录也可修改；设置页“账户”中登录后同样可配置。
- **数据同步（本地优先 + 服务器回填）**：登录/启动连接时自动同步后台集成配置，并拉取服务器已有任务与历史消息（导入本地会话、合并展示），解决此前“桌面端只推不拉、历史任务/其他设备任务/小程序会话不显示”的问题；任务状态持久化到 `~/.heti/task-status.json`，重启不再全部回到 Pending；上报失败自动重试（最多 5 次）。
- **真实在线状态与前后台同步**：登录后注册智能体客户端并建立出站 WebSocket 长连接（`/ws/device`），心跳 20 秒、断线自动重连；侧栏显示昵称与网关在线状态；桌面端任务、消息、状态与交付物自动同步至运营后台，后台/小程序下发的 `task.create / task.message / task.stop` 指令由本机 OpenCode 真实执行并回传结果。
- **真实智能体运行时**：登录后先把后台模型预设/API Key 写入 OpenCode 配置（独立数据目录、权限 600），再启动内置 OpenCode v1.19.6 sidecar（仅监听 127.0.0.1，随机密码），真实执行模型多轮工具调用与 SSE 流式回复。
- **微信电脑端风格主界面**：左侧任务栏（搜索 + “+” 新建、任务列表、“⋯”菜单、可折叠）、右侧聊天区（双侧头像气泡、Markdown、代码复制、工具折叠卡、流式回复、Enter 发送 / Shift+Enter 换行）、交付物抽屉、权限确认对话框、启动遮罩（失败可重试）。
- **附件**：支持文件选择与直接粘贴图片/文件；待发送区显示图片缩略图或文件卡片（名称/大小/移除），随消息以 OpenCode file part 发送，同时暂存到 `~/.heti/workspace/attachments/{任务}/` 供工具按路径读取；单文件上限 25MB（粘贴）/ 30MB（上传）。
- **循环任务**：新建任务可设置“每天/每周 + 执行时间”（如 `daily@09:00`、`weekly:1,3,5@18:30`）；客户端保持在线时由 30 秒定时器在设定时间点自动执行，执行结果写入原会话而不是新建任务。
- **集成配置只读使用**：后台下发的模型预设、外部 API 连接器、数据库连接自动同步并存入系统安全存储（macOS Keychain / Windows Credential Manager）；客户端不显示、不可修改密钥；支持模型测试/设为默认、API 在线测试、数据库测试连接。
- **本地运行时与能力 MCP**：`client/opencode-runtimes/` 六平台 OpenCode sidecar（仅监听 127.0.0.1，随机密码）；`scripts/stage-sidecar.sh` 按主机架构安装到 `~/.heti/bin/opencode`；本机能力 MCP 服务（仅 127.0.0.1，随机端口 + 令牌）向 OpenCode 注入 10 个工具：数据库连接/结构查看/只读查询/写操作预览确认、外部 API 连接器列表与调用、文档解析、图片 OCR（tesseract `chi_sim+eng`）、Word/Excel 文档生成、PNG 图片生成。

### 微信小程序（`miniapp/`）
- 首页任务列表（按更新时间倒序、客户端筛选、下拉刷新、上拉加载更多）；聊天页（Markdown、交付物卡片、权限确认、快捷指令、重命名、查看交付物）；左上角“...”抽屉导航；登录绑定、设备、通知设置、账户安全、关于。
- **自定义导航栏**：与微信电脑端/服务号视觉统一，左上角导航菜单、居中 Logo +「核体HeTi」标题，适配状态栏高度。
- **微信登录与免登录**：启动时 `wx.login` 静默登录（按小程序 openid / unionid 命中绑定即直接发 token）；服务号模板消息点击进入小程序对应任务时无需再次登录；首次使用引导手机号 + 验证码绑定；主动退出后不再自动静默登录。
- **微信通知绑定状态**：账户页展示“微信通知 已绑定/去绑定”，未绑定时可一键复制服务号绑定链接。
- 与客户端一致的绿色方形 Logo、圆角、分隔线、按压反馈与加载动画。

## 数据与同步模型

桌面客户端是**本地优先**架构：任务与聊天记录实际保存在客户端内置的 OpenCode（`~/.heti/opencode-home`），执行也在本机完成；服务器保存的是客户端上报的快照，供小程序、管理后台和跨设备查看。

- **客户端 → 服务器**：创建任务、发送消息、状态变化、交付物通过 `POST /api/gateway/tasks/sync`、`/tasks/{id}/messages/sync`、`/tasks/{id}/artifacts/upload` 推送；失败自动重试（最多 5 次），避免数据只留在本地。
- **服务器 → 客户端**：登录/启动时 `connect_all` 调用 `GET /api/mobile/tasks` 拉取当前账号下服务器已有任务（最新 30 个未导入任务）及详情消息，创建本地会话并合并历史消息展示；此前版本只推不拉，这是任务列表、聊天记录与服务器不一致的主要原因。
- **模型预设**：以服务器 `model_preset` 为准，每次登录/启动连接时重新下发（仅启用且配置了 API Key 的云端模型，以及本地 Ollama）；客户端连接完成后重新加载设置，无需重启即可看到最新预设。
- **任务状态**：持久化在 `~/.heti/task-status.json`，同步自服务器的任务会保留服务器状态（Completed/Failed 等），不会被重置为 Pending。
- **删除**：本地删除任务时同时尝试删除服务器任务（仅本设备创建的任务有权限），并记录到 `~/.heti/hidden-tasks.json`，避免下次启动被重新拉回；其它设备的历史任务仍可在小程序/后台管理。
- **通知**：设备上报任务完成/失败/待审批时，服务器写入站内通知并触发服务号模板消息（见下节）。

## 微信服务号通知与小程序免登录

### 服务号模板消息
- **触发时机**：任务 `Completed` / `Failed` / `WaitingApproval`（`/api/gateway/tasks/sync` 状态变化或 WebSocket `task.status` 上报），服务器写入站内通知，并按用户通知开关（`taskDone/approval/taskFailed`）推送服务号模板消息。
- **跳转小程序**：模板消息携带 `miniprogram.appid + pagepath`（`pages/chat/chat?id={taskId}`），点击直接打开小程序对应任务页。
- **模板字段**：`thing1` 任务标题、`thing2` 摘要、`time3` 完成时间；模板 ID 在后台配置（`wechat.templateTaskDone` / `wechat.templateApproval` / `wechat.templateFailed`）。
- **服务号绑定（网页授权）**：用户关注服务号后打开 `{gatewayBaseUrl}/wechat/oauth`，经 `snsapi_base` 网页授权获取服务号 openid/unionid；unionid 已存在时直接绑定，否则填写手机号 + 短信验证码完成绑定。绑定关系存入 `wechat_binding`（`mp_openid` + `unionid`），模板消息使用服务号 openid 发送。
- **管理端辅助**：`GET /api/admin/settings/wechat` 返回 `bindUrl`、`mpBoundUsers`（已绑定服务号人数）；`POST /api/admin/settings/wechat/test`（`{phone}` 或 `{userId}`）可发送测试模板消息并返回 `sent/no_mp_openid/no_template/disabled/failed`。
- **服务号事件**：`GET/POST /wechat/mp` 完成微信服务器签名校验与事件接收（菜单跳转在微信后台配置）。

### 小程序微信登录与免登录
- **静默登录**：小程序启动或进入登录页时执行 `wx.login` → `POST /api/mobile/auth/bind-wechat { code }`。服务器先按小程序 openid 查找绑定，再按同一开放平台 unionid 查找；命中后直接签发 token，无需手机号和验证码。
- **服务号 → 小程序**：模板消息点击进入 `pages/chat/chat?id=...`；小程序启动静默登录成功后 `reLaunch` 回入口页并保留参数，实现“从服务号转到小程序不再登录”。
- **首次绑定**：服务器返回 `400 {error: "bind_required"}`，小程序引导手机号 + 短信验证码（`purpose=bind`）完成绑定；同一用户的服务号/小程序绑定复用同一行记录。
- **主动退出**：退出登录会写入本地标记，本次不再自动静默登录，直到手动登录成功；避免“刚退出又被自动登回”。
- **账户页**：展示微信通知绑定状态；未绑定时可复制服务号绑定链接。

### 品牌

- 品牌资产（Canvas 源 + SVG + 全尺寸 PNG/ICO）已随 `brand/` 移除，历史在 git；现存图标源为 `admin-ui/public/logo.svg` 与 `client/src-tauri/icons/`。

## 快速开始

### 环境要求
- JDK 21（Gradle 内置配置指向 `/opt/tools/amazon-corretto-21.0.13.1.2-linux-x64`，可 `JAVA_HOME` 覆盖）
- Node.js 20+
- Rust stable（桌面客户端）
- PostgreSQL 14+（开发与生产统一使用 PostgreSQL，已移除 H2）
- 图片 OCR 需要系统安装 `tesseract` 及简体中文语言包（openEuler/麒麟：`dnf install -y tesseract tesseract-langpack-chi_sim`；Debian/Ubuntu：`apt install -y tesseract-ocr tesseract-ocr-chi-sim`；macOS：`brew install tesseract tesseract-lang`）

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
cd client
npm install
bash scripts/stage-sidecar.sh        # 按主机架构安装 OpenCode sidecar 到 ~/.heti/bin/opencode
npm run dev                          # Vite 前端（开发模式，配合 tauri dev）
npx tauri dev                        # 开发运行（前端 + Rust）
npx tauri build                      # 产出安装包（DMG/MSI/deb/rpm/AppImage）
```

- 多平台 OpenCode 运行时（linux-x64 / linux-arm64 / macos-arm64 / macos-x64 / windows-x64 / windows-arm64）由 `client/opencode-runtimes/` 统一管理（可用 `scripts/fetch-opencode.sh [platform|all]` 重新获取并校验 SHA256）；`client/scripts/stage-sidecar.sh` 按 `rustc -vV` host triple 拷贝并安装到 `~/.heti/bin/opencode`（Windows 为 `opencode.exe`）。
- 默认网关地址 `http://127.0.0.1:8080`（可在登录页“配置 → 服务器地址”或 `设置 → 账户` 中修改）。
- **模型配置（必须）**：后台 `模型配置` 中新增/启用一个模型预设（Base URL、默认模型、API Key；本机 Ollama 可留空 Key）。客户端登录后会同步预设并写入 `~/.heti/opencode-home/opencode-config.json` 作为 OpenCode 默认模型；未配置可用模型时客户端会明确提示启动/使用失败，不会进入演示模式。本地联调可用 `node scripts/mock-llm.mjs 18999`，并在后台新增预设 `Base URL=http://127.0.0.1:18999/v1`、`默认模型=mock-model`、`API Key=sk-local-mock`。

### 3. 微信小程序

使用微信开发者工具导入 `miniapp/`，修改 `miniapp/config.js` 中的 `baseUrl` 为网关地址（真机需 HTTPS 合法域名）。

### 4. 验证命令

```bash
# 后台 E2E（108 项：登录、设备、WS、任务、通知、集成测试、DB 预览、组织树、密钥下发、交付物下载、用户审计、搜索分页、密码登录、Mock 验证码、设备真实数据同步）
# 注意：E2E 依赖演示种子数据（首次启动自动写入），请使用全新数据库运行
BASE=http://127.0.0.1:18080 node scripts/e2e.mjs

# 桌面客户端构建与类型检查
cd client && npx vue-tsc --noEmit && npx vite build && cd src-tauri && cargo build

# 管理后台浏览器验收（Playwright）
SHOTS=docs/screenshots node scripts/admin-ui-e2e.mjs

# 小程序静态校验（37 项）
node scripts/miniapp-check.mjs
```

**最新验证结果（2026-12-17）**：后端 `shadowJar` 构建通过；全新库 E2E **108/108**；微信绑定接口实测（首次 `bind_required` → 手机号绑定 → 同 openid 免手机号登录）；服务号 H5 绑定流程实测（短信、绑定、重复绑定幂等、`mp_openid` 写入、管理端测试返回 `no_template`）；任务完成状态同步实测写入 `task_done` 站内通知；小程序静态校验 **37/37**；`vue-tsc` 零错误；`cargo check` 通过。

## 配置说明

- **系统设置（后台）**：`站点名称` 用于管理后台登录页/侧栏品牌与浏览器标题；`网关地址` 用于智能体客户端注册下发的 WebSocket 地址；`短信通道/阿里云参数`、`微信小程序/服务号参数` 在“通知管理/系统设置”中配置，密钥字段仅显示掩码。
- **微信服务号通知配置**：后台“系统设置 → 微信”填写服务号 `AppID/AppSecret`、任务完成/审批/失败模板 ID、小程序 `AppID/AppSecret`；将 `网关地址` 设为公网可访问的 HTTPS 地址（同时配置到服务号“网页授权域名”和模板消息跳转的小程序页面）；把 `GET /api/admin/settings/wechat` 返回的 `bindUrl` 配置为服务号菜单“绑定账号”链接。未配置服务号时模板消息自动跳过，不影响站内通知。
- **密钥同步**：后台保存的模型 API Key、外部 API 认证配置、数据库密码加密落库，通过 `GET /api/mobile/integrations`（需登录令牌）下发；桌面客户端登录后自动同步到本机安全存储，界面只读。
- **客户端服务器地址**：未登录可通过顶部菜单 `配置 → 服务器地址…` 修改；登录后可在 `设置 → 账户 → 服务器地址` 修改并立即重新同步。

## 已知限制

- Windows MSI / macOS DMG 需在对应系统构建；麒麟 arm64 需在 arm64 主机/QEMU 构建并验证。
- 微信小程序真机编译/微信开发者工具与微信服务号模板消息需真实 AppID/Secret/模板配置；服务号网页授权要求公网 HTTPS 回调域名，本地 `http://127.0.0.1` 仅能验证“未配置”页面与绑定提交逻辑。
- 同一开放平台下的服务号与小程序需绑定到同一微信开放平台账号，unionid 才能用于跨端免登录；未返回 unionid 时仍可通过手机号首次绑定。
- 阿里云短信需配置真实 AccessKey；默认 Mock 模式验证码固定 `123456`。
- 真实大模型对话需在后台配置可用模型 Base URL / API Key（当前后台已配置 DeepSeek Flash 真实 Key，客户端自动选择 `deepseek/deepseek-flash`）；仓库自带 `scripts/mock-llm.mjs` 仅作本地联调 OpenAI 兼容服务。
- 真实 DeepSeek Flash 验证已覆盖：真实对话、外部数据库只读查询、外部 API 调用、上传 Markdown 文档问答、上传图片识别、调用 MCP 生成 Word 交付物并同步后台下载。
- 图片 OCR 依赖本机 `tesseract` 与 `chi_sim` 语言包；未安装时 OCR 工具会返回明确错误，其它能力不受影响。
- 当前管理后台在线预览数据库模板仅支持 PostgreSQL（其它类型请在客户端数据库连接中测试与查询）。
- 桌面端“服务器 → 本地”回填每次最多导入最新 30 个未映射任务；更早的历史任务可在小程序/后台查看，或在清空本地映射后重新导入。

## 文档

- [Tauri 客户端架构方案与路线图](../HeTi.md)
- [接口契约](contracts/openapi.yaml)
- [数据库结构](contracts/schema.sql)
- [设计令牌](contracts/design-tokens.md)
- 架构/部署/验收历史文档已随 `docs/` 移除，历史在 git（commit 277ac18 及之前）

## 许可证

本项目代码以 MIT 发布（见 `LICENSE`）。OpenCode 及其衍生部分遵循其原始 MIT 许可证，详见 `THIRD_PARTY_NOTICES.md`。
