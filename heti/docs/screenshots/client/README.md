# 桌面客户端截图（第十一轮）

| 文件 | 说明 |
| --- | --- |
| login-verification.png | 登录页（验证码登录）：无服务器修改入口与 OpenCode 页脚，副标题“企业级智能体工作台”，顶部“配置”菜单可在未登录时配置服务器地址 |
| login-password.png | 登录页（密码登录）：支持密码登录与“忘记密码 / 首次设置密码” |
| server-config-dialog.png | 未登录时通过顶部菜单“配置 → 服务器地址…”打开的服务器配置对话框（仅服务器地址，其它配置项不可见） |
| about-dialog.png | “核体 → 关于核体”对话框（标题与文字统一左对齐，含“核体 HeTi v1.0.0 · 基于 OpenCode（MIT License）构建”） |
| settings-server.png | 登录后 设置 → 账户：服务器地址配置、真实登录账号与在线状态、同步摘要 |
| main-conversation.png | 新版主界面：左上角姓名与在线状态垂直居中；右上角“已完成 / 默认模型 / 工具”按钮和开关居中对齐；聊天信息流保持在最底显示 |
| chat-history-scroll.png | 聊天信息流上滑查看历史消息，右下角出现“↓ 回到底部”按钮，点击后回到最新消息底部 |
| model-dropdown.png | 右上角模型下拉列表统一来自后台同步的模型预设（仅展示已配置可用密钥/本机模型的预设，不再出现 OpenCode 内置模型） |
| multiline-input.png | 输入框多行上限 10 行并显示上下滚动条（粘贴 16 行时仅显示最后 10 行，右侧出现滚动条） |
| deepseek-chat.png | 真实 DeepSeek Flash APIKey 对话：任务 Completed、model=deepseek-flash，消息已同步后台 |
| deepseek-db.png | DeepSeek 调用数据库 MCP 工具：查询运营管理库（只读）`SELECT COUNT(*) FROM task`，返回 task_count |
| deepseek-api.png | DeepSeek 调用外部 API MCP 工具：调用“运营网关健康检查 API”`GET /healthz`，返回 HTTP 200 / heti-admin / 在线设备数 |
| deepseek-upload-doc.png | 客户端文件选择器上传 Markdown 文档，DeepSeek 准确读取项目代号、预算、交付日期与负责人 |
| deepseek-upload-image.png | 客户端上传 PNG 图片，DeepSeek 识别出 HETI-IMG-9527、红色圆形、蓝色正方形与白色背景 |
| deepseek-artifact.png | DeepSeek 调用本地能力 MCP 生成《DeepSeek交付测试.docx》，抽屉展示并可在线查看/下载，后台交付物同步可下载 |
