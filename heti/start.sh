#!/usr/bin/env bash
# =============================================================================
#
# 用法：
#   ./start.sh start     后台启动（nohup，日志落 logs/console.out）
#   ./start.sh stop      优雅停止（SIGTERM，超时后 SIGKILL）
#   ./start.sh restart   重启
#   ./start.sh status    查看进程与端口状态
#   ./start.sh logs      跟踪控制台日志
#   ./start.sh run       前台运行（调试 / 交给 systemd 托管时使用）
#
# 环境变量：
#   启动参数与业务配置从同目录 server.env 读取（可参考 server.env.example）
#   export HETI_DB_URL='jdbc:postgresql://127.0.0.1:5432/heti'
#   export HETI_DB_USER='postgres'
#   export HETI_DB_PASSWORD='请替换为你的数据库密码'
#   export HETI_JWT_SECRET="$(openssl rand -hex 32)"
# =============================================================================
set -uo pipefail

APP_NAME="heti-admin"
APP_HOME="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$APP_HOME" || { echo "无法进入目录 $APP_HOME"; exit 1; }

ENV_FILE="${ENV_FILE:-$APP_HOME/server.env}"
JAR_PATH="${JAR_PATH:-$APP_HOME/heti-admin.jar}"
RUN_DIR="$APP_HOME/run"
PID_FILE="$RUN_DIR/$APP_NAME.pid"
LOG_DIR="$APP_HOME/logs"
CONSOLE_LOG="$LOG_DIR/console.out"
APP_LOG="$LOG_DIR/server.log"
JAVA_OPTS="${JAVA_OPTS:--Xms256m -Xmx1024m -XX:+UseG1GC -Dfile.encoding=UTF-8 -Duser.timezone=Asia/Shanghai}"
START_WAIT="${START_WAIT:-20}"
STOP_WAIT="${STOP_WAIT:-30}"

mkdir -p "$RUN_DIR" "$LOG_DIR"

# ---------------------------------------------------------------------------
# 基础函数
# ---------------------------------------------------------------------------
log() { echo "[$(date '+%Y-%m-%d %H:%M:%S')] $*"; }
die() { log "错误：$*"; exit 1; }

resolve_java() {
  if [ -n "${JAVA_BIN:-}" ]; then
    echo "$JAVA_BIN"
    return 0
  fi
  if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
    echo "$JAVA_HOME/bin/java"
    return 0
  fi
  command -v java 2>/dev/null || true
}

java_major() {
  "$1" -version 2>&1 | awk -F'"' '/version/ {print $2; exit}' \
    | awk -F'[._-]' '{ if ($1 == "1") print $2; else print $1 }'
}

# 读取环境变量文件（自动剔除 CRLF，兼容 Windows 编辑过的文件）
load_env() {
  [ -f "$ENV_FILE" ] || return 0
  local tmp="$RUN_DIR/.env.$$"
  tr -d '\r' < "$ENV_FILE" > "$tmp" || { log "警告：环境变量文件不可读，已跳过：$ENV_FILE"; return 0; }
  set -a
  # shellcheck disable=SC1090
  . "$tmp"
  set +a
  rm -f "$tmp"
}

read_pid() { [ -f "$PID_FILE" ] && cat "$PID_FILE" 2>/dev/null || true; }

is_running() {
  local pid
  pid="$(read_pid)"
  [ -n "$pid" ] && kill -0 "$pid" 2>/dev/null
}

server_port() { echo "${SERVER_PORT:-8081}"; }

require_java() {
  local java major
  java="$(resolve_java)"
  [ -n "$java" ] || die "未找到 java，请安装 JDK 17 或设置 JAVA_HOME / JAVA_BIN"
  [ -x "$java" ] || die "java 不可执行：$java"
  major="$(java_major "$java")"
  if [ -z "$major" ]; then
    die "无法识别 java 版本：$java"
  fi
  echo "$java"
}

