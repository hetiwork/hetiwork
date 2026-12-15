# 核体 HeTi 验收记录

环境：Linux x86_64（CentOS 8，glibc 2.28）/ JDK 21 / Node 24。
所有结果均为本仓库内实际执行的输出；截图见 `docs/screenshots/`。

## 1. 运营后台 + 移动网关

```bash
cd admin-ui && npm run build          # vue-tsc + vite build 成功
cd backend && ./gradlew shadowJar     # 成功，build/libs/heti-admin.jar
HETI_PORT=18080 java -jar build/libs/heti-admin.jar
BASE=http://127.0.0.1:18080 node scripts/e2e.mjs
```

数据库：PostgreSQL 16.4（`192.168.0.14:5432/Heti-Agent`，开发/生产统一，已移除 H2 驱动与配置）。
首次启动自动建表（21 条 DDL）并写入演示数据；E2E 后库内确认数据落表。

结果：**98/98 通过**：管理员登录/鉴权、仪表盘统计、用户/智能体客户端/任务分页与详情、
模型预设、数据库模板、系统设置、手机验证码登录、客户端注册、WebSocket 握手、
任务下发、客户端消息/交付物上报、交付物标签、完成通知、离线指令排队、
外部 API 在线测试（成功/失败可感知）、数据库模板推送与通知生成。

### 浏览器端验收（Playwright + Chromium）

```bash
SHOTS=docs/screenshots node scripts/admin-ui-e2e.mjs
```

结果：**13 项全部通过**，无浏览器控制台错误：

- 登录页加载 → 管理员登录 → 进入仪表盘
- 仪表盘指标卡与三类图表渲染
- 用户管理、智能体客户端、任务管理、通知管理、模型预设、API 集成、
  数据库集成、系统设置 8 个页面全部真实渲染
- 任务详情抽屉正常打开
- 截图归档：`docs/screenshots/admin-*.png`、`task-detail.png` 等 11 张

验收过程中发现并修复：仪表盘“近 7 日任务趋势”因日期键不一致恒为 0，
修复后重新构建 JAR 并复验通过（见 `docs/screenshots/admin-dashboard.png`）。

## 2. 桌面客户端

```bash
cd desktop
./gradlew :composeApp:compileKotlinDesktop
HETI_OPENCODE_BIN=/opt/tools/opencode-v1/opencode ./gradlew :composeApp:desktopTest
./gradlew :composeApp:createDistributable
./gradlew :composeApp:packageDeb :composeApp:packageRpm
bash packaging/linux/build-appimage.sh
```

单元/集成测试：**13 项通过、0 失败、0 跳过**：

| 测试类 | 数量 | 覆盖 |
| --- | ---: | --- |
| ProtocolTest | 2 | SSE 事件多态反序列化、未知事件降级 |
| TaskRepositoryTest | 2 | 远端合并保留置顶/未读/交付物、状态流转 |
| SqlitePersistenceTest | 1 | SQLDelight/SQLite 跨重启持久化、状态更新、删除 |
| OfficeRoundTripTest | 2 | POI 生成并重新解析 DOCX / XLSX / PPTX |
| DatabaseGuardTest | 3 | 只读连接拒绝写入、多语句 SQL 拒绝、4 个 Agent 工具定义 |
| RealSidecarIntegrationTest | 1 | **真实 OpenCode v1.19.6**：启动、健康检查、会话创建/列表/重命名/删除、/event SSE |
| PostgresServiceIntegrationTest | 1 | 数据库面板链路：真实 PostgreSQL 16.4 连接测试、只读查询、表结构读取、只读写入拦截、审计 |
| RealSidecarMultiRoundTest | 1 | **真实 OpenCode v1.19.6 多轮闭环**：用户消息 → Mock 模型第 1 轮返回工具调用 → bash 执行 → 第 2 轮模型 → SSE `message.part.delta` 流式回复 → `session.status=idle` |

真实 sidecar 接入：

- 已下载 OpenCode v1.19.6（MIT）多平台运行时并随 Git 仓库保存于 `desktop/opencode-runtimes/`，Gradle 按构建主机自动打包进安装包（详见第 18 节）
- 首次启动自动释放到 `~/.heti/bin/opencode`，独立数据目录 `~/.heti/opencode-home`（避免与用户其他版本数据库冲突）
- 启动参数 `serve --hostname 127.0.0.1 --port <随机>`，密码经 `OPENCODE_SERVER_PASSWORD` 注入，`/global/health` Basic Auth 探活

GUI 实际运行（Xvfb 无头 X + 软件 Skia 渲染）：

- 应用镜像启动成功，自动拉起 sidecar（日志：`OpenCode sidecar 已就绪: 127.0.0.1:<port>`）
- 界面显示“在线 · 本地 sidecar”，任务列表、空态、侧栏、主题正常渲染
- 截图：`docs/screenshots/desktop-home.png`

兼容性修复：Compose 1.9 的 Skiko 原生库要求 glibc ≥ 2.29，在 glibc 2.28 主机上
无法加载；已降级为 Compose Multiplatform 1.7.3（Skiko 仅要求 glibc ≥ 2.17），
重新编译、打包并在 Xvfb 下验证通过，适配麒麟 V10（glibc 2.28）。

