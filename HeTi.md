# 核体（HeTi）— 基于 OpenCode 的智能体桌面与移动产品完整开发方案

## 角色与任务
你是本项目的全栈工程师。基于 MIT 许可的 OpenCode 开源代码，构建名为“核体（HeTi）”的商业产品。交付物包括：
1. 桌面客户端（Windows x64/arm64、macOS arm64、麒麟 Linux x86_64/arm64），KMP + CMP 原生 UI
2. 微信小程序（操作入口）
3. 微信服务号（仅消息通知）
4. 移动网关服务（多智能体客户端注册与指令路由）
5. 运营管理后台（Ktor + Vue3 + Vite，前端打包进 JAR）
6. 品牌 Logo（Canvas 绘制，字标“核体 HeTi”，总体为正方形，上方为"核体"中文，下方为“HeTi” 英文）

## 核心交付原则：自包含安装，零外部依赖
- 用户安装后双击即用，不需要安装 JDK、Node.js、Bun、Python、Microsoft Office、数据库客户端或任何运行时。
- 安装包内含裁剪 JRE（jlink）、OpenCode 服务端产物及其运行时、Office 文档处理库、JDBC 驱动、Skia/SQLite 原生库、回退字体。
- 所有平台安装包自包含，首次启动自动完成 sidecar 就绪与本地存储初始化。
- 根据开发情况，撰写对应的安装部署 README.md 文档。

## 技术栈
- 客户端：Kotlin 2.x + Compose Multiplatform（桌面 JVM target）、Ktor Client（HTTP/SSE/WebSocket）、kotlinx.serialization、kotlinx.coroutines、SQLDelight、Koin
- 打包：Compose Desktop 原生打包 + jlink 裁剪 JRE；Windows MSI、macOS DMG、麒麟 deb/AppImage/rpm
- OpenCode 服务端：编译为独立可执行产物（优先 Bun 单文件二进制），随安装包嵌入
- Office 文档处理：Apache POI（JVM 原生，随客户端 JAR 打包）
- **外部数据库：JDBC 直连（驱动随客户端 JAR 打包，包括 SQLServer/MySql/PGSql/Oracle 等常用数据库，不依赖目标机器安装数据库客户端）**
- 管理后台：Ktor（Kotlin）后端 + Vue3 + Vite 前端；前端构建产物打包进 Ktor JAR
- 移动网关：Ktor 或 Node.js，与后台可合并部署
- 小程序：原生微信小程序；服务号：模板消息/订阅消息
- 管理后台的数据统一采用 PGSql IP: 192.168.0.14 账号：postgres 密码：tockdata888 库名：Heti-Agent

## 架构总览

```
┌─────────────────────────────────────────────────────────┐
│                     桌面客户端（KMP+CMP）                  │
│  commonMain: protocol / network / domain / ui / storage / auth │
│  desktopMain: sidecar / platform / packaging / linux     │
│  desktopMain: office (POI) / api-hub / db-hub (JDBC)     │
└───────────────┬─────────────────────────────────────────┘
                │ 本地回环 HTTP/SSE/WebSocket
┌───────────────▼──────────────┐
│  OpenCode 服务端（sidecar）    │
│  随安装包嵌入，只监听 127.0.0.1 │
└──────────────────────────────┘
                │ 出站 WebSocket 长连接（智能体客户端注册后）
┌───────────────▼─────────────────────────────────────────┐
│  移动网关（你的服务器）                                    │
│  智能体客户端注册 / 指令路由 / 离线缓存 / 推送触发                  │
└───────┬───────────────────────────────┬─────────────────┘
        │                               │
┌───────▼────────┐              ┌───────▼────────┐
│  微信小程序      │              │  微信服务号      │
│  操作入口        │              │  仅消息通知      │
└────────────────┘              └────────────────┘
        │
┌───────▼─────────────────────────────────────────────────┐
│  运营管理后台（Ktor + Vue3，前端打包进 JAR）               │
│  用户/智能体客户端/任务/统计/通知/模型配置/API集成/数据库集成管理   │
└─────────────────────────────────────────────────────────┘
```


## 模块一：协议适配层（commonMain/protocol）