require_jar() {
  [ -f "$JAR_PATH" ] || die "未找到 jar：$JAR_PATH（请先在 Linux 侧执行 ./gradlew :server:buildFatJar，或修正 JAR_PATH）"
}

# ---------------------------------------------------------------------------
# 命令实现
# ---------------------------------------------------------------------------
cmd_start() {
  if is_running; then
    log "已在运行（PID $(read_pid)），如需重启请执行：$0 restart"
    return 0
  fi
  require_jar
  local java
  java="$(require_java)"
  load_env

  log "启动 $APP_NAME"
  log "  JAVA     : $java ($(java_major "$java"))"
  log "  JAR      : $JAR_PATH"
  log "  工作目录 : $APP_HOME"
  log "  端口     : $(server_port)"
  log "  日志     : $CONSOLE_LOG"

  # shellcheck disable=SC2086
  nohup "$java" $JAVA_OPTS -jar "$JAR_PATH" >> "$CONSOLE_LOG" 2>&1 &
  local pid=$!
  echo "$pid" > "$PID_FILE"
  log "已拉起进程 PID=$pid，等待就绪（最多 ${START_WAIT}s）"

  local i
  for i in $(seq 1 "$START_WAIT"); do
    if ! kill -0 "$pid" 2>/dev/null; then
      rm -f "$PID_FILE"
      log "启动失败：进程已退出，末尾日志如下"
      tail -n 40 "$CONSOLE_LOG" 2>/dev/null
      return 1
    fi
    sleep 1
  done
  log "启动成功"
}

cmd_stop() {
  if ! is_running; then
    log "未在运行"
    rm -f "$PID_FILE"
    return 0
  fi
  local pid i
  pid="$(read_pid)"
  log "停止 $APP_NAME（PID $pid）"
  kill -TERM "$pid" 2>/dev/null
  for i in $(seq 1 "$STOP_WAIT"); do
    kill -0 "$pid" 2>/dev/null || { rm -f "$PID_FILE"; log "已停止"; return 0; }
    sleep 1
  done
  log "优雅停止超时（${STOP_WAIT}s），强制结束"
  kill -KILL "$pid" 2>/dev/null
  sleep 1
  rm -f "$PID_FILE"
  log "已停止（SIGKILL）"
}

cmd_status() {
  local pid port
  pid="$(read_pid)"
  port="$(server_port)"
  if is_running; then
    echo "状态   : 运行中"
    echo "PID    : $pid"
  else
    echo "状态   : 未运行"
  fi
  echo "端口   : $port"
  echo "JAR    : $JAR_PATH"
  echo "ENV    : $ENV_FILE"
  if command -v ss >/dev/null 2>&1; then
    echo "监听   :"
    ss -lntp 2>/dev/null | grep -E "[:.]${port}\b" || echo "         （未见 ${port} 监听）"
  elif command -v netstat >/dev/null 2>&1; then
    echo "监听   :"
    netstat -lntp 2>/dev/null | grep -E "[:.]${port}\b" || echo "         （未见 ${port} 监听）"
  fi
  echo "业务日志: $APP_LOG"
  echo "控制台  : $CONSOLE_LOG"
}

cmd_logs() {
  [ -f "$CONSOLE_LOG" ] || die "日志不存在：$CONSOLE_LOG"
  tail -n 100 -f "$CONSOLE_LOG"
}

cmd_run() {
  require_jar
  local java
  java="$(require_java)"
  load_env
  log "前台运行 $APP_NAME（端口 $(server_port)）"
  # shellcheck disable=SC2086
  exec "$java" $JAVA_OPTS -jar "$JAR_PATH"
}

case "${1:-}" in
  start)   cmd_start ;;
  stop)    cmd_stop ;;
  restart) cmd_stop; cmd_start ;;
  status)  cmd_status ;;
  logs)    cmd_logs ;;
  run)     cmd_run ;;
  *)
    echo "用法：$0 {start|stop|restart|status|logs|run}"
    exit 1
    ;;
esac
