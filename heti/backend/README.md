# 核体 HeTi 运营后台 + 移动网关（Ktor）

单可执行 JAR：内置 REST API、智能体客户端 WebSocket 网关、微信消息服务、Vue3 管理后台静态资源。
前端构建产物由 Gradle 自动同步进 JAR，`java -jar` 启动即提供完整后台。

## 构建

```bash
export JAVA_HOME=/opt/tools/amazon-corretto-21.0.13.1.2-linux-x64
cd ../admin-ui && npm ci && npm run build
cd ../backend && ./gradlew shadowJar
java -jar build/libs/heti-admin.jar            # 默认 http://127.0.0.1:8080/admin/
```

默认管理员：`admin / admin123`（首次启动写入演示数据，生产环境请立即改密）。
开发与生产统一使用 PostgreSQL（已移除 H2 驱动）：默认连接 `jdbc:postgresql://192.168.0.14:5432/Heti-Agent`，账号 `postgres` / `tockdata888`。首次启动自动执行 `schema.sql` 建表并写入演示数据。

## 环境变量

| 变量 | 默认 | 说明 |
| --- | --- | --- |
| `HETI_PORT` | `8080` | HTTP/WS 端口 |
| `HETI_PROFILE` | `pg` | 仅用于日志/健康检查标识，数据库始终为 PostgreSQL |
| `HETI_DB_URL` | `jdbc:postgresql://192.168.0.14:5432/Heti-Agent` | PostgreSQL JDBC URL（仅接受 `jdbc:postgresql:`） |
| `HETI_DB_USER` / `HETI_DB_PASSWORD` | `postgres` / `tockdata888` | 数据库账号（建议用环境变量/Secret 管理） |
| `HETI_JWT_SECRET` | 开发默认值 | **生产必须覆盖**（≥32 字节随机串） |
| `HETI_JWT_HOURS` | `72` | 令牌有效期 |
| `HETI_SMS_PROVIDER` | `mock` | `mock` 固定验证码 123456；`aliyun` 走阿里云 |
| `HETI_ALIYUN_SMS_*` | 空 | 阿里云短信 KeyId/Secret/Sign/Template |
| `HETI_WX_*` | 空 | 小程序/服务号 AppID、Secret、Token、模板 |

后台“系统设置/微信配置”中的值优先于环境变量；密钥字段在接口中只返回掩码。

## 数据库

开发与生产使用同一套 PostgreSQL 结构，首次启动执行 `src/main/resources/schema.sql`
（与 `contracts/schema.sql` 对应）。若目标库尚不存在，先建库：

```sql
CREATE DATABASE "Heti-Agent" WITH ENCODING 'UTF8';
```

## 已验证

`scripts/e2e.mjs` 覆盖 27 项：管理员登录、统计、用户/智能体客户端/任务/模型/数据库模板、
短信验证码登录、客户端注册、WebSocket 长连接、任务下发、消息/交付物上报、
任务完成通知、离线指令排队。结果 27/27 通过（详见 `docs/ACCEPTANCE.md`）。

## 客户端网关协议

注册：`POST /api/gateway/devices/register`（用户 Bearer Token）返回一次性 `deviceToken`。

连接：`ws://host/ws/device?deviceId=...&token=...`

服务端 → 智能体客户端：

```json
{"type":"command","command":{"action":"task.create|task.message|task.stop","taskId":"...","prompt":"..."}}
```

智能体客户端 → 服务端：

```json
{"type":"heartbeat"}
{"type":"task.status","taskId":"...","status":"Running|WaitingApproval|Completed|Failed|Cancelled"}
{"type":"message","taskId":"...","role":"assistant","content":"..."}
{"type":"artifacts","taskId":"...","artifacts":[{"name":"报告.docx","type":"OfficeDocument","summary":"..."}]}
{"type":"permission","taskId":"...","title":"写入数据库","detail":"UPDATE orders ..."}
```

离线时指令进入 `device_command` 队列（24 小时过期），客户端上线后自动补发。

## 安全约束

- 后台 JWT 与移动端 JWT 分离（`typ` 声明校验）；
- 客户端令牌只存 SHA-256 哈希，注册时一次性下发；
- 数据库连接模板不存储密码；审计仅保留截断/脱敏后的 SQL；
- 服务号推送内容不含文件内容、API Key、数据库密码等敏感信息。

## 已知限制

- 阿里云短信/微信接口在未配置真实凭证时降级为开发模式（不实际外发）；
- 管理端不存储会话明文（仅任务元数据、消息摘要，符合需求）；
- 任务停止为“下发 + 本地标记 Cancelled”，最终状态以客户端回报为准。