1. 阅读 `heti-core/packages/protocol` 与 `packages/sdk` 的 TypeScript 类型定义，提取客户端交互 API 契约：会话 CRUD、消息发送、SSE 事件流、终端 PTY（WebSocket）、权限请求与响应、模型列表、配置读写、交付物（artifact）事件、文件附件事件。
2. 用 `kotlinx.serialization` 定义 `@Serializable` 数据类。SSE 事件是带 `type` 标签的联合体，必须用 `sealed class` + `JsonContentPolymorphicSerializer` 做多态反序列化。
3. 定义 `OpenCodeApi` 接口：`createTask`、`listTasks`、`sendMessage`、`subscribeEvents(): Flow<ServerEvent>`、`openTerminal(): WebSocketSession`、`respondPermission`、`listModels`、`getConfig`、`listArtifacts`、`uploadAttachment`。
4. 契约测试：MockEngine 模拟 SSE 流；集成测试连开发机真实 `opencode serve`。

## 模块二：网络层（commonMain/network）

1. Ktor Client 实现 `OpenCodeApi`，桌面端 Engine 用 `CIO`。
2. 认证：Basic Auth，用户名 `opencode`，密码为 sidecar 启动时生成的随机 UUID，平台层注入，不硬编码、不落盘。
3. 基地址 `http://127.0.0.1:{port}`，端口由 sidecar 管理器分配。
4. `ConnectionState`（Connecting/Connected/Disconnected/Error）暴露为 `StateFlow`。
5. SSE 断线重连：指数退避，按 Last-Event-ID 续传（服务端不支持则重新拉快照）。
6. 错误映射：HTTP 错误码与 OpenCode 错误体转为领域异常；所有调用支持协程取消。

## 模块三：领域层与状态管理（commonMain/domain）