Linux 安装包产物（x86_64，均自包含裁剪 JRE + sidecar + JDBC 驱动 + POI）：

| 产物 | 大小 |
| --- | ---: |
| `desktop/composeApp/build/compose/binaries/main/app/HeTi`（应用镜像） | 约 273MB |
| `.../deb/heti_1.0.0_amd64.deb` | 174MB |
| `.../rpm/heti-1.0.0-1.x86_64.rpm` | 178MB |
| `.../appimage/HeTi-1.0.0-x86_64.AppImage` | 185MB |

## 3. 微信小程序

- 16 个 JS 文件 `node --check` 全部通过
- `app.json` 8 个页面四件套齐全，无 tabBar
- WXML 绑定方法与 Page 定义一致（脚本抽查 11 个文件）
- 页面：登录/绑定、任务列表首页、聊天、新建任务、智能体客户端、通知设置、账户、关于
- 抽屉导航、任务列表倒序、下拉刷新/上拉加载、交付物卡片、权限确认卡片齐全

## 4. 品牌 Logo

`node brand/verify.mjs`：**25 项全部通过**（浅/深两版 1024→32 PNG、favicon.ico、
图标/启动图、SVG、Canvas 源、中文真实渲染、品牌色像素校验）。

## 5. 仍依赖外部环境/凭证的验证项（非代码缺失）

| 项 | 状态 | 说明 |
| --- | --- | --- |
| 麒麟 arm64 真机 | 未验证 | 需飞腾/鲲鹏或 QEMU；Linux x86_64 安装包已产出并运行 |
| Windows MSI / macOS DMG | 未构建 | 需在对应系统执行 `packageMsi` / `packageDmg` |
| 麒麟真机桌面（UKUI/托盘/输入法/文件选择器） | 未验证 | 无真实桌面会话，仅 Xvfb 启动验证 |
| 真实大模型对话（发送消息→流式回复） | 未验证 | 需用户提供任一模型 API Key；sidecar 会话与 SSE 已实测 |
| 阿里云短信真实发送 | 开发模式 | 未配置真实 AccessKey；短信签名逻辑已实现 |
| 微信小程序真机 / 服务号模板消息 | 开发模式 | 需真实 AppID/Secret/模板 ID；`code2session` 未配置时 mock |
| 小程序微信开发者工具编译 | 未执行 | 环境无该工具；已完成语法/结构/绑定静态校验 |
| arm64 JDBC 驱动（Oracle/SQL Server） | 未验证 | PostgreSQL/MySQL/SQLite 为纯 Java |

## 6. 结论

在本环境可验证的范围内，各子系统均已开发完成并通过验证：
运营后台与网关 27 项 E2E + 13 项浏览器验收通过；桌面端 11 项测试（含真实 sidecar 与 SQLite 持久化）
通过并成功产出 deb/rpm/AppImage 三种自包含安装包；小程序、品牌资源校验通过。
剩余项均为需要特定操作系统主机、真实硬件或第三方凭证才能执行的现场验证，已在部署手册中给出步骤。


## 7. 第二轮 UI 细化与功能验收（本轮）

- 管理后台 Playwright 验收（`scripts/admin-ui-e2e.mjs`）：全部通过，新增覆盖
  “API 在线测试返回成功”“数据库模板推送到用户”、紧凑布局与卡片化、无“设备”旧术语、
  登录页无演示账号、品牌为“智能体运营管理后台”；无控制台错误。
- 桌面端 Xvfb + Openbox 实际交互验收：
  - Enter 发送消息并收到流式回复（`docs/screenshots/desktop-chat.png`）
  - 点击“＋”打开真实文件选择器，选择 PNG 图片附件并发送，气泡内显示图片缩略图（`desktop-image-attachment.png`）
  - 设置 → 数据库连接：新建 PostgreSQL 连接（192.168.0.14/Heti-Agent）→ 测试连接成功
    （PostgreSQL 16.4 · 878ms）→ SQL 在线预览执行 `select count(*) as tasks from task`
    返回 1 行（`desktop-database-preview.png`）
  - 设置 → 模型配置 / 外部 API：新增预设、测试连接、在线测试、调用等按钮接入真实服务
- 桌面端构建：12 项测试通过（含真实 PG 集成），deb/rpm/AppImage 已用最新代码重新产出。


## 8. 第三轮反馈逐项验证（本轮）

