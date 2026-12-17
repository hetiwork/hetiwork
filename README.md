# 核体 HeTi

企业级智能体工作台：桌面客户端（Tauri 2 + OpenCode）+ 移动网关/运营后台（Ktor）+ 微信小程序 + 微信服务号通知。

详细功能、部署与验证说明见 [`heti/README.md`](heti/README.md)；完整需求方案与 Tauri 迁移路线见 [`HeTi.md`](HeTi.md)。

## 最新开发内容（2026-12-17）

### 1. 客户端与服务器数据一致性
- 桌面端此前是“只推不拉”：任务/消息保存在本地 OpenCode，服务器仅接收快照，导致桌面端与小程序/后台的任务列表、聊天记录不一致。
- 现在登录/启动时自动从 `GET /api/mobile/tasks` 拉取服务器已有任务（最新 30 个未导入任务）及历史消息，在本地创建会话并合并展示；续聊时自动带上历史上下文。
- 每次启动重新同步模型预设并刷新界面；任务状态持久化到 `~/.heti/task-status.json`；同步失败自动重试（最多 5 次）。

### 2. 微信服务号模板消息
- 任务完成 / 失败 / 待审批时写入站内通知，并按用户通知开关推送服务号模板消息。
- 模板消息携带 `miniprogram` 跳转，点击直接打开小程序对应任务页。
- 新增服务号网页授权绑定页 `GET /wechat/oauth`：OAuth 获取服务号 openid/unionid，unionid 命中直接绑定，否则手机号 + 短信验证码绑定；`wechat_binding` 新增 `mp_openid`。
- 管理端 `GET /api/admin/settings/wechat` 返回绑定入口与已绑定人数，`POST /api/admin/settings/wechat/test` 支持测试发送。

### 3. 小程序微信登录与服务号 → 小程序免登录
- 小程序启动 `wx.login` 静默登录：先按小程序 openid、再按 unionid 查找绑定，命中直接签发 token，无需手机号/验证码。
- 从服务号模板消息进入小程序时保留目标页参数，静默登录后直达任务页；首次使用返回 `bind_required` 引导手机号绑定；主动退出后不再自动登录。
- 账户页展示微信通知绑定状态，可复制服务号绑定链接。

### 4. 其他
- 桌面端循环任务支持“每天/每周 + 执行时间”，客户端在线时到点自动执行。
- 附件支持粘贴/选择，待发送区显示图片缩略图与文件卡片，随消息发送并暂存本地。
- 小程序自定义导航栏（菜单 + 居中 Logo/标题），登录页 Logo 统一为品牌 mark。
- 修复退出登录后事件循环反复提示“AI 引擎事件流中断”的问题（单例循环 + 静默退避）。

## 仓库结构

| 目录 | 内容 |
| --- | --- |
| `heti/backend/` | 运营管理后台 + 移动网关 + 微信服务（Ktor，单 JAR） |
| `heti/admin-ui/` | 管理后台前端（Vue3 + Element Plus + ECharts） |
| `heti/client/` | 桌面客户端（Tauri 2 + Vue3 + OpenCode sidecar 六平台） |
| `heti/miniapp/` | 原生微信小程序 |
| `heti/contracts/` | OpenAPI 契约、PostgreSQL DDL、设计令牌 |
| `heti/scripts/` | E2E、小程序校验、Mock 模型、sidecar 脚本 |

## 验证状态

- 后端 `shadowJar` 构建通过；全新数据库 E2E **108/108**。
- 微信绑定接口实测：首次 `bind_required` → 手机号绑定 → 同 openid 免手机号登录；服务号 H5 绑定（短信、幂等、`mp_openid` 写入）通过。
- 任务完成状态同步实测写入 `task_done` 站内通知。
- 桌面端 `vue-tsc` 零错误、`cargo check` 通过。
- 小程序静态校验 **37/37**。

## 快速开始

```bash
# 后端（默认 PostgreSQL 192.168.0.14:5432/Heti-Agent，Mock 验证码 123456）
cd heti/backend && ./gradlew shadowJar && HETI_PORT=18080 java -jar build/libs/heti-admin.jar

# 桌面客户端
cd heti/client && npm install && bash scripts/stage-sidecar.sh && npx tauri dev

# 小程序：微信开发者工具导入 heti/miniapp，修改 config.js 的 baseUrl
```