1. 用例：`TaskListUseCase`、`ChatUseCase`、`TerminalUseCase`、`PermissionUseCase`、`ModelConfigUseCase`、`ArtifactUseCase`、`OfficeDocumentUseCase`、`ExternalApiUseCase`、**`DatabaseUseCase`**。
2. 每个页面一个 ViewModel，持有 `StateFlow<UiState>`。
3. **任务模型**：
   - `Task`：id、标题、状态（`Pending`/`Running`/`WaitingApproval`/`Completed`/`Failed`/`Cancelled`）、创建时间、更新时间、交付物标签列表、模型标识、置顶标记。
   - `Artifact`：id、taskId、类型（文件/代码/报告/图片/Office文档/**数据集**）、名称、摘要、生成时间。
   - **交付物标签提取**：任务执行过程中从 Agent 消息与工具结果中提取交付物，归入该任务 `artifacts`，派生简短标签（如“3 个文件”“1 份报告”“1 份 Word 文档”“1 个数据集”），展示在任务列表项任务名称下方，不进入聊天流。
4. `ChatViewModel`：发送后乐观更新；订阅 SSE 增量合并；工具调用卡片状态；权限请求弹确认框；交付物事件触发标签刷新。
5. `TaskListViewModel`：拉取任务、按更新时间排序、搜索、置顶；实时更新状态与交付物标签。
6. 约束：业务状态全部在 `commonMain`；SSE 事件处理幂等。

## 模块四：客户端 UI 层（commonMain/ui，Compose Multiplatform）

### 4.1 主布局（参考微信电脑客户端）
- **左侧任务列表栏**（宽 300dp，可折叠）：顶部用户头像 + 昵称 + 在线状态；下方“新建任务”按钮。任务列表项：任务名称（主标题）、状态徽标 + 交付物标签集中显示在任务名称下方一行、最后更新时间、未读徽标。右键菜单：置顶/重命名/删除/查看交付物。底部：设置入口、智能体客户端、模型切换快捷入口。
- **右侧聊天区**：顶部标题栏（当前任务名称、状态、模型选择下拉、工具开关）。消息流（用户消息右对齐绿色气泡；助手消息左对齐卡片，支持 Markdown、代码块复制、工具调用折叠卡）。**交付物通过聊天框返回**：Agent 生成的交付物以卡片形式内嵌（文件/报告/代码/Office 文档/**数据集**五种卡片），点击可预览/打开/下载；同时同步更新左侧任务列表标签。附件上传区支持图片、Office 文档、文本文件。底部输入区：多行自适应、模型选择、发送快捷键（Enter 发送，Shift+Enter 换行）、附件/拖拽。
- **配色**：浅色背景 `#F5F5F5`、侧栏 `#EDEDED`、卡片 `#FFFFFF`、强调 `#07C160`、文字 `#191919`/`#888888`；深色背景 `#191919`、侧栏 `#232323`、卡片 `#2A2A2A`、强调 `#07C160`、文字 `#E0E0E0`/`#888888`。`HetiTheme` 跟随系统深浅色。
- **字体**：系统默认 + 回退；代码块等宽字体，系统缺失则随包嵌入开源字体。

### 4.2 组件清单
`HetiButton`、`HetiTextField`、`HetiCard`、`HetiAvatar`、`HetiBadge`、`HetiStatusDot`、`HetiTag`、`HetiDivider`、`HetiTooltip`；任务列表项；消息气泡；交付物卡片（文件/报告/代码/Office 文档/**数据集**五种样式）；权限确认对话框；终端面板；模型配置页；设置页（账户、智能体客户端、主题、模型 API Key、关于含 MIT 声明）；Office 文档预览组件；外部 API 配置面板；**数据库连接配置面板**。

### 4.3 多模型配置
- 设置页“模型配置”：内置 OpenAI、Anthropic、Google Gemini、DeepSeek、通义千问、Kimi、智谱 GLM、OpenRouter、本地 Ollama 等预设；每个提供商可添加多个 API Key/配置项，支持自定义 Base URL；配置项含提供商、显示名称、API Key（加密存平台安全存储）、Base URL、默认模型、是否启用；支持“测试连接”。
- 任务创建与聊天顶部可切换当前任务模型；默认模型在设置中指定。
- 配置通过 OpenCode 服务端配置接口写入，客户端只做 UI 与安全存储。

### 4.4 平台差异（desktopMain）
- 窗口：最小 1000x680，支持全屏最大化；macOS 原生标题栏透明，Windows/Linux 标准标题栏。
- 系统托盘、全局快捷键 `Cmd/Ctrl+Shift+H`、文件拖拽、系统通知（任务完成/需审批）。

## 模块五：sidecar 进程管理（desktopMain/sidecar）

1. `OpenCodeSidecarManager`：选 `127.0.0.1` 空闲端口；生成随机 UUID 密码；启动随包嵌入的 OpenCode 服务端可执行文件；轮询健康检查就绪（超时 30 秒）；注入 port/password；退出时优雅停止（6 秒超时强杀）。
2. 单实例锁（文件锁或端口锁）。
3. 崩溃检测：监控退出，自动重启最多 3 次，重启后通知 UI 重连。
4. 约束：只监听回环地址；密码仅内存传递；服务端产物随安装包分发。

## 模块六：客户端账户与智能体客户端注册（commonMain/auth + desktopMain）

### 6.1 登录方式（仅手机号）
- 首次启动登录页：手机号 + 短信验证码为主（验证码默认采用阿里云平台的通道，部署完成后，在运营后台配置阿里云密钥等参数），手机号 + 密码为辅。
- 手机号格式校验（中国大陆 11 位，预留国际区号扩展）。
- 验证码登录：输入手机号 → 获取验证码 → 60 秒倒计时 → 输入 6 位验证码 → 登录/注册一体。
- 密码登录：手机号 + 密码；支持“忘记密码”走验证码重置。
- **不提供邮箱登录**。
- 登录成功后获取 accessToken/refreshToken，存平台安全存储（Windows Credential Manager、macOS Keychain、Linux libsecret/Secret Service，麒麟缺失则降级为加密文件并提示）。401 自动刷新，失败登出。

### 6.2 智能体客户端注册与多机绑定
1. 客户端生成持久化 `deviceId`（UUID，存本地）。
2. 登录后向移动网关 `POST /api/devices/register`，携带 deviceId、deviceName（默认主机名可改）、platform、appVersion、publicKey。
3. 与网关建立出站 WebSocket 长连接（心跳 30 秒），网关指令经此连接到达客户端再转发本地 OpenCode 服务。
4. 客户端设置页可修改智能体客户端名并同步网关；可查看“我的智能体”列表。

## 模块七：本地存储（commonMain/storage）

SQLDelight 表：`task_meta`、`artifact_meta`、`device_config`、`draft`、`api_connector_meta`、**`db_connection_meta`**（连接 ID、名称、数据库类型、主机、端口、数据库名、用户名、启用状态、是否只读、最后连接测试时间）。敏感数据（token、API Key、密码、**数据库密码**、外部系统凭证）走平台安全存储，不入 SQLDelight。

## 模块八：Office 文档阅读与输出（desktopMain/office）

### 8.1 设计原则
- 不依赖 Microsoft Office、不依赖 Windows MCP、不依赖外部服务。所有解析与生成在客户端本地完成。
- 使用 Apache POI（JVM 原生库，随客户端 JAR 打包）。支持 DOCX/XLSX/PPTX 读写，DOC/XLS/PPT 读取兜底。
- 麒麟 Linux 与 Windows、macOS 共用同一套 POI 实现，无平台差异。

### 8.2 阅读能力
- 支持的格式：DOCX、XLSX、PPTX（优先）；DOC、XLS、PPT（读取兜底）。
- 提取策略：DOCX → 段落文本 + 表格（Markdown）+ 内嵌图片；XLSX → 每个工作表转 Markdown 表格，公式取缓存值或公式文本；PPTX → 按幻灯片提取标题/正文/备注，表格转 Markdown。
- 输出格式：Markdown 文本 + 图片附件列表。Markdown 作为文本附件提交 OpenCode，图片作为独立图片附件（若模型支持视觉）。
- 限制：单文档 ≤20MB，提取文本 ≤100K 字符（超出截断提示）。

### 8.3 输出能力
- 生成 DOCX（XWPF，标题/段落/表格/图片）、XLSX（XSSF，多工作表/表头样式/基础数字格式/公式）、PPTX（XSLF，标题页/内容页/图片页）。
- 触发方式：Agent 通过工具调用（客户端预置 Office 生成工具）触发，参数为结构化 JSON，客户端生成后将文件路径返回 Agent 作为交付物。
- 交付物集成：生成文件注册为 `Artifact`，类型 `OfficeDocument`，聊天流卡片可预览/下载/打开。

### 8.4 与 OpenCode 集成
- 阅读：客户端上传附件时完成解析，Markdown 作为消息附件注入。
- 生成：客户端注册本地工具端点（OpenCode 插件/工具注册机制）。Agent 调用时请求转发到客户端执行，生成后返回路径。若插件机制不足，兜底方案为拦截 Agent 返回的特定格式指令并本地执行。

## 模块九：外部业务系统 API 接入与解析框架（desktopMain/api-hub）

### 9.1 设计目标
- 实施团队（非开发者）可通过配置接入外部 REST/GraphQL API，无需修改客户端代码。
- Agent 能感知已配置的外部 API，并在任务中按需调用。
- 框架负责认证、请求构造、响应解析、错误处理。

### 9.2 连接器模型（Connector）
每个外部系统对应一个 `Connector`：`id`、`name`、`baseUrl`、`authType`（none/bearer/apiKey/basic/oauth2）、`authConfig`（加密存储）、`endpoints` 列表（`name` 语义名称、`method`、`path` 模板、`description` 自然语言描述、`parameters` 参数定义、`requestBodyTemplate`、`responseMapping` JSONPath）、`enabled`。

### 9.3 配置管理
- 客户端设置页“外部系统集成”：实施团队或高级用户添加/编辑连接器，配置加密存储。
- 管理后台“API 集成管理”：创建组织级模板推送给客户端（可选增强）。
- 导入/导出：JSON 格式，便于批量部署。

### 9.4 Agent 调用流程
1. 任务启动时，客户端将已启用连接器及端点描述注入 OpenCode 上下文。
2. Agent 判断需要调用时发出工具调用（工具名为端点名，参数为语义参数）。
3. 客户端拦截调用：替换路径占位符、构造请求体、附加认证头、发送 HTTP 请求、按 `responseMapping` 提取响应。
4. 解析结果返回 Agent，Agent 继续任务。
5. 记录审计日志（时间、连接器、端点、耗时、状态码、脱敏请求摘要）。

### 9.5 安全约束
- 认证凭证加密存储，不写入日志、不进入 Agent 上下文。
- 外部 API 调用仅在用户任务上下文发起。
- 支持配置“需要用户确认的端点”（写操作、发消息等），Agent 调用时弹出确认对话框。
- 请求超时默认 30 秒、响应大小限制默认 5MB。

## 模块十：外部数据库接入（desktopMain/db-hub）

### 10.1 设计原则
- **不依赖 MCP 服务器、不依赖 Python、不依赖目标机器安装数据库客户端**。客户端通过 JDBC 直连目标数据库，驱动随客户端 JAR 打包。
- 实施人员提供连接参数（IP/主机、端口、数据库类型、数据库名、用户名、密码），在客户端配置后即可使用。
- 写入操作默认需要用户确认，与 OpenCode 的权限确认机制打通。
- 凭据加密存储于平台安全存储，不进入 Agent 上下文、不写入日志。

### 10.2 支持的数据库类型（MVP）
- **PostgreSQL**（`org.postgresql:postgresql`）
- **MySQL / MariaDB**（`mysql:mysql-connector-java` 或 `org.mariadb.jdbc:mariadb-java-client`）
- **SQL Server**（`com.microsoft.sqlserver:mssql-jdbc`）
- **Oracle**（`com.oracle.database.jdbc:ojdbc11`）
- **SQLite**（`org.xerial:sqlite-jdbc`，用于本地文件数据库）
- 架构预留扩展点：新增数据库类型只需添加对应 JDBC 驱动依赖和 URL 模板。

### 10.3 连接配置模型（DbConnection）
- `id`：唯一标识
- `name`：显示名称（如“生产分析库”）
- `dbType`：`postgresql` / `mysql` / `sqlserver` / `oracle` / `sqlite`
- `host`、`port`、`database`、`schema`（可选）
- `username`、`password`（加密存储于平台安全存储，不入 SQLDelight、不入日志）
- `readOnly`：是否只读模式（默认 true）
- `enabled`：是否启用
- `jdbcUrlTemplate`：根据 dbType 自动生成，也允许高级用户手动覆盖
- `connectionProperties`：额外 JDBC 属性（如 SSL 模式、时区）

### 10.4 连接管理（客户端设置页“数据库连接”）
- 列表展示已配置连接：名称、类型、主机、状态（未测试/连接正常/连接失败）、只读标记。
- 新建/编辑连接：表单填写上述参数，密码输入框掩码显示。
- **测试连接**：点击后立即尝试 JDBC 连接，返回成功/失败及错误摘要（不暴露密码）。
- 删除连接：二次确认。
- 导入/导出：连接配置（不含密码）可 JSON 导出，便于实施团队批量部署；密码需导入后手动填入或由管理后台下发加密凭据。

### 10.5 Agent 数据库工具（通过 OpenCode 工具注册）
客户端向 OpenCode 注册以下工具（参考 OpenCode 自定义工具机制）：
1. **`db_list_connections`**：列出已启用连接（只返回名称、类型、只读标记，不返回密码）。
2. **`db_inspect_schema`**：参数 `connectionId`、`tablePattern`（可选）。返回表列表、列定义、主键/外键、索引。用于 Agent 了解数据库结构。
3. **`db_query`**：参数 `connectionId`、`sql`、`maxRows`（默认 500）。执行 SELECT/EXPLAIN/SHOW/DESCRIBE 等只读语句，返回结果集（JSON 行数组）。**非只读语句在此工具中一律拒绝**。
4. **`db_execute`**（仅当连接 `readOnly=false` 时注册）：参数 `connectionId`、`sql`、`previewOnly`（默认 true）。首次调用返回预览（影响行数估算、SQL 摘要），需用户通过 OpenCode 权限确认后再次调用 `previewOnly=false` 执行。写入操作走 OpenCode 的权限确认流程。

### 10.6 安全约束（必须严格遵守）
- **凭据隔离**：数据库密码只存在于平台安全存储和 JDBC 连接建立时的内存中。不出现在 Agent 上下文、工具返回值、日志、审计记录中。
- **只读优先**：新建连接默认 `readOnly=true`。开启写入需要在 UI 中显式勾选并二次确认。
- **SQL 注入防护**：`db_query` 和 `db_execute` 接受原始 SQL，但客户端在发送前做基础校验：拒绝多语句拼接（分号后还有内容）、拒绝空 SQL、限制 SQL 长度（默认 10000 字符）。不依赖字符串拼接参数，Agent 应使用完整 SQL。
- **结果集限制**：`maxRows` 默认 500，上限 5000；单次查询返回数据大小限制 5MB。
- **超时控制**：查询超时默认 30 秒，可配置；连接超时默认 10 秒。
- **审计日志**：记录每次数据库操作：时间、用户、智能体客户端、connectionId、操作类型（inspect/query/execute）、SQL 摘要（截断 500 字符，脱敏密码类字面量）、耗时、状态、返回行数。日志本地保存，可配置上报到管理后台（不含数据内容）。
- **麒麟兼容**：JDBC 驱动为纯 Java 或含对应架构原生库。PostgreSQL/MySQL/SQLite 驱动纯 Java，无架构问题。Oracle/SQL Server 需验证 arm64 兼容性（若目标麒麟为 arm64，优先确认驱动是否含 aarch64 原生库，否则在文档中标注限制）。

### 10.7 管理后台集成
- 管理后台新增“数据库集成”页面：
  - 查看所有组织级数据库连接模板（不包含密码，密码由客户端实施时填入或通过加密通道下发）。
  - 创建/编辑/删除模板。
  - 查看数据库操作审计统计（按用户/连接/操作类型）。
  - 推送模板到指定用户或组织。
- 管理后台不存储任何实际数据库密码。

### 10.8 验证清单
- PostgreSQL：配置连接、测试连接成功、Agent 执行 `db_inspect_schema` 获取表结构、`db_query` 执行 SELECT 返回结果。
- MySQL：同上。
- 只读保护：`readOnly=true` 的连接上调用 `db_execute` 被拒绝。
- 写入确认：`readOnly=false` 的连接上 `db_execute` 首次返回预览，用户确认后执行。
- 凭据安全：检查 Agent 消息、工具返回值、日志中均无密码明文。
- 麒麟 x86_64 和 arm64：验证 JDBC 驱动加载与连接正常。

## 模块十一：麒麟 Linux 专项适配（desktopMain/linux）

1. 目标环境确认：麒麟 V10，架构 x86_64 或 arm64，桌面环境 UKUI/MATE，确认 glibc 版本与 Wayland/X11 会话。打包前在真实目标机器执行 `ldd --version`、`uname -m`、`echo $XDG_SESSION_TYPE`。
2. 打包产物：deb + AppImage；openEuler 系加 rpm；x86_64 与 arm64 分别构建。AppImage 用较老基础镜像（Ubuntu 20.04/Debian 11）保证 glibc 向前兼容；deb 依赖宽松。
3. JRE 与原生依赖：**jlink 裁剪 JRE 时必须包含 `java.sql` 模块**（JDBC 必需，缺少会导致数据库连接失败），同时包含 `java.base`、`java.desktop`、`java.net.http`、`jdk.crypto.ec` 等。Skia/SQLite 原生 `.so` 按架构携带。POI 为纯 Java，JDBC 驱动中 PostgreSQL/MySQL/SQLite 为纯 Java，Oracle/SQL Server 需按架构验证。arm64 必须在真实飞腾/鲲鹏或 QEMU 环境验证。
4. 桌面环境适配：窗口装饰、托盘（UKUI 可能需 `libappindicator`）、文件选择器、fcitx5 中文输入；Wayland 优先走 XWayland（`GDK_BACKEND=x11`）；随包嵌入 Noto Sans CJK 子集。
5. 启动脚本：检测 glibc 版本，设置环境变量，提供 `.desktop` 文件。
6. 验证清单：真实麒麟 V10（x86_64 和 arm64 各一台）验证安装、启动、中文输入、托盘、登录注册、Agent 读写文件、Office 文档解析与生成、外部 API 调用、**数据库连接与查询**、退出清理 sidecar。

## 模块十二：微信小程序（操作入口）

### 12.1 设计原则
- UI 风格参考微信聊天界面布局与配色（#07C160 强调色）。
- 小程序只做操作入口；所有 Agent 执行发生在用户电脑上，经网关路由。
- 登录：微信一键登录（openid）绑定核体账户（手机号账户），首次绑定需短信验证手机号。
- 关于微信小程序需要用到的配置参数，运营后台提供配置功能。
- **不使用底部 Tab 栏**。全局导航通过左上角“...”抽屉菜单完成。

### 12.2 页面与导航

**首页 = 任务列表页（无底部 Tab）**
- 顶部导航栏：左侧“...”按钮（抽屉菜单），中间“核体”，右侧“+”新建任务。
- 主体：任务列表，按更新时间倒序排列。任务项显示：任务名称、状态徽标、交付物标签、最后更新时间、所属智能体客户端名（小字）。点击进入聊天框。
- 支持下拉刷新、上拉加载更多。顶部可选智能体客户端筛选器（横向滚动 chip）。

**聊天框页**
- 顶部：返回、任务名称 + 状态、右侧“...”任务操作（停止、重命名、查看交付物）。
- 消息流：用户消息右对齐、助手消息左对齐，支持文字与简单 Markdown；交付物以卡片展示（文字类可预览，文件类提示“在电脑端查看”）。
- 底部输入框：发送文字指令；快捷指令（继续、停止、查看状态）。
- 权限请求：弹出确认卡片，允许/拒绝。

**左上角“...”抽屉菜单**
- 用户信息区：头像、昵称、手机号（脱敏）。
- 菜单项：智能体客户端、新建任务、通知设置、账户与安全、关于（版本号、MIT 声明）。
- 从左侧滑出，遮罩点击关闭。

**新建任务页**
- 表单：任务描述、选择智能体客户端（下拉显示在线状态）、选择模型、提交。

### 12.3 与网关的交互
- 小程序所有请求带核体账户 token，经网关鉴权。
- 网关根据 `userId + deviceId` 路由到对应智能体客户端的 WebSocket 连接。
- 智能体客户端离线时网关缓存指令并在智能体客户端上线后推送（可配置过期时间）。
- 小程序不直连任何电脑的 OpenCode 服务。

## 模块十三：微信服务号（仅消息通知）

### 13.1 定位
- **只做消息通知，不做对话交互**。使用模板消息或一次性订阅消息。
- 需要用到的微信服务号配置参数，在运营后台提供配置功能。

### 13.2 通知场景
1. 任务完成：任务名称、状态、交付物标签摘要、耗时；点击跳转小程序聊天框页。
2. 需要审批：Agent 请求权限（含数据库写入确认），推送提醒；点击跳转小程序权限确认页。
3. 任务失败/异常：错误摘要；点击跳转聊天框页。
4. 智能体客户端离线告警（可选）。
5. 运营通知（管理后台手动触发）。

### 13.3 实现要点
- 服务号后台配置模板消息，关联自营小程序。
- 服务号自定义菜单配置“进入核体”跳转小程序首页。
- 网关在对应事件发生时调用服务号 API 推送；用户可在小程序“通知设置”中按类型开关。
- 推送内容不包含敏感信息（文件内容、API Key、数据库密码、外部 API 凭证）。

## 模块十四：运营管理后台（Ktor + Vue3 + Vite，前端打包进 JAR）

### 14.1 后端（Ktor）
- 技术：Ktor + Exposed + JWT 鉴权 + PostgreSQL/MySQL。
- 模块：认证、用户管理、智能体客户端管理、任务管理（不存会话明文）、统计、通知管理、模型预设管理、**API 集成管理**、**数据库集成管理**、系统设置。
- API 风格：REST + JSON，统一错误码，分页规范。
- 与移动网关可合并部署或分离。

### 14.2 前端（Vue3 + Vite）
- 技术：Vue3 + Vite + TypeScript + Pinia + Vue Router + Element Plus + ECharts。
- 页面：登录、仪表盘、用户管理、智能体客户端管理、任务管理、通知管理、模型预设、API 集成、**数据库集成**、系统设置。
- 布局：左侧菜单 + 顶部栏 + 内容区，中性色 + 品牌色点缀，页脚展示 OpenCode MIT 声明。

### 14.3 前端打包进 Ktor JAR
- Vue `npm run build` 产出 `dist/` → Gradle 复制到 `src/main/resources/static/` → Ktor 托管 `/admin/*`，未命中回退 `index.html`。
- 最终交付单个可执行 JAR，内含后端 API + 前端静态资源，启动即提供完整管理后台。

## 模块十五：品牌 Logo（Canvas 绘制）

- 正方形 Logo，字标“核体 HeTi”，品牌绿 `#07C160` 为主色，提供浅色底和深色底两版。
- HTML5 Canvas 绘制，输出 1024x1024 PNG，生成多尺寸。
- 构图：正方形圆角底（圆角约 22%），中央抽象“核”意象（原子轨道/六边形/嵌套圆环），下方或右侧字标。
- 导出：应用图标（.ico/.icns/.png）、小程序头像、服务号头像、管理后台 favicon、启动画面。
- 交付：`brand/logo-canvas.html`、`brand/logo.svg`、`brand/exports/`、品牌规范说明。

## 模块十六：测试策略

1. 协议层：MockEngine 单测 + 真实 `opencode serve` 集成测试。
2. ViewModel：`kotlinx-coroutines-test`。
3. UI：`runComposeUiTest` 快照测试（可选）。
4. 端到端：启动 → sidecar → 手机号登录 → 新建任务 → 发消息 → 流式回复 → 交付物卡片 → 标签更新 → 权限确认 → 退出干净。
5. 多模型：配置两家提供商，切换验证。
6. Office：上传 DOCX/XLSX/PPTX 解析；生成 DOCX/XLSX/PPTX 验证卡片与下载。
7. 外部 API：配置 REST API 连接器，验证调用、认证头、用户确认、凭证不泄露。
8. **数据库**：PostgreSQL/MySQL 连接测试、schema 查询、SELECT 查询、只读保护、写入确认、凭证安全、麒麟验证。
9. 小程序：登录绑定 → 首页倒序列表 → 聊天框 → 抽屉菜单 → 发指令 → 桌面执行 → 服务号通知 → 跳转。
10. 管理后台：单 JAR 启动 → `/admin` → 各页面 → 通知/统计/API 集成/数据库集成。
11. 麒麟专项：按模块十一清单在真实机器验证。

## 分阶段交付与验收

### 阶段 1：协议层 + 最小聊天界面
验收：流式显示、工具调用文本呈现。

### 阶段 2：完整客户端 UI 与任务模型
验收：UI 与微信电脑端布局配色一致，任务标签正确更新，多模型可切换。

### 阶段 3：登录、sidecar 集成与三平台打包
验收：干净机器（含麒麟 x86_64 和 arm64）安装后双击即用。

### 阶段 4：Office 文档能力 + 外部 API 框架
验收：Office 解析与生成正确；外部 API 调用与响应解析正确；凭证安全。

### 阶段 5：外部数据库接入
JDBC 驱动集成、连接配置 UI、Agent 数据库工具注册、只读/写入保护、审计日志。验收：按模块十验证清单通过。

### 阶段 6：移动网关、小程序、服务号
验收：小程序发指令到桌面执行，服务号通知可跳转。

### 阶段 7：管理后台与 Logo
验收：单 JAR 启动后台可用；Logo 小尺寸可读。

### 阶段 8：打磨与全平台测试
验收：全平台验收清单、麒麟专项验证、MIT 声明。

## 必须遵守的约束
1. 不修改 `heti-core/` 中 OpenCode 核心逻辑。
2. 业务状态全部在 `commonMain`，平台层只封装系统能力。
3. sidecar 只监听回环地址，密码随机生成不落盘。
4. UI 不内嵌 WebView，全部 Compose 原生绘制。
5. 所有安装包自包含运行时与依赖，用户无需安装 JDK/Node/Bun/Python/数据库客户端。
6. 登录仅支持手机号（验证码/密码），不提供邮箱登录。
7. 小程序不使用底部 Tab 栏，首页为任务列表（按更新时间倒序），智能体客户端/我的等功能在左上角“...”抽屉菜单。
8. 管理后台前端构建产物必须打包进 Ktor JAR，单 JAR 启动即提供完整后台。
9. **数据库密码只存平台安全存储，不出现在 Agent 上下文、工具返回值、日志、推送通知中。**
10. **数据库连接默认只读，写入操作必须经过 OpenCode 权限确认流程。**
11. 保留 OpenCode MIT 许可证声明，在客户端“关于”、小程序抽屉菜单“关于”、管理后台页脚展示。
12. 网络调用支持取消，SSE/WebSocket 随窗口生命周期管理。
13. 麒麟 Linux 必须在真实