| # | 反馈项 | 处理与验证 |
| --- | --- | --- |
| 1 | 侧栏 Logo/名称居中与顶部间距 | 侧栏品牌区居中并增加顶部留白，名称不换行；截图 `users.png` |
| 2 | 页头过高 | 全局页头/标题/描述高度压缩 |
| 3 | 卡片间距与内容稀疏 | 卡片 padding/gap/字号压缩，4 列卡片布局；截图 `users.png`、`devices.png` |
| 4 | 标题不能分行 | 对话框/抽屉/卡片/表单标签 `white-space: nowrap` |
| 5 | 任务停止按钮 | 状态规范化；已完成无停止按钮，可停止任务点击停止实测成功（Playwright） |
| 6 | 客户端 Logo 与配色一致 | 使用后台同款绿色方形 Logo 与品牌绿配色；截图 `desktop-login.png`、`desktop-real-opencode.png` |
| 7 | 窗体左上 Logo | AWT `window.iconImage` 使用同款 Logo，侧栏顶部同步 |
| 8 | 客户端登录界面 | 仿后台登录风格，验证码/密码登录，对接真实网关；实测手机号+开发模式验证码登录成功 |
| 9 | 顶部主菜单 | 顶部菜单“核体 → 关于核体 / 系统设置 / 退出登录”，实测打开设置、退出返回登录页；截图 `desktop-menu.png` |
| 10 | API 认证参数随类型变化 | 管理后台表单与在线测试动态字段；Playwright 验证 API Key 显示 Header/Key；后端支持 apiKey header、basic 用户名密码、bearer/oauth2 |
| 11 | 数据库模板在线预览 | 管理后台新增“在线预览”（表列表/只读查询/表格展示/写操作拒绝）；Playwright 与 E2E 验证通过；截图 `db-online-preview.png` |
| 12 | 头像文字居中 | 头像文本居中布局并收紧行高 |
| 13 | 去掉输入框下方提示、统一高度 | 已移除提示行，`+`/输入框/发送按钮统一 34dp |
| 14 | 站点名称/网关地址使用、去掉关于卡片 | `/api/public/config` 供后台品牌与标题使用；网关地址用于下发 WS 地址；设置页“关于”卡片已删除 |
| 15 | 客户端更紧凑、任务名前状态图标 | 侧栏 256dp、紧凑气泡/输入区；任务名前显示 ●/◐/✓/✕/⊘/○ 状态图标 |
| 16 | 搜索 75% + 新建 25% 同行 | 已实现，见 `desktop-home-real.png` |
| 17 | 各区域间加淡分隔线 | 侧栏各区、任务行、交付物区、输入区均加 0.5dp 淡分隔线 |
| 18/19 | 更多任务与聊天/模型数据 | 后台追加 24 条任务并补齐多轮消息（共 50+ 条任务）；演示模式 17 个任务与多轮历史 |
| 20 | 用户输入真正经 OpenCode 多轮处理并流式回传 | 真实 OpenCode v1.19.6 + `scripts/mock-llm.mjs` 实测两轮模型调用、工具执行、流式 delta 回复；自动化测试 `RealSidecarMultiRoundTest` 通过；界面截图 `desktop-real-opencode.png` |


## 9. 第四轮需求细化验证

| 需求 | 验证结果 |
| --- | --- |
| 运营通知指定用户改为手机号 | E2E：按手机号发送成功、通知记录关联该手机号、无匹配手机号返回 400；Playwright：通知弹窗显示“用户手机号”并发送成功 |
| 模型/API/数据库密钥保存并下发客户端 | E2E：创建带密钥的模型预设/API 连接器/数据库模板后，管理端只返回掩码；`GET /api/mobile/integrations` 返回解密后的 API Key、认证配置、数据库密码；未登录返回 401；数据库在线预览可直接使用已保存密码；桌面客户端登录日志：`已同步后台集成配置：模型 10 个，API 连接器 6 个，数据库模板 4 个` |
| 用户昵称改为姓名 | 管理后台用户卡片/编辑弹窗/搜索框显示“姓名”；E2E：修改姓名后详情返回新姓名 |
| 组织树增删改与用户归属 | E2E：组织树读取、新增、修改、删除、用户归属调整与删除组织后归属清空全部通过；Playwright：组织架构页面渲染、成员卡片可直接切换所属组织 |
| 客户端任务栏状态块 | 截图 `docs/screenshots/desktop-home-real.png`：状态色块 + 中文状态名 |
| 客户端按钮文字居中 | 统一 `CenteredLabel`，按钮文字上下左右居中 |


## 10. 第六轮需求验证

- 后台 E2E：67/67 通过，新增校验：交付物文件下载（HTTP 200、attachment、内容非空）、小程序任务重命名生效。
- 管理后台 Playwright：全部通过，新增校验“后台任务交付物可下载 e2e-report.docx”。
- 客户端 Xvfb 实测：交付物抽屉默认展开（2 个交付物）→ 点击图标收起/展开 → 点击卡片打开在线查看/下载弹窗；设置-数据库连接为只读模式（无新增/编辑/删除、无密码输入，测试与查询可用）。
- 桌面端测试 13/13 通过；deb/rpm/AppImage 已用最新代码重新产出。


## 11. 第七轮需求验证（用户审计 + 搜索与分页校验）

- 审计数据：启动时写入 549 条演示审计事件（72 个任务、23+ 活跃用户、72 次大模型调用、234K+ Token、48 次外部 API、48 次数据库查询、56 个交付物、28 次查看、20 次下载）。
- 后台 E2E：90/90 通过，新增 23 项审计与搜索分页校验（审计总览/筛选项/类别过滤/关键词过滤/明细分页/用户统计分页与关键词/单用户详情/客户端上报鉴权与检索/设备状态筛选分页/任务关键词与分页/用户筛选/小程序分页与过滤）。
- 管理后台 Playwright：全部通过，新增审计页面（总览、类别筛选、SQL 关键词、明细分页、用户统计、手机号搜索、审计详情抽屉）、用户/客户端/任务/模型/API 搜索与翻页校验。
- 小程序静态校验 `scripts/miniapp-check.mjs`：全部通过（Logo/样式/加载动画/按压反馈/PRD 功能/API 与事件绑定/无 TabBar）。
- 客户端搜索实测：侧栏关键词过滤任务（如“华东区”仅保留匹配任务），列表上下滚动正常。
- 后台截图：`docs/screenshots/audit.png`、`audit-user-detail.png`。


