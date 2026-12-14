# 第三方组件与许可证声明

核体 HeTi 基于 OpenCode 构建。OpenCode 采用 MIT License，其版权归原项目作者所有。
本仓库不修改 OpenCode 核心逻辑，仅以 sidecar 形式集成其服务端产物。

## 运行时 / 构建依赖

| 组件 | 许可证 | 用途 |
| --- | --- | --- |
| OpenCode | MIT | 本地智能体服务端（sidecar） |
| Kotlin / kotlinx.coroutines / kotlinx.serialization | Apache-2.0 | 语言与基础库 |
| Compose Multiplatform | Apache-2.0 | 桌面 UI |
| Ktor | Apache-2.0 | HTTP/SSE/WebSocket 客户端与服务端 |
| SQLDelight | Apache-2.0 | 本地缓存 schema |
| Apache POI | Apache-2.0 | DOCX/XLSX/PPTX 读写 |
| HikariCP | Apache-2.0 | JDBC 连接池 |
| PostgreSQL JDBC Driver | BSD-2-Clause | PostgreSQL 驱动 |
| MySQL Connector/J | GPL-2.0 with FOSS Exception | MySQL 驱动 |
| Microsoft JDBC Driver for SQL Server | MIT | SQL Server 驱动 |
| Oracle JDBC (ojdbc11) | Oracle Free Use Terms and Conditions | Oracle 驱动 |
| SQLite JDBC | Apache-2.0 | SQLite 驱动 |
| java-jwt (Auth0) | MIT | JWT 签发与校验 |
| jBCrypt | ISC | 密码哈希 |
| Vue 3 / Vue Router / Pinia | MIT | 管理后台前端 |
| Element Plus | MIT | 管理后台组件库 |
| ECharts | Apache-2.0 | 图表 |
| Vite | MIT | 前端构建 |
| Noto Sans CJK | SIL Open Font License 1.1 | 中文回退字体 |

## 分发要求

1. 桌面客户端“关于”页、小程序抽屉“关于”、管理后台页脚均展示
   “基于 OpenCode（MIT License）构建”。
2. 分发安装包时随附本文件与 OpenCode 原始 LICENSE。
3. 品牌 Logo、界面设计、业务代码版权归核体 HeTi 项目所有（MIT，见 LICENSE）。
