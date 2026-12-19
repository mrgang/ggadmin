#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DEPLOY_DIR="$ROOT_DIR/eladmin-compose"
BACKEND_DIR="$ROOT_DIR/eladmin-back"
WEB_DIR="$ROOT_DIR/eladmin-web"
SERVER_TARGET="$BACKEND_DIR/eladmin-server/target"

if [[ -n "${JAVA17_HOME:-}" ]]; then
    export JAVA_HOME="$JAVA17_HOME"
elif command -v /usr/libexec/java_home >/dev/null 2>&1; then
    detected="$(/usr/libexec/java_home -v 17 2>/dev/null || true)"
    [[ -n "$detected" ]] && export JAVA_HOME="$detected"
fi
if [[ -z "${JAVA_HOME:-}" || ! -x "$JAVA_HOME/bin/java" ]]; then
    echo "请设置 JAVA17_HOME 或 JAVA_HOME 指向 JDK 17" >&2
    exit 1
fi
java_major="$("$JAVA_HOME/bin/java" -version 2>&1 | head -1 | sed -E 's/.*"([0-9]+).*/\1/')"
if [[ "$java_major" != "17" ]]; then
    echo "需要 JDK 17，当前 $JAVA_HOME 是 Java $java_major；请用 JAVA17_HOME 指定" >&2
    exit 1
fi
export PATH="$JAVA_HOME/bin:$PATH"

for dir in "$BACKEND_DIR" "$WEB_DIR"; do
    [[ -d "$dir" ]] || { echo "未找到目录 $dir" >&2; exit 1; }
done

# 先构建到临时暂存区；全部成功后再整体替换部署产物，避免中途失败留下半套产物。
STAGE="$(mktemp -d "${TMPDIR:-/tmp}/ggadmin-package.XXXXXX")"
trap 'rm -rf "$STAGE"' EXIT

echo "==> 构建后端（$JAVA_HOME，Java $java_major）"
(cd "$BACKEND_DIR" && mvn -DskipTests clean package)

echo "==> 校验后端产物"
JAR_SRC="$SERVER_TARGET/eladmin-server.jar"
LIB_SRC="$SERVER_TARGET/lib"
[[ -f "$JAR_SRC" ]] || { echo "未找到 $JAR_SRC（检查 pom 的 finalName）" >&2; exit 1; }
[[ -d "$LIB_SRC" ]] || { echo "未找到 $LIB_SRC（检查 maven-dependency-plugin）" >&2; exit 1; }
if unzip -l "$JAR_SRC" | grep -q 'BOOT-INF/lib/'; then
    echo "$JAR_SRC 是 Spring Boot fat jar（含 BOOT-INF/lib），第三方依赖没有外置；请检查 eladmin-server/pom.xml 的 repackage 配置" >&2
    exit 1
fi
cp "$JAR_SRC" "$STAGE/eladmin-server.jar"
cp -R "$LIB_SRC" "$STAGE/lib"

echo "==> 构建前端"
(cd "$WEB_DIR" && npm run build:prod)
DIST_SRC="$WEB_DIR/dist"
[[ -d "$DIST_SRC" ]] || { echo "未找到 $DIST_SRC" >&2; exit 1; }
mv -R "$DIST_SRC" "$STAGE/dist"
find "$STAGE/dist" -name '.DS_Store' -delete

echo "==> 同步到 eladmin-compose"
mkdir -p "$DEPLOY_DIR"
for item in dist lib eladmin-server.jar; do
    rm -rf "$DEPLOY_DIR/$item"
done
mv "$STAGE/eladmin-server.jar" "$DEPLOY_DIR/eladmin-server.jar"
mv "$STAGE/lib" "$DEPLOY_DIR/lib"
mv "$STAGE/dist" "$DEPLOY_DIR/dist"

echo "==> 完成"
ls -lh "$DEPLOY_DIR/eladmin-server.jar"
du -sh "$DEPLOY_DIR/lib" "$DEPLOY_DIR/dist"
echo "jar 中的 eladmin 模块类：$(unzip -l "$DEPLOY_DIR/eladmin-server.jar" | grep -c 'vip/eladmin/.*\.class' || true)"
echo "lib 中的第三方 jar：$(find "$DEPLOY_DIR/lib" -maxdepth 1 -name '*.jar' | wc -l | tr -d ' ')"
