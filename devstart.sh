#!/usr/bin/env bash
# 本地一键启动后端（Spring Boot :8000）与前端（Vite :8013）。
#
# 用法：
#   ./devstart.sh                 同时启动前后端
#   ./devstart.sh --backend-only  仅启动后端
#   ./devstart.sh --frontend-only 仅启动前端
#   ./devstart.sh --open          允许 Vite 自动打开浏览器（默认不打开）
#   ./devstart.sh stop            停止本脚本启动的进程
#   ./devstart.sh --help          帮助
#
# 前置条件：本机 MySQL(3306)、Redis(6379) 已启动；eladmin.sql 已初始化。
# profile：脚本默认注入 SPRING_PROFILES_ACTIVE=dev，可用命令行覆盖。
# 配置来源（优先级从高到低）：命令行显式环境变量 > devstart.local.env > eladmin-compose/.env。
#   - devstart.local.env（已 gitignore，模板 devstart.local.env.example）：本地 DB/Redis 连接参数；
#   - eladmin-compose/.env：JWT_BASE64_SECRET / RSA_PRIVATE_KEY 必须与前端公钥配对，故取自该文件；
#   - 也可直接在命令行覆盖，例如 DB_PWD='本地口令' REDIS_PWD= ./devstart.sh。
# 若被 `sh devstart.sh` 调用（POSIX 模式），重新用 bash 执行：脚本依赖 bash 特性，
# 且 POSIX 模式下 `${var}：` 会把中文冒号首字节并入变量名导致 set -u 误报。
if [ -z "${BASH_VERSION:-}" ]; then
  exec bash "$0" "$@"
fi
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BACKEND_DIR="${ROOT_DIR}/eladmin-back"
FRONTEND_DIR="${ROOT_DIR}/eladmin-web"
ENV_FILE="${ROOT_DIR}/eladmin-compose/.env"
LOCAL_ENV_FILE="${ROOT_DIR}/devstart.local.env"
STATE_DIR="${TMPDIR:-/tmp}/ggadmin-devstart"
BACKEND_LOG="${STATE_DIR}/backend.log"
FRONTEND_LOG="${STATE_DIR}/frontend.log"
BACKEND_PID_FILE="${STATE_DIR}/backend.pid"
FRONTEND_PID_FILE="${STATE_DIR}/frontend.pid"

MODE="all"
OPEN_BROWSER=0

usage() {
  sed -n '2,15p' "${BASH_SOURCE[0]}" | sed -E 's/^# ?//'
}

# 递归结束进程及其子进程（macOS 自带 bash 3.2，无 wait -n / setsid，故手写）。
kill_tree() {
  local pid="$1" child
  [[ -z "${pid}" ]] && return 0
  for child in $(pgrep -P "${pid}" 2>/dev/null || true); do
    kill_tree "${child}"
  done
  kill "${pid}" 2>/dev/null || true
}

stop_all() {
  local stopped=0 pid
  for pf in "${BACKEND_PID_FILE}" "${FRONTEND_PID_FILE}"; do
    [[ -f "${pf}" ]] || continue
    pid="$(cat "${pf}" 2>/dev/null || true)"
    if [[ -n "${pid}" ]] && kill -0 "${pid}" 2>/dev/null; then
      kill_tree "${pid}"
      echo "已停止 PID ${pid} ($(basename "${pf}" .pid))"
      stopped=1
    fi
    rm -f "${pf}"
  done
  # 兜底：启动器被强制结束、PID 文件残留或子进程已脱离父进程时，按特征清理。
  # 只匹配本仓库路径下的进程，避免误杀其它项目。
  local p
  for p in $(pgrep -f "${ROOT_DIR}/eladmin-back/.*spring-boot:run|vip.eladmin.EladminApplication|${ROOT_DIR}/eladmin-web.*vite" 2>/dev/null || true); do
    kill "$p" 2>/dev/null || true
    stopped=1
  done
  [[ ${stopped} -eq 1 ]] || echo "没有正在运行的 devstart 进程"
}