## 12. 第八轮需求验证

- 后台 E2E：95/95 通过，新增“客户端密码登录”5 项校验：发送重置验证码、设置新密码、密码登录成功、错误密码 401、错误验证码重置 400。
- 客户端 Xvfb 实测：
  - 通过菜单“核体 → 关于核体”打开关于对话框，内容包含“核体 HeTi v1.0.0 · 基于 OpenCode（MIT License）构建”等；
  - 退出登录后回到精简登录页（无服务器修改入口、无 OpenCode 页脚，副标题“企业级智能体工作台”）；
  - 切换“密码登录”，使用手机号 13800138000 + 重置后的密码登录成功，日志显示 sidecar 重新启动并重新同步后台配置；
  - 设置 → 账户显示“服务器地址”配置项与保存按钮、同步摘要。
- 管理后台源码检查：无“基于 OpenCode（MIT License）构建”页脚文案。
- 截图：`docs/screenshots/client/login-verification.png`、`login-password.png`、`about-dialog.png`、`settings-server.png`。


## 13. 第九轮需求验证

- 关于对话框：调整为客户区统一左对齐（标题、产品信息、许可文本同一左边线），未登录/已登录均可从“核体 → 关于核体”打开；截图 `docs/screenshots/client/about-dialog.png`。
- 未登录服务器配置：顶部新增“配置”菜单（服务器地址…），未登录状态可打开仅含服务器地址的配置对话框并持久化；其它配置项在未登录时不可见（系统设置/退出登录菜单禁用）；截图 `server-config-dialog.png`。
- Mock 验证码：默认 Mock 模式验证码固定 **123456**，即使不先点击“获取验证码”也可直接登录/重置密码；发送验证码接口返回 `devCode=123456` 与 `cooldownSeconds=60`。
- E2E：98/98 通过（新增 Mock 通用验证码直接登录、错误验证码拒绝、返回 devCode/cooldown 校验）。
- README.md 已重写并与当前实现保持一致；已清理项目内临时文件、构建中间目录与开发日志。


## 14. 第十轮需求验证（真实任务流程、OpenCode 能力、前后台同步与 UI 细节）

### 14.1 真实 OpenCode 运行时（移除演示模式）
- 删除 `DemoOpenCodeApi` 与所有“演示模式”回退；sidecar 启动失败时显示明确错误页与“重试启动/退出登录”，不再用本地假数据充当对话。
- 登录后启动顺序：同步后台模型/API/数据库配置 → 启动本地能力 MCP → 生成 `~/.heti/opencode-home/opencode-config.json`（模型 provider + `heti-capabilities` MCP，文件权限 600）→ 启动随包分发 OpenCode v1.19.6 sidecar（`HETI_OPENCODE_BIN` 未设置时使用 `~/.heti/bin/opencode`，SHA256 与安装包内置资源一致）→ 建立网关同步。
- 实测：删除 `HETI_OPENCODE_BIN` 环境变量后仍以随包 sidecar 启动成功；使用后台配置的本地 OpenAI 兼容模型完成两轮工具调用与流式回复（`scripts/mock-llm.mjs` 日志显示 round=1、round=2，界面显示工具卡与流式答复）。

### 14.2 左上角在线状态与真实长连接
- 客户端登录后调用 `/api/gateway/devices/register` 并连接 `/ws/device`，每 20 秒心跳、断线自动重连；左上角单行显示“张三 · 在线/离线”，不再显示演示模式或 sidecar 标签。
- 实测：登录后后台 `/healthz` 的 `onlineDevices` 由 0 变 1，设备列表显示 online；重启后台后客户端日志出现“网关连接重试 → 已连接运营网关”，重新注册上线，界面保持“在线”，`onlineDevices=1`；退出登录后 `onlineDevices=0`（WS 关闭自动置离线）。

