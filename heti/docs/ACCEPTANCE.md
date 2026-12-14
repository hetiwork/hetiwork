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

结果：**31/31 通过**：管理员登录/鉴权、仪表盘统计、用户/智能体客户端/任务分页与详情、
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

单元/集成测试：**12 项通过、0 失败、0 跳过**：

| 测试类 | 数量 | 覆盖 |
| --- | ---: | --- |
| ProtocolTest | 2 | SSE 事件多态反序列化、未知事件降级 |
| TaskRepositoryTest | 2 | 远端合并保留置顶/未读/交付物、状态流转 |
| SqlitePersistenceTest | 1 | SQLDelight/SQLite 跨重启持久化、状态更新、删除 |
| OfficeRoundTripTest | 2 | POI 生成并重新解析 DOCX / XLSX / PPTX |
| DatabaseGuardTest | 3 | 只读连接拒绝写入、多语句 SQL 拒绝、4 个 Agent 工具定义 |
| RealSidecarIntegrationTest | 1 | **真实 OpenCode v1.19.6**：启动、健康检查、会话创建/列表/重命名/删除、/event SSE |
| PostgresServiceIntegrationTest | 1 | 数据库面板链路：真实 PostgreSQL 16.4 连接测试、只读查询、表结构读取、只读写入拦截、审计 |

真实 sidecar 接入：

- 已下载 OpenCode v1.19.6（MIT）并随安装包分发：`desktop/composeApp/src/desktopMain/resources/sidecar/opencode`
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
