# HeTi Admin UI（运营管理后台前端）

核体 HeTi 运营管理后台前端，基于 Vue 3.5 + Vite 6 + TypeScript + Pinia + Vue Router 4 + Element Plus + ECharts 5。

## 技术栈

- Vue 3.5（Composition API + `<script setup>`）
- Vite 6
- TypeScript
- Pinia
- Vue Router 4（`createWebHistory('/admin/')`）
- Element Plus（中文语言包）
- ECharts 5
- axios

## 开发 / 构建

```bash
# 安装依赖
npm install

# 本地开发（默认 http://127.0.0.1:5173/admin/）
npm run dev

# 类型检查 + 生产构建（输出 dist/）
npm run build

# 本地预览构建产物
npm run preview
```

### 代理与部署约定

- Vite `base` 固定为 `'/admin/'`，路由 `base` 同为 `/admin/`，构建产物资源路径均带 `/admin/` 前缀（可直接被后端 JAR 内嵌静态托管）。
- 开发服务器代理：
  - `/api` -> `http://127.0.0.1:8080`
  - `/wechat` -> `http://127.0.0.1:8080`
- 生产环境由后端 Ktor 同源提供 API，前端以相对路径 `/api/...` 调用。

## 页面清单

| 路由 | 页面 | 说明 |
| --- | --- | --- |
| `/login` | 登录 | 品牌展示 + 用户名/密码登录（演示账号 `admin/admin123`），调用登录接口并保存 JWT |
| `/dashboard` | 仪表盘 | 概览统计卡片（8 指标）+ 近 7 日任务趋势折线图 + 设备平台饼图 + 任务状态环形图 + 最近 5 条任务表 |
| `/users` | 用户管理 | 分页列表、关键词/状态筛选、编辑昵称与启停 |
| `/devices` | 智能体客户端 | 分页列表（名称/平台/版本/在线状态/最后在线/启用）、改名、启停、删除 |
| `/tasks` | 任务管理 | 分页列表 + 关键词/状态筛选；详情抽屉（消息流/交付物/状态时间线）；下发停止指令 |
| `/notifications` | 通知管理 | 通知记录分页；发送运营通知弹窗（标题/内容/范围）；微信服务号配置（密钥掩码，留空不修改） |
| `/models` | 模型预设 | 预设列表 + 新增/编辑/删除；提供商下拉；API Key 写入提交、读取掩码 |
| `/api-integrations` | API 集成 | 连接器 CRUD；认证方式 none/bearer/apiKey/basic/oauth2；endpoints JSON 文本域校验 |
| `/db-integrations` | 数据库集成 | 数据库模板 CRUD（postgresql/mysql/sqlserver/oracle/sqlite，只读默认开）；下方数据库操作审计分页表 |
| `/settings` | 系统设置 | 站点名称/网关地址/短信通道（mock/aliyun）与阿里云参数（掩码保存）；管理员修改密码 |

## API 对应关系（按 `contracts/openapi.yaml`）

| 页面/模块 | 方法 | 路径 |
| --- | --- | --- |
| 登录 | POST | `/api/admin/auth/login` |
| 当前管理员 | GET | `/api/admin/auth/me` |
| 修改密码（顶部栏/设置页） | POST | `/api/admin/auth/password` |
| 仪表盘概览 | GET | `/api/admin/stats/overview` |
| 仪表盘最近任务 | GET | `/api/admin/tasks?page=1&size=5` |
| 用户列表 | GET | `/api/admin/users` |
| 用户详情 | GET | `/api/admin/users/{id}` |
| 用户编辑（昵称/状态） | PUT | `/api/admin/users/{id}` |
| 设备列表 | GET | `/api/admin/devices` |
| 设备改名/启停 | PUT | `/api/admin/devices/{id}` |
| 设备删除 | DELETE | `/api/admin/devices/{id}` |
| 任务列表 | GET | `/api/admin/tasks` |
| 任务详情 | GET | `/api/admin/tasks/{id}` |
| 停止任务 | POST | `/api/admin/tasks/{id}/stop` |
| 通知列表 | GET | `/api/admin/notifications` |
| 发送运营通知 | POST | `/api/admin/notifications` |
| 微信配置读取 | GET | `/api/admin/settings/wechat` |
| 微信配置保存 | PUT | `/api/admin/settings/wechat` |
| 模型预设列表 | GET | `/api/admin/model-presets` |
| 模型预设新增 | POST | `/api/admin/model-presets` |
| 模型预设编辑 | PUT | `/api/admin/model-presets/{id}` |
| 模型预设删除 | DELETE | `/api/admin/model-presets/{id}` |
| API 连接器列表 | GET | `/api/admin/api-connectors` |
| API 连接器新增 | POST | `/api/admin/api-connectors` |
| API 连接器编辑 | PUT | `/api/admin/api-connectors/{id}` |
| API 连接器删除 | DELETE | `/api/admin/api-connectors/{id}` |
| 数据库模板列表 | GET | `/api/admin/db-templates` |
| 数据库模板新增 | POST | `/api/admin/db-templates` |
| 数据库模板编辑 | PUT | `/api/admin/db-templates/{id}` |
| 数据库模板删除 | DELETE | `/api/admin/db-templates/{id}` |
| 数据库审计列表 | GET | `/api/admin/db-audits` |
| 系统设置读取 | GET | `/api/admin/settings` |
| 系统设置保存 | PUT | `/api/admin/settings` |

## 鉴权与请求约定

- 登录成功后将 `token` 与管理员信息存入 `localStorage`（`heti_admin_token` / `heti_admin_user`）。
- axios 请求拦截器统一附加 `Authorization: Bearer <token>`。
- 响应拦截器统一处理错误提示；遇到 `401` 时清理本地凭据并跳转 `/login`。
- 列表接口统一做了分页结构归一化（兼容 `{items,total,page,size}` 与 `{records,total}` / 数组返回）。

## 目录结构

```text
admin-ui/
  index.html
  vite.config.ts
  package.json
  src/
    api/          # axios 封装与按契约组织的 API
    components/   # 品牌标识、状态标签等通用组件
    layouts/      # 后台主布局（侧栏/顶栏/页脚）
    router/       # 路由与登录守卫
    stores/       # Pinia（鉴权）
    styles/       # 全局样式与设计令牌
    utils/        # 日期格式化等工具
    views/        # 页面
```

## 备注

- UI 令牌遵循 `contracts/design-tokens.md`：品牌绿 `#07C160`、中性灰白底、圆角 10px、系统字体栈。
- 页面文案为中文；日期统一格式化为 `YYYY-MM-DD HH:mm`。
- 不引入外部图片/CDN 字体资源（favicon 为本地 SVG）。