### 14.3 前后台真实数据同步
- 新增设备端同步接口：`POST /api/gateway/tasks/sync`（任务元数据/状态/交付物 JSON，按设备令牌鉴权，任务 ID 扩展至 VARCHAR(64)）、`POST /api/gateway/tasks/{id}/messages/sync`（消息快照）、既有 `POST /api/gateway/tasks/{id}/artifacts/upload`、`DELETE /api/gateway/tasks/{id}`。
- 客户端同步服务（`GatewaySyncService`）监听 OpenCode 全局事件：任务创建/更新/删除、消息更新、工具完成、会话 busy/idle 状态；以独立状态跟踪器记录完成态，最终写入后台 `Completed`，不会因后续部件事件覆盖回 `Running`。
- 双向实测：
  1. 桌面端新建任务“请生成文档并总结结果” → OpenCode 调用能力 MCP `heti_document_generate` → 生成 `核体MCP能力测试.docx` → 客户端抽屉展示交付物 → 后台任务详情状态 `Completed`、消息 3 条、交付物 1 个，后台下载返回真实 DOCX（`Microsoft OOXML`，2.5KB）。
  2. 桌面端“请生成图片并说明” → `heti_image_generate` → 客户端抽屉展示 `heti-capability-test.png`（摘要“图片已生成”）→ 后台交付物类型“1 个图片”，文件可下载。
  3. 小程序接口创建任务（设备在线）→ 后台 WS 下发 `task.create` → 客户端自动创建 OpenCode 会话、映射任务 ID 并执行 → 后台任务状态 `Completed`、消息 3 条、交付物 `核体MCP能力测试.docx` 完整回传。
  4. 退出登录后再次使用密码登录：sidecar 与 MCP 重新启动、重新注册上线、后台配置重新同步成功。

### 14.4 OpenCode 本地能力支撑（MCP）
- 本地能力服务 `CapabilityServer` 仅监听 127.0.0.1，通过 OpenCode 配置 `mcp.heti-capabilities`（remote + X-Heti-Token）注入 10 个工具：
  - 数据库：`heti_db_list_connections`、`heti_db_inspect_schema`、`heti_db_query`（只读）、`heti_db_execute`（可写连接 + 预览确认）；
  - 外部 API：`heti_api_list`、`heti_api_call`；
  - 文档：`heti_document_parse`（DOCX/XLSX/PPTX/DOC/XLS/PDF/TXT/MD/CSV/JSON，图片自动 OCR）、`heti_document_generate`（Word/Excel/PPT）；
  - OCR 与图片：`heti_image_ocr`（tesseract `chi_sim+eng`）、`heti_image_generate`（本地 PNG 生成）。
- 实测：OpenCode 向模型上报的工具列表包含全部 `heti-capabilities_*` 10 个工具；直接 MCP 调用验证：数据库表结构读取与 `SELECT COUNT(*) FROM task` 查询返回（PostgreSQL，20ms）、外部 API 调用 `/healthz` 返回 200、DOCX 生成/解析往返、简单 PDF 文本解析、PNG 生成、OCR 识别出“核体 HeTi 能力测试图片”等中文文本。
- 桌面端测试新增 `OpenCodeConfigWriterTest` 与 `CapabilityServerTest`，测试总数 **15/15 通过**（另含真实 PostgreSQL 与真实 OpenCode 多轮测试）。

### 14.5 客户端 UI 细节（逐项）
| # | 需求 | 实现与验证 |
| --- | --- | --- |
| 2 | 左上角姓名+在线/离线单行、无演示模式、真实对话流 | 顶部单行“张三 · 在线/离线”；无演示模式；真实 OpenCode SSE 流式对话与工具卡实测；截图 `login-verification.png`、`main-conversation.png` |
| 3 | 任务状态头像占两行高度且文字对齐 | 状态头像固定 22×38dp，右侧标题行 + 状态/标签/时间行左对齐；截图 `main-conversation.png`（并见放大核对） |
| 4 | 任务右上角“…”菜单位置 | 菜单锚定到“⋯”触发按钮本身并左移对齐侧栏右边界，实测展开在触发按钮正下方；截图 `main-conversation.png` |
| 5 | 交付物抽屉底色一致、交付物在抽屉内 | 抽屉标题行与内容区统一使用 `palette.card`，交付物卡片仅位于抽屉；截图 `main-conversation.png` |
| 6 | 任务列表项之间细分隔线 | `LazyColumn` 项间增加 0.5dp 分隔线（浅色 `#DADADA` / 深色 `#3A3A3A`），横向留白 12dp |
| 7 | “+ 新建”改为“+” | 侧栏按钮仅显示“+”，折叠栏同步“+”，保留 Tooltip“新建任务” |
| 8 | Shift+Enter 换行并增加输入框高度 | `TextFieldValue` 光标处插入换行；输入框 `heightIn(34dp..140dp)` 随多行内容自动增高；实测打印两行 `line1`/`line2` 且输入区增高，截图 `multiline-input.png` |
| 9 | 客户端在线状态同步后台 | WebSocket `/ws/device` + 心跳 + 断线重连（修复旧连接回调覆盖新连接状态问题）；后台设备列表 online/offline 与 `/healthz` 一致 |
| 10 | 前后台真实数据同步 | 见 14.3；E2E 新增 10 项设备真实同步校验，后台任务详情/消息/交付物/下载/删除全部一致 |
| 11 | 底端 OpenCode 支持数据库/API/文档解析/OCR/文档生成/图片生成 | 见 14.4；能力 MCP 10 工具实测可用 |
| 12 | 新建/重命名等弹窗风格一致 | 统一 `HetiDialog`（14dp 圆角、`palette.card` 底色、15sp 半粗标题、统一分隔线与 `MiniButton` 底部按钮），替换新建/重命名/删除/权限确认；关于/服务器配置/交付物预览/设置弹窗同步 14dp 圆角与统一字体配色 |

