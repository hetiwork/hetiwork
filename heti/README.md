# 核体 HeTi

基于 OpenCode（MIT）的智能体桌面与移动产品完整工程。本仓库按 `HeTi.md` 需求实现，
包含桌面客户端、微信小程序、微信服务号通知、移动网关、运营管理后台、品牌 Logo 与部署文档。

## 交付物

| 目录 | 内容 | 验证状态 |
| --- | --- | --- |
| `backend/` | 运营后台 + 移动网关 + 微信服务（Ktor，单可执行 JAR，内置前端） | E2E 27/27 通过 |
| `admin-ui/` | 运营后台前端（Vue3 + Vite + TS + Element Plus + ECharts） | 构建通过 + 13 项浏览器验收通过 |
| `desktop/` | 桌面客户端（Kotlin 2.2 + Compose Multiplatform 1.7.3，三平台） | 12 项测试通过；deb/rpm/AppImage 已产出 |
| `miniapp/` | 原生微信小程序（无 TabBar，抽屉导航） | 结构/语法/绑定静态校验通过 |
| `brand/` | Logo（Canvas 源 + SVG + PNG/ICO 全尺寸） | 25 项自动校验通过 |
| `contracts/` | OpenAPI 契约、PostgreSQL DDL、设计令牌 | 基准文档 |
| `scripts/e2e.mjs` | 端到端冒烟测试（登录/智能体客户端/WS/任务/通知/离线队列/在线测试） | 31 项通过 |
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