load_env_defaults() {
  local file="$1" line key value
  [[ -f "${file}" ]] || return 0
  while IFS= read -r line || [[ -n "${line}" ]]; do
    [[ -z "${line}" || "${line}" =~ ^[[:space:]]*# ]] && continue
    [[ "${line}" == *=* ]] || continue
    key="${line%%=*}"
    value="${line#*=}"
    key="$(printf '%s' "${key}" | tr -d '[:space:]')"
    [[ -n "${key}" && "${key}" =~ ^[A-Za-z_][A-Za-z0-9_]*$ ]] || continue
    if [[ "${value}" == \"*\" || "${value}" == \'*\' ]]; then
      value="${value:1:${#value}-2}"
    fi
    if [[ -z "${!key+x}" ]]; then
      export "${key}=${value}"
    fi
  done < "${file}"
}

resolve_jdk17() {
  if [[ -n "${JAVA17_HOME:-}" && -x "${JAVA17_HOME}/bin/java" ]]; then
    printf '%s' "${JAVA17_HOME}"; return 0
  fi
  if command -v /usr/libexec/java_home >/dev/null 2>&1; then
    local home
    home="$(/usr/libexec/java_home -v 17 2>/dev/null || true)"
    if [[ -n "${home}" && -x "${home}/bin/java" ]]; then
      printf '%s' "${home}"; return 0
    fi
  fi
  if [[ -n "${JAVA_HOME:-}" && -x "${JAVA_HOME}/bin/java" ]] &&
     "${JAVA_HOME}/bin/java" -version 2>&1 | head -1 | grep -q '"17\.'; then
    printf '%s' "${JAVA_HOME}"; return 0
  fi
  return 1
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --backend-only)  MODE="backend" ;;
    --frontend-only) MODE="frontend" ;;
    --open)          OPEN_BROWSER=1 ;;
    stop)            stop_all; exit 0 ;;
    -h|--help)       usage; exit 0 ;;
    *) echo "未知参数: $1" >&2; usage >&2; exit 1 ;;
  esac
  shift
done

[[ -d "${BACKEND_DIR}" && -d "${FRONTEND_DIR}" ]] || { echo "未找到 eladmin-back / eladmin-web 目录" >&2; exit 1; }
[[ -f "${BACKEND_DIR}/pom.xml" && -f "${FRONTEND_DIR}/package.json" ]] || { echo "项目结构不完整" >&2; exit 1; }
mkdir -p "${STATE_DIR}"

load_env_defaults "${LOCAL_ENV_FILE}"
load_env_defaults "${ENV_FILE}"
if [[ ! -f "${ENV_FILE}" ]]; then
  echo "提示：未找到 ${ENV_FILE}，将仅使用当前环境变量（JWT/RSA 缺失时后端会拒绝启动）。" >&2
fi

BACKEND_PID=""
FRONTEND_PID=""
TAIL_PID=""
CLEANED=0
cleanup() {
  [[ ${CLEANED} -eq 1 ]] && return 0
  CLEANED=1
  trap - INT TERM EXIT
  echo
  echo "==> 正在停止服务..."
  [[ -n "${TAIL_PID}" ]]    && kill "${TAIL_PID}" 2>/dev/null || true
  [[ -n "${FRONTEND_PID}" ]] && kill_tree "${FRONTEND_PID}"
  [[ -n "${BACKEND_PID}" ]]  && kill_tree "${BACKEND_PID}"
  rm -f "${BACKEND_PID_FILE}" "${FRONTEND_PID_FILE}"
}
trap cleanup INT TERM EXIT

