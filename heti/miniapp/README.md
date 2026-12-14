# 核体 HeTi 微信小程序（原生）

`/home/workspace/heti/miniapp` 是核体 HeTi 的微信小程序原生工程（非 uni-app）。产品定位为**智能体任务的移动操作入口**：查看任务、发送消息/指令、确认权限、创建任务、管理绑定的智能体客户端。

## 1. 导入微信开发者工具

1. 安装最新版[微信开发者工具](https://developers.weixin.qq.com/miniprogram/dev/devtools/download.html)。
2. 打开微信开发者工具，选择「导入项目」。
3. 目录选择：`/home/workspace/heti/miniapp`（即本目录）。
4. AppID：本工程默认使用 `touristappid`（体验/本地开发）。正式发布请替换为你的小程序 AppID。
5. 后端服务：本地启动 HeTi 网关（默认 `http://127.0.0.1:8080`，见仓库根 `README.md`）。
6. 开发阶段可在微信开发者工具中勾选「不校验合法域名、web-view（业务域名）、TLS 版本以及 HTTPS 证书」（仅本地调试）。

> 注意：小程序**不得直连电脑 OpenCode**。所有请求必须通过 HeTi 网关 API（`/api/mobile/**`）。

## 2. baseUrl 配置

配置文件：`config.js`

```js
const config = {
  baseUrl: 'http://127.0.0.1:8080',
  ...
};
```

- **开发者工具本地调试**：可保持 `http://127.0.0.1:8080`（需本机已启动后端）。
- **真机调试**：手机无法访问开发机的 `127.0.0.1`，必须改为开发机局域网 IP（如 `http://192.168.1.10:8080`）或公网 HTTPS 地址。
- **正式发布**：必须使用 HTTPS 公网域名，并在微信小程序后台「开发管理 -> 开发设置 -> 服务器域名」中配置 request 合法域名。
- 真机调试时还需确保手机与开发机在同一网络，且防火墙放行后端端口。

## 3. 已实现页面与接口对照

| 页面 | 路径 | 说明 | 主要接口 |
| --- | --- | --- | --- |
| 登录 | `pages/login/login` | 手机号+验证码登录（主）、手机号+密码登录；微信一键登录绑定手机号（首次需短信验证码） | `POST /api/mobile/auth/sms/send`、`POST /api/mobile/auth/login`、`POST /api/mobile/auth/bind-wechat` |
| 任务列表（首页） | `pages/index/index` | 任务列表（按更新时间倒序）、顶部客户端筛选 chip、下拉刷新、触底加载、左上角抽屉入口 | `GET /api/mobile/tasks`、`GET /api/mobile/devices`、`GET /api/mobile/auth/me`（间接） |
| 聊天/任务详情 | `pages/chat/chat` | 消息流、文本+简单 Markdown 渲染、交付物卡片、权限确认卡片（允许/拒绝）、快捷指令（继续/停止/查看状态）、发送消息、停止任务 | `GET /api/mobile/tasks/{id}`、`POST /api/mobile/tasks/{id}/messages`、`POST /api/mobile/tasks/{id}/stop` |
| 新建任务 | `pages/new-task/new-task` | 任务描述、选择智能体客户端（显示在线状态）、选择模型、提交 | `GET /api/mobile/devices`、`GET /api/mobile/models`、`POST /api/mobile/tasks` |
| 我的智能体客户端 | `pages/devices/devices` | 查看绑定客户端、在线状态、重命名 | `GET /api/mobile/devices`、`PUT /api/mobile/devices/{id}` |
| 通知设置 | `pages/notify/notify` | 按类型开关（完成/需确认/失败/客户端离线/运营） | `GET /api/mobile/notifications/settings`、`PUT /api/mobile/notifications/settings` |
| 账户与安全 | `pages/account/account` | 头像/昵称/脱敏手机号展示、退出登录、安全说明 | `GET /api/mobile/auth/me`（本地会话） |
| 关于 | `pages/about/about` | 版本号、OpenCode MIT 声明、隐私说明 | 无（本地展示） |

### 组件

| 组件 | 路径 | 说明 |
| --- | --- | --- |
| 抽屉菜单 | `components/drawer/` | 左侧滑出抽屉（无遮罩关闭），含头像/昵称/脱敏手机号、任务/新建/客户端/通知/账户/关于入口 |
| 交付物卡片 | `components/artifact-card/` | 文本类可预览/复制；文件类提示“在电脑端查看” |
| 状态徽标 | `components/status-badge/` | 任务/客户端状态统一颜色与文案 |

## 4. 产品/交互约束（已遵循）

- **无底部 TabBar**：`app.json` 不含 `tabBar` 配置。
- **全局导航**：左上角“...”按钮打开抽屉菜单，遮罩点击关闭。
- **首页 = 任务列表**：按更新时间倒序，支持下拉刷新、上拉加载更多、顶部智能体客户端筛选 chip。
- **聊天页**：支持文本 + 简单 Markdown（标题/加粗/行内代码/代码块/列表/引用）、交付物卡片、权限确认卡片（允许/拒绝）、快捷指令（继续/停止/查看状态）。
- **新建任务**：任务描述、选择智能体客户端（显示在线状态）、选择模型、提交。
- **登录**：仅手机号（验证码/密码），不提供邮箱登录；微信一键登录绑定手机号（首次绑定需短信验证码）。
- **抽屉菜单**：头像/昵称/脱敏手机号、智能体客户端、新建任务、通知设置、账户与安全、关于（版本号 + OpenCode MIT 声明）。
- **视觉**：微信式聊天（用户气泡右侧浅绿 `#95EC69`，助手左侧白卡），强调色 `#07C160`，页面背景 `#F5F5F5`，导航栏白底黑字。
- **安全区**：底部操作区适配 `env(safe-area-inset-bottom)`。

## 5. 请求与鉴权

- 所有请求封装在 `utils/api.js`（`wx.request` Promise 封装）。
- 需要登录的接口自动携带 `Authorization: Bearer <token>`。
- 遇到 `401` 自动清理本地会话并跳转登录页。
- Token/用户信息存储在本地 storage（`utils/auth.js`）。

## 6. 真机注意事项

- 将 `config.js` 中 `baseUrl` 改为手机可访问的地址（局域网 IP 或 HTTPS 公网域名）。
- 微信后台配置 request 合法域名（正式环境必须 HTTPS）。
- 本地开发后端若未配置真实短信通道，`/api/mobile/auth/sms/send` 在开发模式下可能返回 `devCode`，登录页会自动回填方便调试。
- 权限确认卡片的“允许/拒绝”会在本地更新状态，并向任务消息接口发送一条确认消息（`POST /api/mobile/tasks/{id}/messages`），具体权限执行以网关/客户端协议为准。
- 任务详情页使用轻量轮询（默认 4s）刷新消息；页面隐藏/卸载时停止轮询。
- 文件类交付物（非文本）小程序内不直接下载预览，提示“在电脑端查看”。

## 7. 目录结构

```text
miniapp/
  app.js / app.json / app.wxss / sitemap.json / project.config.json
  config.js
  pages/
    index/        # 任务列表（首页）
    chat/         # 任务详情/聊天
    new-task/     # 新建任务
    login/        # 登录
    devices/      # 我的智能体客户端
    notify/       # 通知设置
    account/      # 账户与安全
    about/        # 关于
  components/
    drawer/         # 左侧抽屉菜单
    artifact-card/  # 交付物卡片
    status-badge/   # 状态徽标
  utils/
    api.js        # 请求封装
    auth.js       # 会话/鉴权
    format.js     # 时间/状态格式化
```

## 8. 本地校验

```bash
# JS 语法检查
node --check app.js config.js
node --check utils/api.js utils/auth.js utils/format.js
node --check pages/index/index.js pages/chat/chat.js pages/new-task/new-task.js pages/login/login.js pages/devices/devices.js pages/notify/notify.js pages/account/account.js pages/about/about.js
node --check components/drawer/drawer.js components/artifact-card/artifact-card.js components/status-badge/status-badge.js

# 结构校验（每个页面四件套 + 无 tabBar）
node -e "const fs=require('fs'); const app=JSON.parse(fs.readFileSync('app.json','utf8')); if(app.tabBar) {console.error('tabBar found'); process.exit(1);} const missing=[]; for(const p of app.pages){ for(const ext of ['.js','.json','.wxml','.wxss']){ const f=p+ext; if(!fs.existsSync(f)) missing.push(f); } } if(missing.length){ console.error('missing', missing); process.exit(1);} console.log('pages ok', app.pages.length);"
```
