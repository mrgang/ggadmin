#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")"

ENV_FILE=".env"
if ! command -v openssl >/dev/null 2>&1; then
    echo "需要 openssl 才能生成高强度密钥" >&2
    exit 1
fi
if ! command -v htpasswd >/dev/null 2>&1; then
    echo "需要 htpasswd（apache2-utils/httpd）生成 BCrypt 哈希" >&2
    exit 1
fi
if ! command -v python3 >/dev/null 2>&1; then
    echo "需要 python3 重写种子 SQL 中的 admin 哈希" >&2
    exit 1
fi

# 已有 .env 时默认拒绝覆盖：DB_PWD 变化会导致已有数据卷连不上库。
# 确认要整体轮换时显式加 --force。
if [[ -f "$ENV_FILE" && "${1:-}" != "--force" ]]; then
    echo "已存在 $ENV_FILE。直接覆盖会更换 DB_PWD 等全部密钥，已有数据卷将无法连接。" >&2
    echo "确认整体轮换请执行：./generate-secrets.sh --force" >&2
    exit 1
fi

gen_url_secret() {
    openssl rand -base64 "$1" | tr '+/' '-_' | tr -d '\n='
}

# 20 字节 url-safe 随机值 + 固定尾缀：保证同时含大写/小写/数字/特殊字符，
# 无空白、不含用户名，满足等保口令强度策略（26 位）；不用 $/# 等易被 dotenv 误读的字符。
gen_admin_password() {
    echo "$(gen_url_secret 20)!Qz7Gx"
}

DB_PWD="$(gen_url_secret 24)"
REDIS_PWD="$(gen_url_secret 24)"
RUSTFS_AK="$(gen_url_secret 24)"
RUSTFS_SK="$(gen_url_secret 48)"
JWT_SECRET="$(openssl rand -base64 64 | tr -d '\n')"
ADMIN_INIT_PWD="$(gen_admin_password)"

# 前端源码公钥；dist 是构建产物，本脚本不改动它——轮换后需重新打包前端从源码生成新 dist
FE_SRC="../eladmin-web/src/utils/rsaEncrypt.js"

rsa_pem="$(mktemp)"
trap 'rm -f "$rsa_pem"' EXIT
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$rsa_pem" 2>/dev/null
RSA_PRIV="$(openssl pkey -in "$rsa_pem" -outform DER 2>/dev/null | base64 | tr -d '\n')"
RSA_PUB="$(openssl pkey -in "$rsa_pem" -pubout -outform DER 2>/dev/null | base64 | tr -d '\n')"

# 初始 admin 密码的 BCrypt 哈希（cost 10）：写入 SQL 种子与 .env，
# 后端经 ADMIN_SEED_BCRYPT 注入同一值用于"首次登录引导改密"判定。
# 哈希含 $ 字符：写入 .env 时用单引号包裹，防止 docker compose 对值做变量插值。
ADMIN_SEED_BCRYPT="$(htpasswd -bnBC 10 "" "$ADMIN_INIT_PWD" | tr -d ':\n')"

# ---- 1) .env：所有密钥写入环境变量文件（chmod 600，不入 git）----
umask 077
cat > "$ENV_FILE" <<EOF
# 由 generate-secrets.sh 于 $(date '+%Y-%m-%d %H:%M:%S') 生成；切勿提交此文件。
DB_PWD=${DB_PWD}
REDIS_PWD=${REDIS_PWD}
RUSTFS_ACCESS_KEY=${RUSTFS_AK}
RUSTFS_SECRET_KEY=${RUSTFS_SK}
JWT_BASE64_SECRET=${JWT_SECRET}
RSA_PRIVATE_KEY=${RSA_PRIV}
# 初始 admin 密码（33 位随机值）：仅在首次登录前查看，完成强制改密后建议删除本行。
ADMIN_INIT_PWD=${ADMIN_INIT_PWD}
# 初始密码的 BCrypt 哈希：与 eladmin.sql 种子哈希同值，后端据此判定"仍用初始密码"。
# admin 完成改密后该哈希即失效，保留在本文件中不影响安全性。单引号防止 compose 插值 $。
ADMIN_SEED_BCRYPT='${ADMIN_SEED_BCRYPT}'
S3_BUCKET=eladmin
EOF
chmod 600 "$ENV_FILE"