# ---- 依赖检查与中间件提示 ----
if [[ "${MODE}" != "frontend" ]]; then
  command -v mvn >/dev/null 2>&1 || { echo "未找到 mvn" >&2; exit 1; }
  JAVA17_HOME="$(resolve_jdk17)" || {
    echo "需要 JDK 17（当前 JAVA_HOME=$(printf '%s' "${JAVA_HOME:-<未设置>}")）。可用 JAVA17_HOME 指定。" >&2
    exit 1
  }
  export JAVA_HOME="${JAVA17_HOME}"
  export PATH="${JAVA_HOME}/bin:${PATH}"
  echo "后端 JDK: $(java -version 2>&1 | head -1)"

  # 强制 dev profile：满足后端的启动守卫
  export SPRING_PROFILES_ACTIVE="${SPRING_PROFILES_ACTIVE:-dev}"
  for v in DB_PWD JWT_BASE64_SECRET RSA_PRIVATE_KEY; do
    if [[ -z "${!v:-}" ]]; then
      echo "缺少必需环境变量 ${v}：请用命令行设置，或填入 ${ENV_FILE}" >&2
      exit 1
    fi
  done
  echo "后端启动 profile: ${SPRING_PROFILES_ACTIVE}"

  # MySQL / Redis 存活提示（不强制退出，允许多机部署）；nc 比 lsof 更可靠
  for check in "3306 MySQL" "6379 Redis"; do
    set -- ${check}
    if command -v nc >/dev/null 2>&1; then
      if ! nc -z -w 1 127.0.0.1 "$1" >/dev/null 2>&1; then
        echo "警告：本机 $2($1) 未监听，后端可能因连接失败启动中止。" >&2
      fi
    elif command -v lsof >/dev/null 2>&1 && ! lsof -nP -iTCP:"$1" -sTCP:LISTEN >/dev/null 2>&1; then
      echo "警告：本机 $2($1) 未监听，后端可能因连接失败启动中止。" >&2
    fi
  done
fi

if [[ "${MODE}" != "backend" ]]; then
  command -v node >/dev/null 2>&1 && command -v npm >/dev/null 2>&1 || { echo "未找到 node/npm（前端需 Node >= 20）" >&2; exit 1; }
  if [[ ! -d "${FRONTEND_DIR}/node_modules" ]]; then
    echo "==> 前端依赖未安装，执行 npm ci"
    (cd "${FRONTEND_DIR}" && npm ci)
  fi
  [[ ${OPEN_BROWSER} -eq 1 ]] || export BROWSER=none
fi

# ---- 启动 ----
# `mvn -pl eladmin-server -am spring-boot:run`：与 IDEA 运行方式一致，依赖模块
# （common/system/gen/quartz/tools）在 reactor 内编译并以 target/classes 解析，
# 不写入 ~/.m2 本地仓库；库模块 pom 已配置 spring-boot 插件 skip，仅 server 会运行。
if [[ "${MODE}" != "frontend" ]]; then
  echo "==> 启动后端 :8000（日志：${BACKEND_LOG}）"
  (cd "${BACKEND_DIR}" && exec mvn -pl eladmin-server -am spring-boot:run) > "${BACKEND_LOG}" 2>&1 &
  BACKEND_PID=$!
  echo "${BACKEND_PID}" > "${BACKEND_PID_FILE}"
  sleep 1
  if ! kill -0 "${BACKEND_PID}" 2>/dev/null; then
    echo "后端进程启动失败，日志尾部：" >&2
    tail -40 "${BACKEND_LOG}" >&2 || true
    exit 1
  fi
fi

if [[ "${MODE}" != "backend" ]]; then
  echo "==> 启动前端 :8013（日志：${FRONTEND_LOG}）"
  (cd "${FRONTEND_DIR}" && exec npm run dev) > "${FRONTEND_LOG}" 2>&1 &
  FRONTEND_PID=$!
  echo "${FRONTEND_PID}" > "${FRONTEND_PID_FILE}"
fi

echo
echo "服务已启动："
[[ "${MODE}" != "frontend" ]] && echo "  后端 http://localhost:8000"
[[ "${MODE}" != "backend" ]]  && echo "  前端 http://localhost:8013（/api 等已代理到 :8000）"
ACTIVE_LOGS=()
[[ "${MODE}" != "frontend" ]] && ACTIVE_LOGS+=("${BACKEND_LOG}")
[[ "${MODE}" != "backend" ]]  && ACTIVE_LOGS+=("${FRONTEND_LOG}")
echo "查看日志：tail -f \"${ACTIVE_LOGS[*]}\""
echo "停止服务：Ctrl-C 或 ./devstart.sh stop"
echo

if [[ ${#ACTIVE_LOGS[@]} -gt 1 ]]; then
  tail -n 0 -f "${ACTIVE_LOGS[@]}" 2>/dev/null | \
    sed -u -E "s#^==> .*/(backend|frontend)\.log[:>] ?##" &
else
  tail -n 0 -f "${ACTIVE_LOGS[0]}" 2>/dev/null &
fi
TAIL_PID=$!

wait