### 14.6 验证命令与结果
- 后台 E2E：**108/108 通过**（新增第 [14] 组 10 项设备真实数据同步：鉴权、任务同步、消息快照、交付物上传、完成状态、后台详情、后台下载、删除同步）。
- 桌面端测试：**15/15 通过**（含真实 OpenCode sidecar 多轮流式与真实 PostgreSQL 集成、新增配置生成与能力 MCP 测试）。
- 小程序静态校验：全部通过。
- deb / rpm / AppImage 已用最新代码重新产出；客户端截图已更新至 `docs/screenshots/client/`（仅客户端截图，不含后台截图）。


## 15. 第十一轮需求验证（UI 微调、后台前端重打包、输入框滚动条、DeepSeek Flash 真实业务验证）

### 15.1 客户端 UI 调整
- 任务状态头像改为 **38×38dp 正方形**（仍占两行高度，圆角 8dp，居中显示状态首字），任务标题/状态文字保持左对齐。
- 左上角顶部单行依次为：**Logo / 昵称 / 在线状态 / 刷新图标 / 设置图标 / 折叠箭头**；设置图标打开设置弹窗；移除侧栏底部“设置 / 智能体客户端 / 浅色”整行以及折叠栏底部入口。
- 输入框多行上限 **10 行**（行高 18dp × 10），超出后内部滚动并显示右侧滚动条（轨道 + 滑块），输入时自动滚动到底部；实测粘贴 16 行仅显示最后 10 行，输入框高度固定为 10 行并出现滚动条；截图 `multiline-input.png`。

### 15.2 后台前端重新编译并打包进 JAR
- 执行 `admin-ui npm run build` 生成最新 dist；`backend` 的 `syncAdminUi` 任务清理旧资源后拷贝最新 dist，并执行 `./gradlew clean shadowJar` 重新打包。
- 解压 `heti-admin.jar` 检查全部 19 个 JS 资源：未匹配到“基于 OpenCode（MIT License）构建”或“MIT License）构建”字样；管理后台登录页与布局页已不再展示该固定页脚文案（仅客户端“关于核体”保留 OpenCode MIT 许可声明）。
- 已重启后台服务运行最新 JAR（`http://127.0.0.1:18080`）。

### 15.3 真实 DeepSeek Flash 业务场景实测
- 已清理客户端联调用的本地 Mock 模型预设与 E2E 测试预设/连接器，保留后台配置的 DeepSeek Flash（真实 APIKey，`model=deepseek-flash`）；客户端同步配置后 `~/.heti/opencode-home/opencode-config.json` 默认模型为 `deepseek/deepseek-flash`，Provider 仅写入 DeepSeek 真实配置与 `heti-capabilities` MCP。
- **真实对话与后台同步**：客户端新建任务发送中文提问，DeepSeek 流式回复“我的模型名称是 deepseek-flash”；后台任务详情状态 `Completed`、`model=deepseek-flash`、消息同步包含 user/assistant，设备在线状态 `onlineDevices=1`；截图 `deepseek-chat.png`。
- **外部数据库**：DeepSeek 调用 `heti-capabilities_heti_db_list_connections` 与 `heti_db_query`，对“运营管理库（只读）”执行 `SELECT COUNT(*) AS task_count FROM task`，返回 `task_count = 112`，客户端/后台消息完整包含工具步骤与最终答案；MCP 日志显示 SQL 耗时 256ms。
- **外部 API**：DeepSeek 调用 `heti_api_list` 与 `heti_api_call`，调用“运营网关健康检查 API”的“健康检查”`GET /healthz`，返回 HTTP 200、`service=heti-admin`、在线设备数 1；工具步骤与结果同步后台。
- **上传文档**：通过客户端附件选择器上传 `heti-upload-doc.md`，DeepSeek 准确回答项目代号 `HT-DOC-9527`、预算 `88 万元`、交付日期 `2026-12-31`、负责人 `林晓`；任务 `Completed` 并同步后台消息。
- **上传图片**：通过客户端附件选择器上传 `heti-upload-image.png`，DeepSeek Flash 识别出底部文字 `HETI-IMG-9527`、左侧红色圆形、右侧蓝色正方形、白色背景和黑色文字；任务 `Completed` 并同步后台消息。
- **交付物生成与后台下载**：DeepSeek 调用 `heti_document_generate` 生成《DeepSeek交付测试.docx》（含标题/正文/表格），客户端交付物抽屉展示“文档已生成”，后台任务状态 `Completed`、`model=deepseek-flash`、消息 3 条（含工具步骤与最终答复）、交付物 1 个（OfficeDocument，2601 字节），后台下载返回真实 Microsoft OOXML 文件；截图 `deepseek-artifact.png`。

### 15.4 回归与打包结果
- 后台 E2E：**108/108 通过**；E2E 结束时自动清理其创建的测试模型预设与 API 连接器，保持客户端同步配置干净。
- 桌面端测试：**15/15 通过**（含真实 OpenCode sidecar、真实 PostgreSQL、配置生成与能力 MCP 测试）。
- 小程序静态校验：全部通过。
- deb / rpm / AppImage 已用最新代码重新产出；客户端截图已更新至 `docs/screenshots/client/`（仅客户端截图，不含后台截图）。


