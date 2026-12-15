# 核体 HeTi

基于 OpenCode（MIT）的智能体桌面与移动产品完整工程。本仓库按 `HeTi.md` 需求实现，
包含桌面客户端、微信小程序、微信服务号通知、移动网关、运营管理后台、品牌 Logo 与部署文档。

## 交付物

| 目录 | 内容 | 验证状态 |
| --- | --- | --- |
| `backend/` | 运营后台 + 移动网关 + 微信服务（Ktor，单可执行 JAR，内置前端） | E2E 27/27 通过 |
| `admin-ui/` | 运营后台前端（Vue3 + Vite + TS + Element Plus + ECharts） | 构建通过 + 13 项浏览器验收通过 |
| `desktop/` | 桌面客户端（Kotlin 2.2 + Compose Multiplatform 1.7.3，三平台） | 13 项测试通过；deb/rpm/AppImage 已产出 |
| `miniapp/` | 原生微信小程序（无 TabBar，抽屉导航） | 结构/语法/绑定静态校验通过 |
| `brand/` | Logo（Canvas 源 + SVG + PNG/ICO 全尺寸） | 25 项自动校验通过 |
| `contracts/` | OpenAPI 契约、PostgreSQL DDL、设计令牌 | 基准文档 |
| `scripts/e2e.mjs` | 端到端冒烟测试（登录/客户端/WS/任务/通知/在线测试/数据库/组织树/密钥/交付物/用户审计/搜索分页） | 90 项通过 |
| `docs/` | 架构、部署、验收、已知限制 | — |

## 快速启动（运营后台）

前置：JDK 21+、Node 20+。前端产物自动打进 JAR。

```bash
cd admin-ui && npm install && npm run build
cd ../backend && ./gradlew shadowJar
java -jar build/libs/heti-admin.jar
# 打开 http://127.0.0.1:8080/admin/   admin / admin123
```

若 8080 被占用：`HETI_PORT=18080 java -jar build/libs/heti-admin.jar`，
并同步修改后台“系统设置 → 网关地址”，或设置 `HETI_GATEWAY_URL`。

开发环境与生产环境统一使用 PostgreSQL（不再使用 H2）。默认连接：
`jdbc:postgresql://192.168.0.14:5432/Heti-Agent`，账号 `postgres`，密码 `tockdata888`；
首次启动自动建表并写入演示数据，可通过环境变量覆盖：

```bash
HETI_DB_URL='jdbc:postgresql://192.168.0.14:5432/Heti-Agent' \
HETI_DB_USER=postgres HETI_DB_PASSWORD='tockdata888' \
HETI_JWT_SECRET="$(openssl rand -hex 32)" \
java -jar build/libs/heti-admin.jar
```

目标库需提前创建：`CREATE DATABASE "Heti-Agent" WITH ENCODING 'UTF8';`

## 桌面客户端

```bash
cd desktop
./gradlew :composeApp:run                              # 启动客户端（自动拉起 sidecar）
./gradlew :composeApp:desktopTest                      # 11 项测试（含真实 sidecar）
./gradlew :composeApp:createDistributable              # 自包含应用镜像（273MB）
./gradlew :composeApp:packageDeb :composeApp:packageRpm
bash packaging/linux/build-appimage.sh                 # AppImage
```

OpenCode v1.19.6 二进制已随安装包分发
（`desktop/composeApp/src/desktopMain/resources/sidecar/opencode`，可用 `scripts/fetch-opencode.sh` 重新获取）。
首次启动释放到 `~/.heti/bin/opencode`，使用独立数据目录 `~/.heti/opencode-home`，
以 `127.0.0.1:<随机端口>` + 随机密码启动；详见 `desktop/README.md`。
Linux 安装包产物：`desktop/composeApp/build/compose/binaries/main/{deb,rpm,appimage}/`。

## 微信小程序

微信开发者工具导入 `miniapp/`，修改 `config.js` 的 `baseUrl` 为网关地址。
页面：任务列表（首页）、聊天、新建任务、登录绑定、智能体客户端、通知设置、账户、关于；
左上角“...”抽屉导航，无底部 Tab。

## 核心约束落地

