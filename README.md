# 核体 HeTi

**企业内部自主可控的智能体平台**

核体（HeTi）是面向企业提供的开源智能体工作台，由 **桌面客户端、微信小程序、微信服务号通知、移动网关与运营管理后台** 组成。平台以“本地优先”的 Agent 运行时为核心：任务在员工电脑上真实执行、数据在本地留存，同时通过网关与企业后台完成多端同步、权限治理与全链路审计，帮助企业以更低成本、更高安全性把大模型接入日常业务。

- **开源协议**：MIT（免费面向企业使用）
- **当前版本**：桌面客户端 v2.0.0 / 平台 v1.0.0
- **开发者**：杭州核界科技有限公司
- **在线体验**：管理后台 <https://open.aisense.plus/>（管理员账号 `heti` / 密码 `12345678`）
- **开源仓库**：[Gitee](https://gitee.com/hetiwork/hetiwork.git) · [GitHub](https://github.com/hetiwork/hetiwork)

---

## 目录

- [一、产品名称](#一产品名称)
- [二、品牌定位](#二品牌定位)
- [三、功能介绍](#三功能介绍)
- [四、界面与模块](#四界面与模块)
  - [4.1 管理后台](#41-管理后台)
  - [4.2 桌面客户端](#42-桌面客户端)
  - [4.3 微信小程序与服务号](#43-微信小程序与服务号)
- [五、技术架构](#五技术架构)
- [六、安装说明](#六安装说明)
- [七、依赖组件](#七依赖组件)
- [八、依赖开发环境](#八依赖开发环境)
- [九、构建打包](#九构建打包)
- [十、数据库脚本](#十数据库脚本)
- [十一、开源与许可](#十一开源与许可)
- [十二、实施服务](#十二实施服务)
- [十三、联系我们](#十三联系我们)

---

## 一、产品名称

**核体 - HeTi**（简称“核体”）。核体寓意“核心业务 + 智能体”，HeTi 为产品英文名。

产品由四个部分组成：

| 组成 | 说明 |
| --- | --- |
| 核体桌面客户端 | 员工侧智能体工作台，本地执行任务、对话与交付物生成，支持 macOS / Windows / Ubuntu / 麒麟 Linux |
| 核体管理后台 | 企业侧运营与治理平台，覆盖组织与用户、管理员与模块授权、客户端、任务、通知、文档、模型、集成、审计、版本与系统设置 |
| 核体移动网关 | 连接桌面客户端、小程序与后台的统一服务，负责任务同步、设备长连接、指令路由与消息推送 |
| 核体微信小程序 / 服务号 | 移动端随时查看任务进展、继续对话、接收任务完成通知，服务号模板消息可直达任务页 |

## 二、品牌定位

> **企业内部自主可控的智能体平台。**

核体的品牌定位围绕四个关键词展开：

- **企业级**：不是个人玩具，而是面向组织的人员、设备、任务、知识与审计治理体系，可私有化部署在企业内网。
- **自主可控**：智能体运行时、任务数据、模型密钥与业务数据均在企业可控范围内；模型可接入公有云 API，也可对接本地大模型服务。
- **本地优先**：任务在员工电脑本地执行，聊天记录与交付物本地留存，再通过网关同步到企业后台与移动端，避免“一切上云”。
- **多端协同**：桌面客户端负责“深度执行”，管理后台负责“统一治理”，小程序与服务号负责“随时触达”，三端共享同一套任务与交付物。

核体基于 [OpenCode](https://opencode.ai)（MIT License）构建，以 sidecar 形式集成其本地智能体服务端，不修改 OpenCode 核心逻辑；品牌、界面与业务代码归核体 HeTi 项目所有。产品以 MIT 协议开源，面向企业免费提供。

## 三、功能介绍

### 3.1 智能体任务工作台

- 与智能体进行多轮对话，支持流式回复、Markdown、代码块复制、工具调用折叠卡与权限确认。
- 支持文件选择、图片/文件直接粘贴，随消息发送并暂存到本地工作区，供智能体工具按路径读取。
- 自动生成并沉淀交付物（Word、Excel、PDF、Markdown、PNG 等），支持在线预览、下载与删除。
- 支持循环任务（每天/每周 + 执行时间），客户端在线时到点自动执行，结果写回原会话。

### 3.2 本地优先与多端同步

- 桌面客户端内置 OpenCode 运行时，任务在本机执行；任务状态持久化到本地，重启不丢失。
- 登录/启动时自动从服务器回填历史任务与消息，并与小程序、管理后台保持一致。
- 任务、消息、状态与交付物通过移动网关自动同步到企业后台；后台与小程序可下发新建任务、继续对话、停止任务等指令。
- 同一账号可在多台设备登录，后台统一查看设备在线状态与任务分布。

### 3.3 企业知识文档

- 管理后台上传 Word / Excel / PowerPoint / PDF 等文档，自动转换为 Markdown。
- 按标题切片、生成摘要与标签，发布后供智能体检索与问答。
- 支持文档分类、版本管理、搜索与状态控制（草稿 / 已发布）。
- 文档可归属到具体组织节点并按组织隔离：上级组织可使用下级组织与公共文档，兄弟组织之间互不可见。

### 3.4 模型统一接入

- 内置 OpenAI、Anthropic、Google 等国际厂商预设，以及 DeepSeek、通义千问、Kimi、智谱 GLM、百度千帆文心、字节豆包、腾讯混元、讯飞星火、MiniMax、阶跃星辰、百川智能、零一万物、硅基流动、商汤日日新等国内常用厂商与接入地址。
- 管理后台统一维护 Base URL、默认模型与 API Key，密钥 AES-256-GCM 加密落库、界面仅显示掩码。
- 客户端登录后自动同步模型预设，无需逐台配置；支持模型测试与默认模型切换。

### 3.5 外部 API 与业务系统集成

- 管理后台维护外部 API 连接器，支持 `none` / `bearer` / `apiKey` / `basic` / `oauth2` 等认证方式。
- 可配置端点清单并在线测试，智能体可在对话中调用企业现有业务系统接口。
- 认证配置加密存储，通过登录令牌按需下发给客户端，客户端只读使用。
- 连接器可归属到组织节点，仅该节点及其下级组织的管理员可维护；用户端按用户所属组织子树可见。

### 3.6 数据库集成与数据治理

- 管理后台维护数据库连接模板，支持 PostgreSQL、MySQL、SQL Server、Oracle、SQLite 等类型。
- 客户端可查看数据库结构、执行只读查询；写操作需预览确认，降低误操作风险。
- SQL 执行与数据访问写入审计，支持按用户、设备、连接与时间范围追溯。
- 后台在线预览目前以 PostgreSQL 为主，更多数据库类型可在客户端连接中测试与查询。
- 数据库模板同样按组织节点归属与隔离：公共模板全站可用，仅超级管理员可维护。

### 3.7 全链路用户审计

- 覆盖客户端、任务、指令、文件上传、外部 API、数据库与 SQL、交付物生成/查看/下载、大模型调用与 Token 用量。
- 提供时间范围总览、审计明细、按用户统计与单用户按任务详情。
- 审计事件统一落库，满足企业内控与合规追溯需求。

### 3.8 通知与微信生态

- 任务完成、失败、待审批时写入站内通知，并按用户开关推送微信服务号模板消息。
- 模板消息携带小程序跳转路径，点击直达对应任务页。
- 小程序支持微信静默登录、手机号绑定、服务号 → 小程序免登录。
- 桌面客户端支持微信扫码登录：首次扫码需绑定手机号，之后按 unionid / 手机号与小程序、服务号统一账号。
- 后端提供绑定人数查询与测试消息接口，便于企业按需扩展管理端入口。

### 3.9 版本升级与客户端管理

- 管理后台维护各平台客户端版本、下载地址与版本说明，支持启用/停用。
- 覆盖 macOS、Windows、Ubuntu、麒麟 Linux 多平台安装包。
- 客户端“关于”中检查升级；后台可查看客户端注册、在线状态并启停设备。

### 3.10 组织架构与分级权限

- **组织架构内含用户管理**：左侧组织树展示部门结构与各节点直属成员数、管理员数；点击节点后右侧显示该节点成员，并可开启「包含下级组织」查看整棵子树成员。成员列表保留手机号、昵称、状态、所属组织、设备数、任务数、注册时间与最后登录时间，支持编辑昵称、调整组织归属、启用/停用账号。原独立「用户管理」菜单已并入本模块，旧地址自动跳转到组织架构。
- **管理员管理**：支持管理员账号的创建、编辑、删除、启用/停用，密码不少于 8 位、用户名唯一；可为其分配可管理的组织节点与可操作的后台模块。超管账号带「超级管理员」标识且不可删除，管理员账号的增删改仅超级管理员可执行。
- **组织范围向下继承**：勾选组织节点后自动覆盖该节点的全部下级节点，因此「上级组织管理员」天然可管理下级组织的成员与资源；未分配组织的管理员看不到任何组织专属数据。
- **模块权限**：平台概览、组织架构、管理员管理、智能体客户端、任务管理、通知管理、文档中心、模型预设、API 集成、数据库集成、版本升级、用户审计、系统设置共 13 个模块可逐个授权。登录后菜单与路由按授权模块渲染，越权接口返回 403；未分配任何模块的管理员仅可访问平台概览。
- **资源按组织隔离（管理端）**：文档中心、API 集成、数据库集成的每条资源都带所属组织；管理员只能维护自己组织范围（含全部下级）内的资源，公共资源全站可用、仅超级管理员可维护。
- **资源按组织隔离（用户端）**：客户端与小程序按登录用户所属组织（自身节点 + 全部下级）取用文档、API 与数据库资源，**只向下不向上**：下级用户看不到上级组织专属资源，同级组织之间互相隔离，未归属组织的用户仅可使用公共资源。
- **超级管理员保底**：服务启动时若库中不存在超级管理员，自动将最早创建的管理员账号设为超级管理员，避免出现无人可管的锁定状态。

### 3.11 安全与权限

- 管理后台与移动端均使用 JWT 鉴权，支持密码登录、短信验证码登录与密码重置。
- 管理后台采用「超级管理员 + 组织范围 + 模块权限」三层授权：超级管理员不受组织与模块限制，普通管理员仅能操作被分配的组织节点与已授权模块。
- 模型 API Key、外部 API 认证配置、数据库密码加密落库，管理端仅返回掩码。
- 桌面端密钥存入系统安全存储（macOS Keychain / Windows Credential Manager）。
- OpenCode sidecar 仅监听 `127.0.0.1`，随机密码；本机能力 MCP 服务使用随机端口 + 令牌鉴权。

## 四、界面与模块

> 以下截图来自核体演示环境，数据均为演示数据。

### 4.1 管理后台

管理后台地址为 `https://open.aisense.plus/`（私有化部署环境为 `http://<服务器地址>:18080/admin/`），包含 13 个功能模块，覆盖企业智能体运营的完整闭环。其中组织架构已整合原用户管理，并新增管理员管理与按组织隔离的资源模块。

管理员使用账号 + 密码登录；登录后按所属组织范围与已授权模块渲染菜单，未授权模块不出现在导航中。

<img src="screen/admin/14-登录页.png" alt="管理后台登录页" width="100%">

#### 平台概览

平台运行总览：用户总数、智能体客户端数、在线客户端、任务总数、运行中任务、通知总数、API 连接器与数据库模板数量；同时展示近 7 日任务趋势、客户端平台分布、任务状态分布与最近任务。

<img src="screen/admin/01-平台概览.png" alt="平台概览" width="100%">

#### 组织架构（含用户管理）

以组织树维护企业部门结构，支持新增根组织/子组织、编辑与删除，节点上显示直属成员数与管理员数；点击组织节点后，右侧展示该节点成员列表，并可开启「包含下级组织」查看整棵子树的成员。

成员列表完整承接原「用户管理」的全部字段与操作：手机号、昵称、状态、所属组织、设备数、任务数、注册时间与最后登录时间，支持编辑昵称、调整组织归属、启用/停用账号。原独立「用户管理」菜单已并入本模块，旧地址自动跳转至此。

<img src="screen/admin/02-组织架构.png" alt="组织架构（含用户管理）" width="100%">

#### 管理员管理

管理后台管理员账号：创建、编辑、删除、启用/停用，并为其分配可管理的组织节点与可操作的后台模块。

- **组织范围**：以组织树多选分配，勾选节点自动覆盖其全部下级节点，实现「上级组织管理员管理下级组织」。
- **模块权限**：从平台概览、组织架构、管理员管理、智能体客户端、任务管理、通知管理、文档中心、模型预设、API 集成、数据库集成、版本升级、用户审计、系统设置共 13 个模块中勾选；未授权模块不出现在菜单中，接口同步拦截。
- **权限边界**：超级管理员可见全部组织与模块；管理员账号的增删改仅超级管理员可执行；密码至少 8 位，禁止删除或禁用最后一个超级管理员，也不允许管理员禁用自己。

<img src="screen/admin/03-管理员管理.png" alt="管理员管理" width="100%">

#### 智能体客户端

查看全部已注册桌面客户端：所属用户、设备名称、平台、版本、在线状态与最后在线时间；支持启用/停用与删除设备，实时反映客户端通过 WebSocket 上报的在线状态。

<img src="screen/admin/04-智能体客户端.png" alt="智能体客户端" width="100%">

#### 任务管理

集中查看所有用户任务：按状态、用户、客户端筛选，查看任务详情、消息记录与交付物；支持停止运行中的任务、下载交付物，掌握企业内智能体任务执行情况。

<img src="screen/admin/05-任务管理.png" alt="任务管理" width="100%">

#### 通知管理

维护站内通知与服务号推送记录：查看通知列表、接收人、类型与状态；支持按用户发送运营通知，结合任务完成/失败/待审批事件自动触达。

<img src="screen/admin/06-通知管理.png" alt="通知管理" width="100%">

#### 文档中心

企业知识库：上传 Word/Excel/PPT/PDF 后自动转 Markdown，按标题切片并生成摘要；支持标签、分类、版本、搜索与发布状态管理，发布后的文档供智能体检索问答。

<img src="screen/admin/07-文档中心.png" alt="文档中心" width="100%">

#### 模型预设

统一维护大模型接入：厂商、名称、Base URL、默认模型与 API Key；覆盖主流国际与国内模型厂商，支持新增/编辑/删除、启用/停用与密钥掩码展示，客户端登录后自动同步。

<img src="screen/admin/08-模型预设.png" alt="模型预设" width="100%">

#### API 集成

配置企业外部业务系统 API：连接名称、Base URL、认证方式（none/bearer/apiKey/basic/oauth2）、认证参数与端点清单；支持在线测试，供智能体在任务中调用。

<img src="screen/admin/09-API集成.png" alt="API 集成" width="100%">

#### 数据库集成

维护业务数据库连接模板：数据库类型、地址、端口、库名、账号与只读策略；支持在线预览表结构与只读 SQL 查询，密码加密存储，访问行为进入审计。

<img src="screen/admin/10-数据库集成.png" alt="数据库集成" width="100%">

#### 版本升级

维护多平台客户端版本：按 macOS、Windows、Ubuntu、麒麟 Linux 分类管理版本号、下载地址与版本说明；支持启用/停用，客户端“关于”中可检查并升级。

<img src="screen/admin/11-版本升级.png" alt="版本升级" width="100%">

#### 用户审计

全链路审计中心：按时间范围查看总览、审计明细与用户统计；覆盖登录、任务、指令、外部 API、数据库 SQL、交付物与模型调用，记录 Token 用量、耗时与执行结果。

<img src="screen/admin/12-用户审计.png" alt="用户审计" width="100%">

#### 系统设置

配置平台基础参数：站点名称、网关地址、短信通道（Mock / 阿里云）、微信生态配置（小程序、服务号、微信开放平台网站应用、扫码登录开关与回调地址、任务完成/审批/失败模板消息 ID），以及管理员密码修改。

<img src="screen/admin/13-系统设置.png" alt="系统设置" width="100%">

### 4.2 桌面客户端

桌面客户端采用微信电脑端风格界面，左侧任务栏 + 右侧聊天区，支持浅色/深色主题，覆盖 macOS、Windows、Ubuntu、麒麟 Linux。

**任务工作台**：任务列表、搜索、新建任务、模型切换、交付物抽屉、流式对话、工具调用卡片与附件输入；任务在本机真实执行，完成后自动同步到后台与小程序。

<img src="screen/client/01-任务工作台.png" alt="客户端任务工作台" width="100%">

**折叠任务栏**：任务栏可折叠为窄栏，保留新建、任务状态与展开入口，适合专注对话或小屏使用。

<img src="screen/client/02-折叠任务栏.png" alt="客户端折叠任务栏" width="100%">

**登录页**：支持手机号验证码、密码与微信扫码登录，提供忘记密码重置；未登录也可配置服务器地址，适配私有化部署环境。

<img src="screen/client/03-登录页.png" alt="客户端登录页（验证码 / 密码 / 微信扫码）" width="100%">

客户端核心能力：

- **真实智能体运行时**：内置 OpenCode v1.19.6 sidecar（MIT），仅监听回环地址，随机密码，登录后自动写入后台模型预设。
- **微信扫码登录**：支持微信扫一扫登录；首次扫码需绑定手机号，之后与小程序、服务号按 unionid / 手机号统一账号。
- **消息操作**：聊天消息支持右键“引用到输入框”和“删除消息”，便于追问上下文与清理会话。
- **默认专业交付**：生成 Word / Excel 等交付物时，内置标题层级、段落、表格、页眉页脚与统一配色规范；即使用户未明确要求排版，也按默认标准执行。
- **本地优先数据**：任务与消息保存在本地，任务状态持久化；登录/启动时从服务器回填历史任务，多端一致。
- **企业能力工具**：通过本机 MCP 服务提供数据库查询、外部 API 调用、文档解析、图片 OCR、Word/Excel 生成、PNG 生成等能力。
- **安全存储**：模型密钥、API 认证与数据库凭据存入系统安全存储，界面只读。
- **多平台安装包**：macOS（Apple Silicon / Intel）、Windows（x64 / arm64）、Ubuntu、麒麟 Linux（x64 / arm64）。

客户端下载入口：[核体官网](https://heti.work)（按平台选择 macOS / Windows / Ubuntu / 麒麟 Linux 安装包）。

### 4.3 微信小程序与服务号

微信小程序「核体」面向移动场景，支持任务查看、继续对话、交付物预览、设备与通知设置，并通过微信登录与企业账号绑定。

**任务列表**：按更新时间倒序展示任务，支持按客户端筛选（全部 / 指定客户端）、下拉刷新、上拉加载更多；任务卡片展示状态、消息摘要、客户端、模型与相对时间。

<img src="screen/miniapp/01-任务列表.png" alt="小程序任务列表" width="280">

小程序核心能力：

- **任务与对话**：查看任务详情、继续对话、查看交付物、重命名任务与快捷指令。
- **微信登录**：启动时 `wx.login` 静默登录，按小程序 openid / unionid 命中绑定直接签发 token；首次使用引导手机号 + 短信验证码绑定。
- **服务号直达**：任务完成/失败/待审批的服务号模板消息可跳转小程序任务页，已绑定用户免登录。
- **移动管理**：设备列表、通知开关、账户安全与关于页面；自定义导航栏与品牌视觉统一。
- **消息触达**：站内通知 + 微信服务号模板消息双通道，重要任务进展及时提醒。

微信服务号「核体」承担模板消息通知与账号绑定入口；小程序与服务号需绑定在同一微信开放平台账号下，unionid 才能用于跨端免登录。

## 五、技术架构

```
┌──────────────────────────── 桌面客户端（heti/client） ────────────────────────────┐
│  Vue 3 + Vite WebView                  Rust 核心（Tauri 2）                        │
│  ├ 登录 / 任务栏 / 聊天 / 设置          ├ OpenCode sidecar 管理（127.0.0.1，随机密码） │
│  ├ 交付物预览 / 附件 / 循环任务          ├ 移动网关客户端（HTTP + WebSocket 心跳）     │
│  └ 深浅色主题 / 微信电脑端风格 UI        ├ 系统安全存储（Keychain / Credential Manager）│
│                                        ├ 本地任务库（SQLite）                        │
│                                        └ 本机能力 MCP（文档 / 数据库 / API / OCR）    │
└───────────────────────────────────┬───────────────────────────────────────────────┘
                                    │ HTTPS + WSS（任务 / 消息 / 交付物同步）
┌───────────────────────────────────▼───────────────────────────────────────────────┐
│                    运营后台 + 移动网关 + 微信服务（heti/backend）                    │
│  Ktor 3.2（JVM 17，单可执行 JAR）                                                   │
│  ├ /api/admin/*      管理后台 API（JWT）                                            │
│  ├ /api/mobile/*     小程序 / 移动端 API（JWT）                                     │
│  ├ /ws/device        客户端长连接、指令路由、离线队列                                │
│  ├ /wechat/*         服务号网页授权、事件接收、模板消息                              │
│  └ 内置管理后台静态资源（heti-admin.jar 直接提供 /admin/）                           │
└───────────────┬───────────────────────────────────────────────┬───────────────────┘
                │                                               │
      ┌─────────▼──────────┐                          ┌─────────▼──────────┐
      │ PostgreSQL 14+      │                          │ 微信小程序 / 服务号  │
      │ 业务库 + 审计 + 文档 │                          │ 任务查看 / 通知 / 登录│
      └────────────────────┘                          └────────────────────┘
```

**仓库结构**

| 目录 | 内容 |
| --- | --- |
| `heti/backend/` | 运营管理后台 + 移动网关 + 微信服务（Kotlin + Ktor，单 JAR） |
| `heti/admin-ui/` | 管理后台前端（Vue 3 + Element Plus + ECharts） |
| `heti/client/` | 桌面客户端（Tauri 2 + Vue 3 + Rust + OpenCode sidecar） |
| `heti/miniapp/` | 原生微信小程序 |
| `heti/scripts/` | E2E、小程序校验、Mock 模型、sidecar 脚本 |
| `sql/` | 数据库初始化脚本 |
| `screen/` | 产品截图（管理后台 / 客户端 / 小程序） |
| `web/` | 纯 HTML 静态官网 |

**数据与同步模型**

- 桌面客户端为**本地优先**：任务与聊天记录保存在本机 OpenCode 数据目录，执行在本机完成。
- 客户端通过 `POST /api/gateway/tasks/sync`、`/tasks/{id}/messages/sync`、`/tasks/{id}/artifacts/upload` 上报任务、消息与交付物；失败自动重试。
- 登录/启动时通过 `GET /api/mobile/tasks` 拉取服务器已有任务与历史消息，合并展示，保证多端一致。
- 小程序与后台读取服务器快照；后台/小程序下发的任务指令经 WebSocket 路由到在线客户端执行。

## 六、安装说明

### 6.1 快速启动（开发环境）

```bash
# 1. 准备数据库（PostgreSQL 14+）
createdb -h 127.0.0.1 -U postgres heti

# 2. 构建管理后台前端
cd heti/admin-ui
npm install
npm run build

# 3. 构建并启动后端（默认端口 18080）
cd ../backend
export HETI_DB_URL='jdbc:postgresql://127.0.0.1:5432/heti'
export HETI_DB_USER='postgres'
export HETI_DB_PASSWORD='请替换为你的数据库密码'
export HETI_JWT_SECRET="$(openssl rand -hex 32)"
./gradlew shadowJar
java -jar build/libs/heti-admin.jar
```

启动后访问：

- 管理后台：<http://127.0.0.1:18080/admin/>
- 健康检查：<http://127.0.0.1:18080/healthz>

> 全新数据库首次启动会自动建表并写入演示数据。本地默认管理员为 `admin / admin123`；在线体验环境管理员为 `heti / 12345678`。短信通道默认 Mock，验证码固定为 `123456`；种子演示用户如 `13800138000 / 123456`。

### 6.2 桌面客户端

```bash
cd heti/client
npm install
npm run tauri:dev      # 开发运行（自动安装 OpenCode sidecar）
# 或
npm run tauri:build    # 构建安装包
```

- 首次启动会按当前主机架构从 `client/opencode-runtimes/` 安装 OpenCode 到 `~/.heti/bin/opencode`（Windows 为 `opencode.exe`）。
- 默认网关地址可在客户端登录页“配置 → 服务器地址”或“设置 → 账户”中修改。
- 使用前需在管理后台“模型预设”中配置至少一个可用模型（Base URL、默认模型、API Key；本地 Ollama 可留空 Key）。

### 6.3 微信小程序

1. 使用微信开发者工具导入 `heti/miniapp/`。
2. 修改 `heti/miniapp/config.js` 中的 `baseUrl` 为可访问的网关地址（本地联调可用 `http://<本机IP>:18080/`）。
3. 正式环境需在微信公众平台配置合法 HTTPS 域名、小程序 AppID/Secret 与服务号参数，并在管理后台“系统设置”中填写。
4. 小程序 AppID 见 `heti/miniapp/project.config.json`，上线前请替换为企业自己的 AppID。

### 6.4 常用环境变量

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `HETI_PORT` | `18080` | 后端服务端口 |
| `HETI_PROFILE` | `pg` | 数据库类型（统一使用 PostgreSQL） |
| `HETI_DB_URL` | 开发环境默认值 | JDBC 连接串，部署时必须覆盖 |
| `HETI_DB_USER` | `postgres` | 数据库用户名 |
| `HETI_DB_PASSWORD` | 开发环境默认值 | 数据库密码，部署时必须覆盖 |
| `HETI_JWT_SECRET` | 开发默认值 | JWT 签名密钥，生产环境必须更换 |
| `HETI_JWT_HOURS` | `72` | 登录令牌有效期（小时） |
| `HETI_SMS_PROVIDER` | `mock` | `mock` / `aliyun` |
| `HETI_ALIYUN_SMS_KEY_ID` | 空 | 阿里云短信 AccessKey ID |
| `HETI_ALIYUN_SMS_KEY_SECRET` | 空 | 阿里云短信 AccessKey Secret |
| `HETI_ALIYUN_SMS_SIGN` | 空 | 短信签名 |
| `HETI_ALIYUN_SMS_TEMPLATE` | 空 | 短信模板 Code |
| `HETI_WX_MINI_APPID` | 空 | 小程序 AppID |
| `HETI_WX_MINI_SECRET` | 空 | 小程序 Secret |
| `HETI_WX_SERVICE_APPID` | 空 | 服务号 AppID |
| `HETI_WX_SERVICE_SECRET` | 空 | 服务号 Secret |
| `HETI_WX_SERVICE_TOKEN` | `heti` | 服务号服务器 Token |
| `HETI_WX_OPEN_APPID` | 空 | 微信开放平台网站应用 AppID（扫码登录） |
| `HETI_WX_OPEN_SECRET` | 空 | 微信开放平台网站应用 Secret（扫码登录） |
| `HETI_STATIC_DIR` | 空 | 可选的外部静态资源目录 |

### 6.5 生产部署建议

- 使用 systemd / supervisor 托管 `heti-admin.jar`，通过 Nginx 反向代理并启用 HTTPS。
- 必须修改 `HETI_JWT_SECRET`、数据库密码与默认管理员密码；建议关闭 Mock 短信，接入阿里云短信。
- 定期备份 PostgreSQL；如需公网访问，仅暴露网关端口，管理后台建议加 IP 白名单或 VPN。
- 微信服务号网页授权、模板消息跳转与客户端扫码登录均需要公网 HTTPS 地址，请将网关地址配置为公网可访问域名，并在微信开放平台配置网站应用授权回调域。

## 七、依赖组件

### 7.1 服务端

| 组件 | 版本 | 许可证 | 用途 |
| --- | --- | --- | --- |
| Kotlin / kotlinx.coroutines / kotlinx.serialization | 2.2.10 / 1.10.2 / 1.9.0 | Apache-2.0 | 语言与基础库 |
| Ktor | 3.2.0 | Apache-2.0 | HTTP / WebSocket / SSE 服务端 |
| HikariCP | 6.2.1 | Apache-2.0 | JDBC 连接池 |
| PostgreSQL JDBC Driver | 42.7.5 | BSD-2-Clause | PostgreSQL 驱动 |
| MySQL Connector/J | 9.1.0 | GPL-2.0 with FOSS Exception | MySQL 驱动 |
| Apache POI | 5.3.0 | Apache-2.0 | DOCX / XLSX / PPTX 读写 |
| Apache PDFBox | 2.0.32 | Apache-2.0 | PDF 处理 |
| java-jwt (Auth0) | 4.5.0 | MIT | JWT 签发与校验 |
| jBCrypt | 0.4 | ISC | 密码哈希 |
| Logback | 1.5.18 | EPL-1.0 / LGPL-2.1 | 日志 |

### 7.2 管理后台前端

| 组件 | 版本 | 许可证 |
| --- | --- | --- |
| Vue 3 / Vue Router / Pinia | 3.5.13 / 4.5.0 / 2.3.1 | MIT |
| Element Plus | 2.9.4 | MIT |
| ECharts | 5.6.0 | Apache-2.0 |
| Axios | 1.7.9 | MIT |
| Vite | 6.1.0 | MIT |
| TypeScript / vue-tsc | 5.7.3 / 2.2.2 | Apache-2.0 / MIT |

### 7.3 桌面客户端

| 组件 | 版本 | 许可证 | 用途 |
| --- | --- | --- | --- |
| Tauri | 2.x | MIT / Apache-2.0 | 桌面应用框架 |
| Vue 3 / Pinia | 3.5.13 / 2.3.1 | MIT | 前端界面 |
| OpenCode | 1.19.6 | MIT | 本地智能体服务端（sidecar） |
| Rust crates | — | MIT / Apache-2.0 | reqwest、tokio、sqlx、keyring、axum、calamine、pdf-extract、docx-rs、rust_xlsxwriter、image、zip 等 |
| docx-preview / pdfjs-dist / xlsx | 0.4.1 / 4.10.38 / 0.18.5 | MIT / Apache-2.0 | 交付物预览与表格解析 |

### 7.4 小程序与基础设施

| 组件 | 说明 |
| --- | --- |
| 微信小程序原生框架 | WXML / WXSS / JavaScript，基础库 3.5.7 |
| 微信服务号 | 网页授权、模板消息、事件接收 |
| 微信开放平台 | 网站应用扫码登录，按 unionid 统一客户端、小程序与服务号账号 |
| PostgreSQL | 14+，业务数据、审计、文档与配置存储 |
| tesseract（可选） | 本地图片 OCR，需安装 `chi_sim` 简体中文语言包 |

完整第三方声明见 [`heti/THIRD_PARTY_NOTICES.md`](heti/THIRD_PARTY_NOTICES.md)。

## 八、依赖开发环境

| 工具 | 版本要求 | 用途 |
| --- | --- | --- |
| JDK | 17 及以上（推荐 21） | 后端构建与运行 |
| Node.js / npm | Node 20+ | 管理后台与客户端前端 |
| Rust | stable（rustup） | 桌面客户端 |
| Gradle | 使用仓库自带 Wrapper | 后端构建，无需全局安装 |
| PostgreSQL | 14+ | 业务数据库 |
| 微信开发者工具 | Stable | 小程序调试与上传 |
| Tauri 2 系统依赖 | 见下方 | 桌面客户端构建 |
| tesseract + chi_sim | 可选 | 图片 OCR 能力 |

**Tauri 2 平台依赖**

- macOS：Xcode Command Line Tools。
- Windows：Microsoft Visual Studio Build Tools（C++ 桌面开发）+ WebView2 Runtime。
- Ubuntu / 麒麟 / openEuler：`webkit2gtk-4.1`、`libappindicator3`、`librsvg2`、`patchelf`、`build-essential`、`libssl-dev` 等（以 [Tauri 官方文档](https://tauri.app/start/prerequisites/) 为准）。
- Linux 打包 `.deb` / `.rpm` 需在对应发行版或兼容环境中执行；麒麟 arm64 建议在 arm64 主机或 QEMU 环境构建验证。

## 九、构建打包

### 9.1 管理后台前端

```bash
cd heti/admin-ui
npm install
npm run build        # vue-tsc --noEmit && vite build
```

产物位于 `heti/admin-ui/dist/`。后端 Gradle 构建时会自动将其同步进 `heti-admin.jar` 的 `static/` 目录，无需单独部署前端。

### 9.2 后端单 JAR

```bash
cd heti/backend
./gradlew shadowJar
# 产物：build/libs/heti-admin.jar
java -jar build/libs/heti-admin.jar
```

`heti-admin.jar` 内置管理后台静态资源，可直接作为生产服务运行；默认提供 `/admin/`、`/api/admin/*`、`/api/mobile/*`、`/ws/device`、`/wechat/*`。

### 9.3 桌面客户端

```bash
cd heti/client
npm install
npm run tauri:build
```

产物位于 `heti/client/src-tauri/target/release/bundle/`：

| 平台 | 典型产物 |
| --- | --- |
| macOS | `.dmg` / `.app`（Apple Silicon、Intel） |
| Windows | `.msi` / `.exe`（x64、arm64） |
| Ubuntu | `.deb` / `.rpm` / `.AppImage` |
| 麒麟 Linux | `.deb` / `.rpm`（x64、arm64） |

构建前 `scripts/stage-sidecar.sh` 会按当前主机 triple 安装 OpenCode sidecar；跨平台安装包需在对应系统或 CI 矩阵中构建。

### 9.4 微信小程序

- 使用微信开发者工具导入 `heti/miniapp/`，配置 AppID 与服务器域名后上传体验版/正式版。
- 上线前修改 `config.js` 的 `baseUrl` 为企业正式网关地址（HTTPS）。
- 服务号模板消息需在微信公众平台配置模板 ID，并填入管理后台“系统设置”。

### 9.5 开发验证

```bash
# 管理后台类型检查与构建
cd heti/admin-ui && npx vue-tsc --noEmit && npx vite build

# 桌面客户端前端检查
cd heti/client && npx vue-tsc --noEmit && npx vite build

# 小程序静态校验
node heti/scripts/miniapp-check.mjs

# 后端 E2E（建议使用全新数据库）
BASE=http://127.0.0.1:18080 node heti/scripts/e2e.mjs
```

### 9.6 产品官网静态站

`web/` 为纯 HTML / CSS / JavaScript 静态官网，无需构建步骤，可直接部署到任意静态服务器或对象存储：

```bash
cd web
python3 -m http.server 8080
# 打开 http://127.0.0.1:8080/
```

## 十、数据库脚本

数据库初始化脚本位于 [`sql/schema.sql`](sql/schema.sql)，与后端 `heti/backend/src/main/resources/schema.sql` 保持一致，全部使用 `CREATE TABLE IF NOT EXISTS`，可重复执行。

```bash
# 方式一：服务启动时自动建表（推荐）
java -jar heti-admin.jar

# 方式二：手动初始化
psql -h 127.0.0.1 -U postgres -d heti -f sql/schema.sql
```

脚本包含 24 张表，按领域划分：

| 领域 | 表 |
| --- | --- |
| 账户与组织 | `admin_user`、`admin_org`、`admin_module`、`app_user`、`org_node`、`sms_code` |
| 设备与任务 | `device`、`task`、`message`、`device_command`、`artifact_blob` |
| 通知与微信 | `notification`、`wechat_binding`、`wechat_login_session` |
| 知识与模型 | `doc`、`doc_version`、`doc_section`、`model_preset` |
| 集成与审计 | `api_connector`、`db_template`、`db_audit`、`audit_event` |
| 系统与发布 | `system_setting`、`app_release` |

说明：

- 时间字段统一使用 `BIGINT` 存储毫秒时间戳，便于跨数据库迁移。
- 模型 API Key、外部 API 认证配置、数据库密码以加密文本存储，接口仅返回掩码。
- 脚本不包含任何删除语句；生产环境请通过备份与迁移工具管理结构变更。
- 全新数据库首次启动时，后端会自动建表并写入演示数据；演示数据仅用于体验，生产环境可在系统设置中调整。

## 十一、开源与许可

核体 HeTi 以 **MIT License** 开源，面向企业免费使用，允许修改、分发与商业使用。

- 开源仓库（Gitee）：<https://gitee.com/hetiwork/hetiwork.git>
- 开源仓库（GitHub）：<https://github.com/hetiwork/hetiwork.git>
- 许可证：[`heti/LICENSE`](heti/LICENSE)
- 第三方组件声明：[`heti/THIRD_PARTY_NOTICES.md`](heti/THIRD_PARTY_NOTICES.md)

核体基于 OpenCode（MIT License）构建，以未修改的 sidecar 形式集成其服务端产物；OpenCode 版权归原项目作者所有。分发客户端安装包时请随附 `LICENSE` 与 `THIRD_PARTY_NOTICES.md`。

## 十二、实施服务

除开源产品外，杭州核界科技有限公司面向企业提供以下实施与定制服务：

- **本地大模型部署**：在企业内网/私有云部署开源大模型与推理服务，完成模型选型、显存评估、性能调优与高可用配置。
- **本地文档库构建**：梳理企业制度、工艺、合同、客服等知识资产，完成文档清洗、切片、向量化与检索问答调优。
- **业务数据库治理与接入**：梳理业务库表结构，配置只读访问、数据脱敏、SQL 审计与自然语言查询能力。
- **外部业务系统 API 接口接入**：对接 ERP、CRM、OA、MES 等系统，配置认证、端点与调用策略，让智能体安全调用企业现有能力。
- **政企大客户定制实施**：面向政府与大型企业提供私有化部署、组织权限、审计合规、界面品牌定制、专属模型与现场实施落地服务。

如需方案咨询或实施支持，欢迎通过下方联系方式与我们沟通。

## 十三、联系我们

| 项目 | 信息 |
| --- | --- |
| 开发者 | 杭州核界科技有限公司 |
| 产品官网 | <https://heti.work> |
| 联系邮箱 | <hetiwork@163.com> |
| 联系电话 / 微信 | 13018907093 |
| 产品体验 | 管理后台 <https://open.aisense.plus/>（管理员 `heti` / `12345678`） |
| 微信服务号 | 核体 |
| 微信小程序 | 核体 |
| 开源仓库（Gitee） | <https://gitee.com/hetiwork/hetiwork.git> |
| 开源仓库（GitHub） | <https://github.com/hetiwork/hetiwork.git> |

**客户端下载**：前往 [核体官网](https://heti.work) 获取 macOS、Windows、Ubuntu、麒麟 Linux 安装包。

---

<p align="center">核体 - HeTi · 企业内部自主可控的智能体平台</p>
<p align="center">© 2026 杭州核界科技有限公司 · MIT License</p>
