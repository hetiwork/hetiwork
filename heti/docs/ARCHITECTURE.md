# 核体 HeTi 架构说明

## 1. 总体架构

```
┌────────────────────────────────────────────────────────────┐
│ 桌面客户端（KMP + Compose Multiplatform，Windows/macOS/麒麟） │
│ commonMain: protocol / network / domain / ui / auth / storage│
│ desktopMain: sidecar / office(POI) / api-hub / db-hub / linux│
└──────────────┬─────────────────────────────────────────────┘
               │ 127.0.0.1 HTTP / SSE / WebSocket（Basic Auth，端口随机）
┌──────────────▼─────────────┐
│ OpenCode 服务端（sidecar）  │  随安装包分发，只监听回环地址
└──────────────┬─────────────┘
               │ 出站 WebSocket 长连接（客户端注册后）
┌──────────────▼─────────────────────────────────────────────┐
│ 运营后台 + 移动网关（单 Ktor JAR）                           │
│ JWT 鉴权 / 客户端注册 / 指令路由 / 离线队列 / 统计 / 通知       │
│ Vue3 管理后台静态资源（/admin）                              │
└───────┬──────────────────────────────┬──────────────────────┘
        │                              │
┌───────▼────────┐            ┌────────▼─────────┐
│ 微信小程序      │            │ 微信服务号        │
│ 操作入口        │            │ 仅消息通知        │
└────────────────┘            └──────────────────┘
```

## 2. 技术选型与职责

| 层 | 技术 | 职责 |
| --- | --- | --- |
| 桌面 UI | Compose Multiplatform 1.9 / Kotlin 2.2 | 全原生绘制，微信电脑端布局与配色 |
| 桌面网络 | Ktor Client CIO | OpenCode API、SSE、Basic Auth、断线退避 |
| 桌面本地能力 | Java 21 API、POI、JDBC | sidecar 管理、Office 读写、数据库/API 集成 |
| 运营后台 | Ktor 3.2 + 原生 JDBC（HikariCP） | REST、JWT、WebSocket、单 JAR |
| 管理前端 | Vue3 + Vite + Element Plus + ECharts | 运营页面，构建产物打入 JAR |
| 数据 | PostgreSQL（开发/生产统一，已移除 H2） | 用户、智能体客户端、任务、通知、模板、审计 |
| 小程序 | 原生微信小程序 | 任务列表、聊天、智能体客户端、通知、抽屉导航 |

## 3. 关键数据流

### 3.1 手机号登录
1. 客户端 `POST /api/mobile/auth/sms/send`，网关写 `sms_code` 并调用阿里云短信（未配置→开发模式 123456）。
2. `POST /api/mobile/auth/login` 校验验证码/密码，签发 `typ=user` 的 JWT（access + refresh）。
3. 令牌写入平台安全存储；401 自动刷新，失败登出。

### 3.2 任务下发与执行
1. 桌面启动后 `POST /api/gateway/devices/register`，网关生成一次性 `deviceToken`（只存 SHA-256）。
2. 桌面以 `ws://…/ws/device?deviceId&token` 建立长连接，30 秒心跳。
3. 小程序 `POST /api/mobile/tasks` → 网关落库任务与用户消息 → 在线直接下发 `task.create`，离线进入 `device_command` 队列。
4. 桌面执行后上报 `task.status` / `message` / `artifacts` / `permission`，网关更新任务与交付物标签。
5. 任务完成或需审批 → 写 `notification` → 服务号模板消息（已绑定且有模板时）→ 小程序跳转聊天/审批页。

### 3.3 交付物标签
交付物 JSON 存 `task.artifacts_json`（文件/代码/报告/图片/Office 文档/数据集）。
客户端与管理端由同一规则派生短标签（“3 个文件”“1 份 Word 文档”“1 个数据集”），
只显示在任务名称下方，不进入聊天流。

## 4. 数据模型（运营库）

`admin_user`、`app_user`、`sms_code`、`device`、`task`、`message`、`notification`、
`model_preset`、`api_connector`、`db_template`、`db_audit`、`device_command`、
`wechat_binding`、`system_setting`。完整 DDL 见 `contracts/schema.sql`。