1. 不修改 OpenCode 核心；sidecar 产物随安装包分发。
2. sidecar 仅监听 `127.0.0.1`，随机密码不落盘。
3. 桌面 UI 全 Compose 原生绘制，无 WebView。
4. 登录仅手机号（验证码/密码），无邮箱入口。
5. 小程序无底部 Tab；首页任务列表按更新时间倒序；功能在“...”抽屉。
6. 管理后台前端打包进 Ktor JAR，单 JAR 即完整后台。
7. 数据库密码只存平台安全存储，不进入 Agent 上下文/日志/通知。
8. 数据库连接默认只读，写入必须经过权限确认。
9. OpenCode MIT 声明出现在客户端“关于”、小程序抽屉、后台页脚与
   `THIRD_PARTY_NOTICES.md`。

## 文档

- [架构说明](docs/ARCHITECTURE.md)
- [安装部署手册](docs/DEPLOYMENT.md)（后台/PostgreSQL/Nginx/小程序/三平台打包/麒麟）
- [验收记录与已知限制](docs/ACCEPTANCE.md)
- [后台接口契约](contracts/openapi.yaml)
- [数据库结构](contracts/schema.sql)
- [设计令牌](contracts/design-tokens.md)

## 已知限制（摘要）

真实 OpenCode v1.19.6 sidecar 联调、SQLDelight 持久化、Linux deb/rpm/AppImage 与
浏览器端验收均已完成。仍需在对应环境/凭证下执行的现场验证：Windows MSI、macOS DMG、
麒麟 arm64 真机、真实模型 API Key 对话、阿里云短信与微信真实凭证；详见
`docs/ACCEPTANCE.md` 第 5 节，验收截图见 `docs/screenshots/`。

## 许可证

MIT（见 `LICENSE`）。OpenCode 及其衍生部分遵循原 MIT 许可证，见 `THIRD_PARTY_NOTICES.md`。


## 第二轮功能细化（已交付）

- **UI 紧凑化**：管理后台侧栏/间距/卡片密度整体收紧；桌面端侧栏 272dp、消息/输入区紧凑布局；小程序全部页面间距压缩。
- **桌面客户端（参照微信电脑端）**：
  - 双向头像气泡、助手卡片、流式回复指示（“正在接收智能体流式回复…”/“生成中…”）
  - 输入框 **Enter 发送、Shift+Enter 换行**，支持多行自适应
  - 真实文件选择附件（图片/Office 文档/文本），图片在输入区与消息气泡内直接缩略显示；sidecar 未返回上传 URL 时自动以 data URL 内联提交
  - 工具调用折叠卡（输入/输出/错误）、代码块一键复制、Markdown 粗体/行内代码渲染
  - 交付物卡片点击预览/打开；任务右键/“⋯”菜单：置顶、重命名、删除、查看交付物；侧栏可折叠
  - 设置面板真实可用：模型预设新增/编辑/删除/测试连接/设为默认；外部 API 连接器新增/编辑/删除/在线测试/调用；数据库连接新建/编辑/删除、**测试连接**、**SQL 在线预览**、查看表结构、审计记录
- **管理后台**：API 集成卡片新增“在线测试”（任意 Base URL/路径/认证方式实时请求并显示状态码、耗时、响应预览）；数据库模板新增“推送模板到用户”；全部列表卡片化。
- **小程序**：全局间距紧凑化；术语统一为“智能体客户端”。
- 新增截图：`docs/screenshots/desktop-chat.png`、`desktop-image-attachment.png`、`desktop-db-test.png`、`desktop-database-preview.png`、`api-online-test.png`。


## 第三轮功能细化（已交付）

对照 `HeTi.md` 与反馈逐项完成：