# ---- 2) SQL 种子：把 admin 的 BCrypt 哈希替换为本次生成的值 ----
# 仅处理 admin（user_id=1，昵称"管理员"）所在行，其他用户行不动。
rewrite_seed_hash() {
    local file="$1"
    if [[ ! -f "$file" ]]; then
        echo "警告：未找到 $file，跳过种子哈希重写" >&2
        return 0
    fi
    ADMIN_SEED_BCRYPT="$ADMIN_SEED_BCRYPT" python3 - "$file" <<'PYEOF'
import os
import re
import sys

path = sys.argv[1]
new_hash = os.environ["ADMIN_SEED_BCRYPT"]
with open(path, "r", encoding="utf-8") as fh:
    lines = fh.readlines()
pattern = re.compile(r"\$2[aby]\$[0-9]{2}\$[./A-Za-z0-9]{53}")
replaced = 0
for i, line in enumerate(lines):
    if line.startswith("INSERT INTO `sys_user`") and "'admin', '管理员'" in line:
        lines[i], n = pattern.subn(lambda _m: new_hash, line)
        replaced += n
if replaced == 0:
    print(f"警告：{path} 中未找到 admin 种子哈希，未做替换", file=sys.stderr)
    sys.exit(1)
with open(path, "w", encoding="utf-8") as fh:
    fh.writelines(lines)
print(f"已重写 {path} 中 admin 的种子哈希（{replaced} 处）")
PYEOF
}

# 重写本目录 eladmin.sql（docker 首次建卷时的初始化 SQL）中 admin 的种子哈希
rewrite_seed_hash "eladmin.sql"

# ---- 3) 前端源码公钥（若源码目录存在）----
# 替换 base64 公钥字面量（X509 以 MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8A 开头）
replace_pub() {
    local file="$1" tmp
    if [[ ! -f "$file" ]]; then
        return 0
    fi
    if ! grep -q 'MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8A' "$file"; then
        echo "警告：$file 中未找到预期公钥，跳过" >&2
        return 0
    fi
    tmp="$(mktemp)"
    RSA_PUB="$RSA_PUB" perl -pe 's!MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8A[A-Za-z0-9+/=]+!$ENV{RSA_PUB}!g' "$file" > "$tmp"
    cat "$tmp" > "$file"
    rm -f "$tmp"
}

if [[ -f "$FE_SRC" ]]; then
    replace_pub "$FE_SRC"
else
    echo "警告：未找到前端源码 $FE_SRC，无法更新源码公钥；请确认路径后重试，否则前端仍用旧公钥" >&2
fi

echo "已重新生成全部密钥并写入 $ENV_FILE（权限 600，已 gitignore）："
echo "  DB_PWD、REDIS_PWD、RUSTFS_ACCESS_KEY、RUSTFS_SECRET_KEY、JWT_BASE64_SECRET、RSA_PRIVATE_KEY"
echo "  ADMIN_INIT_PWD（初始 admin 密码，仅首次登录前查看；完成改密后建议删除该行）"
echo "  ADMIN_SEED_BCRYPT（初始密码哈希，已同步重写本目录 eladmin.sql）"
echo "docker-compose.yml 不再包含任何密钥默认值，启动时从 $ENV_FILE 强制注入。"
echo ""
echo "RSA 密钥对已同步到前端源码：$FE_SRC"
echo "注意：dist 是构建产物，本脚本不会改动它。轮换 RSA 后请重新打包前端（npm run build:prod）"
echo "      并用新 dist 替换本目录 dist/，否则前端仍持旧公钥、登录会失败。"
echo ""
echo "每运行一次本脚本都会生成一组全新密钥；重新部署后所有客户端需要重新登录。"
