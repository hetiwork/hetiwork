# 核体 HeTi

项目总览、产品截图、安装部署与构建说明请见根目录 [README.md](../README.md)。

| 目录 | 内容 |
| --- | --- |
| `backend/` | 运营管理后台 + 移动网关 + 微信服务（Kotlin + Ktor，单 JAR） |
| `admin-ui/` | 管理后台前端（Vue 3 + Element Plus + ECharts） |
| `client/` | 桌面客户端（Tauri 2 + Vue 3 + Rust + OpenCode sidecar） |
| `miniapp/` | 原生微信小程序 |
| `scripts/` | E2E、小程序校验、Mock 模型与 sidecar 脚本 |

数据库脚本位于根目录 [`sql/schema.sql`](../sql/schema.sql)，产品官网源码位于根目录 [`web/`](../web/)。