1. 管理后台侧栏顶部 Logo + 站点名称居中，顶部留白增大；页面标题/描述区整体压低，模块统一紧凑。
2. 用户/智能体客户端/任务等全部列表卡片间距、字段间距、字号进一步收紧；标题与表单标签统一不换行。
3. 任务管理状态统一（兼容 `Running`/`Completed`/`WaitingApproval` 等大小写）：已完成/失败/已取消任务不再显示“停止”按钮，可停止任务可正常下发停止指令。
4. API 集成按认证方式动态展示认证参数：Bearer Token、API Key（Header 名称 + Key）、Basic（用户名 + 密码）、OAuth2（Access Token/Token URL/Client ID/Client Secret）；编辑/在线测试同步适配。
5. 数据库集成新增“在线预览”：输入密码（仅本次使用不保存）→ 读取表列表 → 点击表生成查询或执行只读 SQL → 表格展示前 100 行；拒绝写操作。
6. 系统设置站点名称用于登录页/侧栏品牌与浏览器标题（`/api/public/config`）；网关地址用于客户端注册下发的 WebSocket 地址；移除“关于”卡片。
7. 桌面客户端：
   - 与管理后台一致的绿色方形 Logo（侧栏、空态、登录页、窗口图标）；
   - **登录界面**（参考后台登录风格：渐变背景、居中白卡、验证码/密码登录、60 秒倒计时、网关地址可改、真实对接网关 `/api/mobile/auth/*`）；
   - 顶部主菜单 **核体 → 关于核体 / 系统设置 / 退出登录**；
   - 侧栏搜索框 75% + 新建按钮 25% 同行；任务名前显示状态图标并带细分隔线；头像文字居中；输入区去掉快捷键提示，`+` / 输入框 / 发送按钮统一 34dp 高度；
   - 修复真实 OpenCode 协议差异：支持 `message.part.delta` 流式增量、`session.status`、`permission.asked`，并去除乐观用户消息重复显示。
8. 演示数据增强：后台初始化 40+ 条任务、每条 4 轮以上对话及交付物；桌面演示模式内置 17 个任务与多轮历史；管理后台分页列表可滚动验证。
9. **真实 OpenCode 多轮闭环验证**：新增 `scripts/mock-llm.mjs`（本地 OpenAI 兼容 Mock 模型）与 `RealSidecarMultiRoundTest`：
   用户消息 → OpenCode 第 1 轮请求模型（返回工具调用 `bash`）→ OpenCode 执行本地工具 → 第 2 轮请求模型 → SSE `message.part.delta` 流式回传最终答复 → `session.status=idle`。
   截图：`docs/screenshots/desktop-real-opencode.png`（含工具折叠卡与流式最终回复）；登录/菜单截图：`desktop-login.png`、`desktop-menu.png`。
10. 新增截图：`docs/screenshots/db-online-preview.png`、`api-online-test.png` 及最新后台各页截图。


## 第四轮需求细化（已交付）

1. **运营通知按手机号发送**：管理后台“发送运营通知 → 指定用户”改为填写用户手机号（逗号/换行分隔），后端按手机号解析用户并发送；无匹配时返回错误提示。
2. **密钥真实保存并下发客户端**：
   - 模型 API Key、外部 API 认证配置、数据库访问密码均使用 AES-256-GCM 加密落库（`api_key_enc` / `auth_config_enc` / `password_enc`）；管理后台列表与详情只返回掩码。
   - 新增客户端同步接口 `GET /api/mobile/integrations`（需登录令牌），返回启用的模型预设、API 连接器、数据库模板及其解密后的密钥。
   - 桌面客户端登录后自动同步上述配置，密钥写入本地加密安全存储；模型配置、外部 API、数据库连接面板直接可用（实测同步：模型 10 个 / API 连接器 6 个 / 数据库模板 4 个）。
   - 数据库在线预览在未重新输入密码时可直接使用已保存密码。
3. **用户昵称 → 用户姓名**：管理后台用户管理、编辑弹窗、搜索框等统一改为“姓名”。
4. **组织架构**：新增 `org_node` 表与 `/api/admin/orgs/**` 接口；管理后台新增“组织架构”页面：组织树新增（根/子级）、编辑（改名/调整上级/排序）、删除（校验下级、成员自动转为未分配），右侧成员卡片可直接调整所属组织；用户编辑弹窗同步支持选择所属组织；初始数据自带默认组织树并分配用户。
5. **客户端任务栏状态样式**：任务名前改为圆角正方形色块（按状态着色，内含状态首字），下方显示中文状态名称（运行中/待处理/待审批/已完成/失败/已取消）。
6. **客户端按钮文字居中**：所有自绘按钮统一使用居中标签组件（上下左右居中、行高等于字号）。


## 第六轮需求细化（已交付）