约定：
- 主键为应用侧 UUID（`VARCHAR(36)`）；时间为 epoch 毫秒 `BIGINT`；
- 密码/密钥只存哈希或掩码，真实凭证在平台安全存储；
- 管理端不保存 OpenCode 会话明文，只存任务元数据与消息摘要。

## 5. 安全模型

| 资产 | 存储位置 | 约束 |
| --- | --- | --- |
| 用户/管理员密码 | 数据库（BCrypt） | 不可逆 |
| 移动/管理 JWT | 客户端 localStorage / 安全存储 | 分区 `typ` 校验，有效期可配 |
| 客户端令牌 | 网关：SHA-256；桌面：安全存储 | 注册时一次性下发 |
| 模型 API Key | 平台安全存储 | 不进入 Agent 上下文/日志 |
| 数据库密码 | 平台安全存储 | 不进入工具返回/审计/通知 |
| sidecar 密码 | 进程内存 | 每次启动随机 UUID，环境变量注入 |

数据库访问额外约束：只读优先、单语句、长度限制、30 秒超时、500 行默认/5000 上限、
5MB 结果上限、写入必须 previewToken + OpenCode 权限确认、审计 SQL 脱敏截断。

## 6. 与需求模块的对应

| 需求模块 | 落地位置 | 状态 |
| --- | --- | --- |
| 一 协议适配 | `desktop/…/protocol`、`network` | 已实现；真实 OpenCode v1.19.6 集成测试通过 |
| 二 网络层 | `KtorOpenCodeApi`、`SseParser` | 已实现并与真实 sidecar 联调通过 |
| 三 领域/状态 | `domain/**`、ViewModel | 已实现 |
| 四 客户端 UI | `ui/HetiApp.kt`、`ui/SettingsPanels.kt` | 微信电脑端式聊天：头像气泡、Enter 发送、真实附件/图片缩略图、流式指示、工具折叠、代码复制、右键菜单；设置面板接入真实模型/API/数据库服务 |
| 五 sidecar | `OpenCodeSidecarManager` | 已实现并内置 v1.19.6 二进制，集成测试通过 |
| 六 账户/注册 | `auth/**`、`GatewayDevicePort`、移动 API、客户端登录页 | 已实现；客户端登录/退出登录已实测 |
| 七 本地存储 | SQLDelight + SQLite（`SqliteTaskRepository`） | 已接入并测试跨重启持久化 |
| 八 Office | `PoiOfficeService` | 已实现；DOCX/XLSX/PPTX 生成再解析测试通过 |
| 九 外部 API | `ApiHubService` + 后台在线测试端点 | 已实现并在线验证（管理后台与客户端均有“在线测试”） |
| 十 数据库 | `JdbcDatabaseService` + 客户端数据库面板 | 连接测试/SQL 在线预览/表结构/审计已在 UI 实测（PostgreSQL 16.4）；后台支持模板推送 |
| 十一 麒麟 | `packaging/linux`、deb/rpm/AppImage | x86_64 三种安装包已产出并在 glibc 2.28 上运行；arm64 待真机 |
| 十二 小程序 | `miniapp/**` | 已实现并通过静态校验 |
| 十三 服务号 | 网关 `WeChatService` + 配置页 | 已实现；真实模板需配置 |
| 十四 运营后台 | `backend/**` + `admin-ui/**` | E2E 27 项 + 浏览器验收 13 项通过 |
| 十五 Logo | `brand/**` | 已导出并自动校验 |
| 十六 测试 | `scripts/e2e.mjs`、`scripts/admin-ui-e2e.mjs`、桌面测试 | 已执行，结果见验收文档 |

## 7. 设计约束落地

- 不修改 `heti-core`；本仓库不包含其源码，sidecar 以产物方式集成。
- 业务状态在 `commonMain`；`desktopMain` 只封装系统能力。
- 桌面 UI 全 Compose，无 WebView。
- 管理后台前端构建产物自动复制进 JAR（Gradle `syncAdminUi`）。
- 安装包自包含：Compose `createDistributable` 已带裁剪运行时；sidecar 二进制按流水线放入。
- 登录仅手机号；小程序无底部 Tab，首页任务列表倒序，功能在左上角“...”抽屉。
- MIT 声明：桌面“关于”、小程序抽屉“关于”、管理后台页脚，以及 `THIRD_PARTY_NOTICES.md`。
