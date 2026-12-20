# 数据库初始化脚本

本目录存放核体 HeTi 的 PostgreSQL 初始化脚本。

## schema.sql

- 与 `heti/backend/src/main/resources/schema.sql` 保持一致。
- 全部使用 `CREATE TABLE IF NOT EXISTS` 与 `CREATE INDEX IF NOT EXISTS`，可重复执行。
- 包含账户与组织、设备与任务、通知与微信、知识与模型、集成与审计、系统与发布等领域共 22 张表。

## 使用方式

服务启动时会自动执行建表；如需手动初始化：

```bash
# 创建数据库（如尚未创建）
createdb -h 127.0.0.1 -U postgres heti

# 执行脚本
psql -h 127.0.0.1 -U postgres -d heti -f schema.sql
```

## 说明

- 时间字段统一使用 `BIGINT` 存储毫秒时间戳。
- 模型 API Key、外部 API 认证配置、数据库密码以加密文本存储。
- 脚本不包含删除语句；生产环境的结构变更请配合备份与迁移工具执行。