1. **后台密钥统一下发，客户端只读使用**：模型 API Key、外部 API 认证配置、数据库密码在客户端界面不可见、不可修改，客户端移除新增/编辑/删除及密钥输入表单，仅保留“测试连接 / 在线测试 / 调用 / 设为默认 / 查询预览 / 查看表结构”等使用类操作；密钥仅存在于本机安全存储并由服务自动读取。
2. **后台交付物下载**：新增 `artifact_blob` 表保存交付物文件；启动时为种子任务生成真实可打开的 DOCX/XLSX/PPTX/CSV/MD/JSON 文件；设备端可通过 `POST /api/gateway/tasks/{id}/artifacts/upload` 上传真实交付物；后台任务详情交付物增加“下载”按钮（带鉴权的文件下载）。
3. **客户端交付物折叠抽屉**：聊天框顶部新增交付物抽屉，有交付物时默认展开；右侧图标可收起/展开（带展开收起动画与图标状态）；卡片支持在线查看弹窗（文本/Office 内容预览、图片显示）与下载（另存到本地）、复制路径、打开文件。
4. **客户端标签/按钮居中**：统一使用居中标签组件，覆盖按钮、状态徽标、提示标签等。
5. **小程序与客户端一致**：替换为同款绿色方形 Logo（任务页头部、抽屉、登录页、关于页、应用图标资源），任务页标题改为“核体”；补齐任务重命名、查看交付物操作与组件；修复样式分号并统一圆角、分隔线、按压反馈与加载动画。
6. **三端细节统一**：统一卡片圆角/分隔线颜色变量；按钮按压缩放与过渡反馈一致；列表加载更多使用旋转 loading；卡片进入动画、滚动条样式、过渡渲染统一处理。


## 第七轮需求细化（已交付）

1. **用户审计**：
   - 新增 `audit_event` 审计事件表与采集服务，覆盖：智能体客户端注册与使用、任务创建/完成/失败/取消、任务指令、上传文件、外部 API 调用、数据库与 SQL 指令、交付物生成、在线查看、下载、大模型调用及 Token 消耗（输入/输出/合计）。
   - 既有流程自动埋点：移动端创建任务/发送指令/停止任务、网关设备上报任务状态与交付物、后台下载交付物、后台数据库在线预览与 SQL 查询；新增客户端/设备通用审计上报接口 `POST /api/mobile/audit/events` 与 `POST /api/gateway/audit/events`。
   - 启动时生成 500+ 条演示审计事件，覆盖近 7 天各用户/任务/模型/API/DB/交付物行为。
   - 管理后台新增“用户审计”页面：时间范围选择（24 小时/7 天/30 天）、用户/智能体客户端/事件类别/关键词筛选；总览指标卡；**审计明细**（按时间倒序、分页）与**按用户统计**（客户端数、任务数、指令、上传文件、外部 API、数据库 SQL、交付物、查看/下载、模型调用、Token 消耗、模型列表），支持查看单用户审计详情抽屉（按任务归集指令、文件、API、SQL、交付物、查看/下载、模型 Token）。
   - 新增接口：`/api/admin/audit/meta`、`/overview`、`/details`、`/users`、`/users/{id}`。
2. **搜索条件与分页逐项校验**：
   - 修复管理后台智能体客户端“在线状态”筛选分页错误（改为数据库层过滤）；修复任务关键词搜索未覆盖智能体客户端/用户的问题；修复模型预设搜索不支持中文提供商名称的问题。
   - 新增 E2E 校验（90 项全部通过）：审计明细类别/关键词/分页/用户统计分页与关键词/单用户详情/客户端上报、客户端状态与分页、任务按客户端/用户手机号搜索与状态分页、用户按手机号/状态搜索、API/模型搜索、小程序任务列表分页与客户端过滤。
   - Playwright 逐项验证后台搜索与分页：审计页类别筛选/关键词/翻页/用户统计/详情抽屉，用户手机号搜索与翻页、客户端名称与状态筛选、任务按用户手机号搜索、模型中文名称搜索、API 名称搜索。
   - 客户端侧栏搜索（任务标题/交付物关键词）已实测可用；小程序新增静态校验脚本 `scripts/miniapp-check.mjs` 并全部通过（页面四件套、无 TabBar、JS 语法、API 方法、事件绑定、Logo、Loading、按压反馈、PRD 关键功能）。
