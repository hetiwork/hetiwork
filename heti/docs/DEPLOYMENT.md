# 核体 HeTi 安装部署手册

本手册覆盖：运营后台/网关（单 JAR）、PostgreSQL、短信与微信配置、微信小程序、
桌面客户端三平台打包与麒麟专项。所有安装包自包含运行时，终端用户无需安装
JDK/Node/Bun/Python/Office/数据库客户端。

---

## 一、运营后台 + 移动网关

### 1. 环境

- Linux x86_64/arm64（麒麟 V10、OpenEuler、Ubuntu 20.04+ 均可）
- JDK 21（仅服务器需要；可用 jlink 生成私有运行时）
- PostgreSQL 14+
- 已构建 `heti-admin.jar`（内含 Vue 管理后台）

### 2. 数据库

```sql
CREATE DATABASE "Heti-Agent" WITH ENCODING 'UTF8' TEMPLATE template0;
CREATE USER heti WITH PASSWORD '<强密码>';
GRANT ALL PRIVILEGES ON DATABASE "Heti-Agent" TO heti;
```

开发环境与生产环境统一使用 PostgreSQL（后台已移除 H2 依赖，`HETI_DB_URL` 非
`jdbc:postgresql:` 时启动会直接报错）。表结构由首次启动自动执行（`schema.sql`），
也可手工执行 `contracts/schema.sql`。

### 3. 启动

```bash
export HETI_PORT=8080
export HETI_DB_URL="jdbc:postgresql://192.168.0.14:5432/Heti-Agent"
export HETI_DB_USER=postgres
export HETI_DB_PASSWORD='tockdata888'
export HETI_JWT_SECRET="$(openssl rand -hex 32)"
java -Xms256m -Xmx1g -jar heti-admin.jar
```

访问 `http://<服务器>:8080/admin/`，默认 `admin / admin123`，**登录后立即改密**。
健康检查：`GET /healthz`。

### 4. systemd

```ini
# /etc/systemd/system/heti-admin.service
[Unit]
Description=HeTi Admin & Gateway
After=network-online.target postgresql.service

[Service]
Type=simple
User=heti
WorkingDirectory=/opt/heti
EnvironmentFile=/opt/heti/.env
ExecStart=/opt/heti/jre/bin/java -Xms256m -Xmx1g -jar /opt/heti/heti-admin.jar
Restart=on-failure
RestartSec=3
LimitNOFILE=65535

[Install]
WantedBy=multi-user.target
```

```bash
systemctl daemon-reload && systemctl enable --now heti-admin
```

### 5. Nginx 反向代理（HTTPS + WebSocket）

```nginx
server {
    listen 443 ssl http2;
    server_name heti.example.com;
    ssl_certificate     /etc/ssl/heti/fullchain.pem;
    ssl_certificate_key /etc/ssl/heti/privkey.pem;

    location / {
        proxy_pass http://127.0.0.1:8080;
        proxy_http_version 1.1;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
        proxy_read_timeout 120s;
    }
}
```

微信要求 HTTPS 合法域名；小程序后台需登记 `request 合法域名` 与 `socket 合法域名`。

### 6. 短信（阿里云）

后台“系统设置 → 短信通道”选择 `aliyun`，填写 AccessKey ID/Secret、签名、模板 Code；
或在 `.env` 设置 `HETI_ALIYUN_SMS_*`。未配置时自动进入开发模式（验证码固定 `123456`，
接口返回 `devCode`，仅供联调，**生产禁止使用**）。

### 7. 微信服务号（仅通知）

1. 服务号后台 → 开发 → 基本配置：记录 AppID/AppSecret，设置服务器 URL
   `https://heti.example.com/wechat/mp`、Token（与后台一致）。
2. 添加模板消息（任务完成/需要审批/任务失败），把模板 ID 填入后台“通知管理 → 微信服务号配置”。
3. 自定义菜单“进入核体”关联小程序首页。
4. 小程序内“通知设置”按类型开关；推送内容不含文件内容/密钥/数据库密码。

### 8. 微信小程序