## 16. 第十二轮需求验证（后台布局/交互优化 + 客户端对齐与聊天历史滚动）

### 16.1 后台管理端
- **仪表盘图表宽度**：图表行按上方统计卡片网格划分为近 7 日任务趋势 `md/lg=12`（占两张统计卡片宽度）、客户端平台分布 `md/lg=6`（占一张卡片宽度）、任务状态分布 `md/lg=6`（占一张卡片宽度）；重新编译后端前端并打包进 `heti-admin.jar`，确认仍不含“基于 OpenCode（MIT License）构建”字样。
- **全部弹窗表单顶部间距统一**：全局 `.el-dialog .el-form { padding-top: 10px; }` 统一所有新增/编辑弹窗表单（新增/编辑组织、编辑用户、新增/编辑模型预设、API 连接器、数据库模板、运营通知、客户端重命名、在线测试等）的顶部间距，编辑用户页面原单独样式已移除避免重复；重新编译前端并打包进 `heti-admin.jar` 验证生效。
- **组织树操作菜单**：将原“新增子级 / 编辑 / 删除”三个行内按钮统一收进当前节点行最右侧的 `⋯` 下拉菜单（点击 `⋯` 展开：新增子级、编辑、删除；删除项红色标识），并阻止点击菜单触发树节点选中。
- **用户审计刷新按钮**：补全页头 `display:flex; justify-content:space-between` 布局并同步到全局页头样式，刷新按钮固定在页面右侧，与模型预设、API 集成、通知管理等模块一致；过滤栏内的“重置”按钮保留。
- 后台前端已执行 `npm run build`，`backend` 执行 `gradlew clean shadowJar` 重新打包并重启 `18080` 服务；解压 JAR 校验 JS 资源无 MIT 页脚固定文案。

### 16.2 桌面客户端
- **姓名与在线/离线状态对齐**：昵称与状态标签统一 16dp 行高并置于 16dp 高的居中容器中，圆点、状态文字与姓名垂直居中对齐；截图 `main-conversation.png` 头部放大核对。
- **右上角工具栏对齐**：`已完成` 状态徽标、模型选择器、“工具”文字与开关统一固定 24dp 高度并垂直居中，流式运行时的“停止”按钮同样使用 24dp 工具栏按钮样式；截图 `main-conversation.png` 右上角放大核对。
- **聊天信息流滚动**：消息流区域保持占据剩余空间并固定在输入框上方；进入任务时自动定位到最新消息底部；新增即时滚动避免流式输出时滞后；用户向上滚动查看历史时不再强制拉回底部，右下角显示“↓ 回到底部”按钮，点击立即回到最新消息；实测 DeepSeek 输出 40 条长回复，上滑可见用户消息与历史内容，点击按钮回到末尾；截图 `chat-history-scroll.png`。

### 16.3 验证结果
- 后台 E2E：**108/108 通过**；桌面端测试：**15/15 通过**；小程序静态校验全部通过。
- 客户端 deb / rpm / AppImage 已用最新代码重新构建；后台 JAR 已重新打包并运行最新版本。


## 17. OpenCode sidecar 启动失败（exit=126）修复验证

- 原因定位：历史逻辑仅凭 `~/.heti/bin/opencode` 存在且可执行、大小超过 10MB 就直接复用；若本机残留了损坏、架构不兼容、旧版本或异常权限的可执行文件，sidecar 启动后会立即以 `exit=126` 退出，且原错误信息只有退出码缺少细节。
- 修复内容：
  - `SidecarBootstrap` 启动前对候选 sidecar 执行 `--version` 校验；校验失败自动删除并从安装包 `/sidecar/opencode` 重新释放，显式设置 `rxwr-xr-x` 权限（POSIX 环境），必要时回退至临时目录；
  - 释放过程使用带唯一后缀的临时文件原子替换，避免残留 `opencode.tmp` 造成文件损坏；
  - `OpenCodeSidecarManager` 启动前校验可执行权限，补充标准 `PATH`，捕获 sidecar 输出尾部并在启动失败信息中附带退出码、路径与诊断输出（126/127 提示权限/格式异常）；
  - 新增 `SidecarBootstrapTest`：构造 >10MB、具备执行权限但执行即 `exit 126` 的伪 sidecar，验证能自动重新释放并通过 `--version`/启动校验。
- 实测复现与修复：将 `/root/.heti/bin/opencode` 替换为启动即 `exit 126` 的 11MB 伪文件后启动客户端，日志显示“sidecar 版本校验失败 exit=126 → 检测到失效的 sidecar → 从安装包重新释放 → sidecar 已就绪”，释放后的二进制 SHA256 与安装包内置资源一致（`aab0a58c…1173`，v1.19.6），客户端登录后 sidecar 正常启动并连接运营网关。
- 桌面端测试：**16/16 通过**；deb / rpm / AppImage 已重新产出。


## 18. 多平台 OpenCode 运行时入库 Git（Mac / Windows / Linux 可直接打包运行）