1. 微信开发者工具导入 `miniapp/`，AppID 换成正式小程序 AppID。
2. 修改 `miniapp/config.js` 的 `baseUrl` 为公网 HTTPS 网关地址。
3. 后端配置 `wechat.miniProgramAppId/Secret`；绑定流程：`wx.login` → `/api/mobile/auth/bind-wechat`。
4. 首次绑定需手机号 + 短信验证码；之后微信一键登录。
5. 上传体验版 → 真机验收（登录、任务列表、聊天、新建任务、智能体客户端、通知、关于）。

---

## 二、桌面客户端

### 1. 构建

```bash
export JAVA_HOME=/opt/tools/amazon-corretto-21.0.13.1.2-linux-x64
cd desktop
./gradlew :composeApp:createDistributable
# 产物: composeApp/build/compose/binaries/main/app/HeTi/
```

目标平台安装包（x86_64 三种已在仓库构建产出）：

| 平台 | 命令 | 产物 / 实测 |
| --- | --- | --- |
| Windows x64/arm64 | `packageMsi`（在 Windows 执行） | MSI（需在 Windows 构建） |
| macOS arm64 | `packageDmg`（在 macOS 执行） | DMG（需在 macOS 构建） |
| 麒麟 x86_64 | `packageDeb` / `packageRpm` / `build-appimage.sh` | `heti_1.0.0_amd64.deb` 174MB、`heti-1.0.0-1.x86_64.rpm` 178MB、`HeTi-1.0.0-x86_64.AppImage` 185MB |
| 麒麟 arm64 | 同命令在 arm64 主机执行 | 需在飞腾/鲲鹏或 QEMU 构建 |

> 兼容性说明：为兼容麒麟 V10（glibc 2.28），Compose Multiplatform 固定为 1.7.3
> （Skiko 仅依赖 glibc ≥ 2.17）。升级 Compose 前请确认 Skiko 的 glibc 需求，
> 否则会出现 `libm.so.6: version GLIBC_2.29 not found`。

jlink 模块已包含 `java.sql`（JDBC 必需）、`java.desktop`、`java.net.http`、
`jdk.crypto.ec`、`jdk.unsupported`。SQLite/Skia 原生库由 Compose 按架构携带。

### 2. OpenCode sidecar

仓库已内置 OpenCode v1.19.6（MIT）二进制并打包进安装包，首次启动自动释放到
`~/.heti/bin/opencode`；数据目录隔离在 `~/.heti/opencode-home`。

需要重新获取时：

```bash
scripts/fetch-opencode.sh            # 下载/校验多平台 OpenCode v1.19.6 到 desktop/opencode-runtimes/（all 或指定平台）
cd desktop && ./gradlew :composeApp:createDistributable
```

启动参数与安全约束见 `composeApp/src/desktopMain/resources/sidecar/README.md`。

### 3. 麒麟 Linux 专项

- 确认：`uname -m`、`ldd --version`、`echo $XDG_SESSION_TYPE`。
- Wayland 优先 `GDK_BACKEND=x11`；托盘在 UKUI 上可能需 `libappindicator`。
- 使用 `packaging/linux/start.sh`（glibc 检查、字体回退）与 `heti.desktop`。
- AppImage 建议在 Ubuntu 20.04/Debian 11 基础镜像构建以保证 glibc 向前兼容。
- arm64 必须在飞腾/鲲鹏或 QEMU 环境重新构建并验收（本仓库未在 arm64 实机验证）。
- Oracle/SQL Server JDBC 在 arm64 的兼容性需按驱动版本单独确认（PostgreSQL/MySQL/SQLite 为纯 Java）。

### 4. 首次启动

1. 手机号验证码/密码登录（无邮箱入口）。
2. 自动注册智能体客户端并建立网关长连接（心跳 30 秒）。
3. 本地初始化 SQLite/配置目录 `~/.heti`。
4. 设置页配置模型 API Key、外部 API、数据库连接（密码仅进安全存储）。

---

## 三、验收命令

```bash
# 后台 E2E（27 项）
BASE=http://127.0.0.1:8080 node scripts/e2e.mjs

# 桌面编译与单测
cd desktop && ./gradlew :composeApp:compileKotlinDesktop :composeApp:desktopTest

# 管理前端构建
cd admin-ui && npm run build

# 品牌资源校验
cd brand && node verify.mjs
```

完整验收记录与已知限制见 `docs/ACCEPTANCE.md`。