- 已将 OpenCode v1.19.6 全平台运行时放入仓库并纳入 Git 版本管理：
  - `desktop/opencode-runtimes/linux-x64/opencode`（ELF x86-64）
  - `desktop/opencode-runtimes/linux-arm64/opencode`（ELF aarch64）
  - `desktop/opencode-runtimes/macos-arm64/opencode`（Mach-O arm64）
  - `desktop/opencode-runtimes/macos-x64/opencode`（Mach-O x86_64）
  - `desktop/opencode-runtimes/windows-x64/opencode.exe`（PE x86-64）
  - `desktop/opencode-runtimes/windows-arm64/opencode.exe`（PE ARM64）
  - 附带 `SHA256SUMS`、`README.md` 与 `.gitattributes`（`-text` 防止二进制换行转换）。
- `desktop/composeApp/build.gradle.kts` 新增 `stageSidecarRuntime` 任务：按当前主机 `os.name/os.arch` 自动选择对应平台运行时并复制为 jar 资源 `/sidecar/opencode`（可用 `-Pheti.sidecarPlatform=macos-arm64` 覆盖）；因此其它电脑 `git clone` 后在 Mac/Windows/Linux 直接 `./gradlew run` / `createDistributable` / 平台打包命令即可，无需本机预置 `~/.heti/bin/opencode`。
- `SidecarBootstrap` 适配跨平台文件名：Linux/macOS 释放为 `~/.heti/bin/opencode`，Windows 释放为 `~/.heti/bin/opencode.exe`，保留 `--version` 自检与失效自动重新释放修复。
- `scripts/fetch-opencode.sh` 更新为可下载 `all` 或指定平台到 `desktop/opencode-runtimes/` 并按 `SHA256SUMS` 校验。
- 实测验证：
  - 默认 Linux x64 打包/测试通过，`desktopTest` **16/16 通过**；
  - 使用 `-Pheti.sidecarPlatform=macos-arm64`、`windows-x64`、`linux-arm64` 生成 JAR 后校验 `sidecar/opencode` 的 SHA256 分别与对应平台运行时完全一致；Windows 版本为 `MZ` PE 可执行文件，macOS 版本为 Mach-O，Linux arm64 为 ELF aarch64；
  - 六个运行时 `sha256sum -c SHA256SUMS` 全部通过；
  - deb / rpm / AppImage 已重新产出（含对应平台 sidecar 资源）。


## 19. 模型下拉数据统一后台配置 + 国内大模型厂商入库

### 19.1 客户端模型下拉统一从后台获取
- 原因：原 `ChatViewModel` 调用 OpenCode `/config/providers` 接口，显示出 OpenCode 内置免费模型等后台未配置的模型。
- 修复：
  - `ChatViewModel` 新增 `configuredModels` 参数，不再调用 `api.listModels()`；聊天顶部模型下拉数据完全来自运营后台同步到本机的模型预设；
  - 仅展示后台已启用且可用（已配置 API Key 或本机模型地址）的预设；已移除客户端内置默认预设，`IntegrationSyncService` 同步后清理所有后台已不存在的旧预设及其本机密钥；
  - `OpenCodeConfigWriter` 将同一厂商的多个预设合并到同一个 provider，保证客户端按后台 `providerId + defaultModel` 发送模型选择与 OpenCode 配置一致；
  - 下拉项显示“后台预设名称 · 模型 ID”，实测截图仅显示后台配置的 `DeepSeek · deepseek-flash`，不再出现 OpenCode 内置模型。
- 截图：`docs/screenshots/client/model-dropdown.png`。

### 19.2 数据库新增国内常用大模型厂商
- `Db.kt` 模型预设种子新增并在已有数据库幂等补齐以下厂商名称与接入地址：
  - 百度千帆（文心一言）`https://qianfan.baidubce.com/v2`（ernie-4.5-turbo-128k）
  - 字节豆包（火山方舟）`https://ark.cn-beijing.volces.com/api/v3`（doubao-1-5-pro-32k-250115）
  - 腾讯混元 `https://api.hunyuan.cloud.tencent.com/v1`（hunyuan-turbos-latest）
  - 讯飞星火 `https://spark-api-open.xf-yun.com/v1`（4.0Ultra）
  - MiniMax `https://api.minimax.chat/v1`（MiniMax-Text-01）
  - 阶跃星辰 `https://api.stepfun.com/v1`（step-2-16k）
  - 百川智能 `https://api.baichuan-ai.com/v1`（Baichuan4）
  - 零一万物 Yi `https://api.lingyiwanwu.com/v1`（yi-large）
  - 硅基流动 SiliconFlow `https://api.siliconflow.cn/v1`（deepseek-ai/DeepSeek-V3）
  - 商汤日日新 `https://api.sensenova.cn/compatible-mode/v1`（SenseChat-5）
  - 原有 DeepSeek / 通义千问（阿里云百炼）/ Kimi（月之暗面）/ 智谱 GLM（BigModel）保留，并同步到客户端厂商目录与后台新增/编辑模型表单的厂商下拉。
- 后台实际数据库 `/api/admin/model-presets` 与 `/api/mobile/integrations` 已返回新增厂商（共 19 条预设，启用 16 条）。
- 桌面端测试补充同厂商多模型合并配置校验，测试 **16/16 通过**；后台 E2E **108/108 通过**；deb / rpm / AppImage 重新产出。
