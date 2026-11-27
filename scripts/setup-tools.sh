#!/usr/bin/env bash
# 一键准备便携工具（幂等，免安装）：
#   1. 下载并解压 JDK 17（Temurin）、Maven 3.9.16、MySQL 8.4.6 到 tools/（已 git-ignore）
#   2. 建纯 ASCII 路径的目录联接点 E:\yq-card-ws → 本仓库（MySQL 在 Windows 下不支持含中文的路径）
#   3. 初始化并启动 MySQL（端口 3307，仅监听 127.0.0.1），创建库 yq_card 与账号 yqcard/yqcard
# 用法：bash scripts/setup-tools.sh
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JDK_VERSION="17.0.21.1+2"
MAVEN_VERSION="3.9.16"
MYSQL_VERSION="8.4.6"
JDK_URL="https://mirrors.tuna.tsinghua.edu.cn/Adoptium/17/jdk/x64/windows/OpenJDK17U-jdk_x64_windows_hotspot_17.0.21.1_2.zip"
MAVEN_URL="https://mirrors.tuna.tsinghua.edu.cn/apache/maven/maven-3/${MAVEN_VERSION}/binaries/apache-maven-${MAVEN_VERSION}-bin.zip"
MYSQL_URL="https://dev.mysql.com/get/Downloads/MySQL-8.4/mysql-${MYSQL_VERSION}-winx64.zip"
JUNCTION_WIN="${YQ_ROOT_WIN:-E:/yq-card-ws}"

mkdir -p "$ROOT/tools/_downloads"
cd "$ROOT/tools"

dl() { # <url> <zip 名>
  if [[ ! -s "_downloads/$2" ]]; then
    echo "下载 $2 ..."
    curl -L --retry 8 --retry-delay 5 -C - --connect-timeout 30 -sS -o "_downloads/$2" "$1"
  fi
}

if [[ ! -d "jdk-$JDK_VERSION" ]]; then
  dl "$JDK_URL" "jdk.zip"
  unzip -q -o _downloads/jdk.zip -d .
fi
if [[ ! -d "apache-maven-$MAVEN_VERSION" ]]; then
  dl "$MAVEN_URL" "maven.zip"
  unzip -q -o _downloads/maven.zip -d .
fi
if [[ ! -d "mysql-$MYSQL_VERSION-winx64" ]]; then
  dl "$MYSQL_URL" "mysql.zip"
  unzip -q -o _downloads/mysql.zip -d .
fi
echo "工具已就位：jdk-$JDK_VERSION / apache-maven-$MAVEN_VERSION / mysql-$MYSQL_VERSION"

# 2. ASCII 联接点（真实路径含中文时必须；不含中文可跳过）
JUNCTION_POSIX="/$(echo "$JUNCTION_WIN" | sed 's#^\([A-Za-z]\):.*#\1#')/$(basename "$JUNCTION_WIN")"
if [[ ! -e "$JUNCTION_POSIX" ]]; then
  echo "创建目录联接点 $JUNCTION_WIN -> $ROOT"
  cmd //c "mklink /J $(cygpath -w "$JUNCTION_WIN") $(cygpath -w "$ROOT")"
fi

# 3. MySQL：初始化（仅首次）→ 启动 → 建库建账号
# shellcheck source=scripts/env.sh
source "$ROOT/scripts/env.sh"
if [[ ! -d "$TOOLS_DIR/mysql-data/mysql" ]]; then
  echo "初始化 MySQL 数据目录 ..."
  "$MYSQL_BIN_DIR/mysqld.exe" --no-defaults \
    --basedir="$WIN_TOOLS_DIR/mysql-$MYSQL_VERSION" \
    --datadir="$WIN_TOOLS_DIR/mysql-data" \
    --initialize-insecure --console
fi
if ! "$MYSQL_BIN_DIR/mysqladmin.exe" --connect-timeout=3 -h127.0.0.1 -P"$DB_PORT" -uroot -p"${DB_ROOT_PASSWORD:-yqcard}" ping 2>&1 | grep -q "mysqld is alive"; then
  echo "启动 MySQL（后台）..."
  (nohup bash "$ROOT/scripts/mysql-start.sh" > "$TOOLS_DIR/mysql-console.log" 2>&1 &)
  for _ in $(seq 1 30); do
    sleep 1
    if "$MYSQL_BIN_DIR/mysqladmin.exe" --connect-timeout=2 -h127.0.0.1 -P"$DB_PORT" -uroot ping 2>&1 | grep -q "mysqld is alive"; then break; fi
    if "$MYSQL_BIN_DIR/mysqladmin.exe" --connect-timeout=2 -h127.0.0.1 -P"$DB_PORT" -uroot -p"${DB_ROOT_PASSWORD:-yqcard}" ping 2>&1 | grep -q "mysqld is alive"; then break; fi
  done
fi
"$MYSQL_BIN_DIR/mysql.exe" --default-character-set=utf8mb4 -h127.0.0.1 -P"$DB_PORT" -uroot -e "
  ALTER USER 'root'@'localhost' IDENTIFIED BY '${DB_ROOT_PASSWORD:-yqcard}';
  CREATE USER IF NOT EXISTS 'yqcard'@'%' IDENTIFIED BY '${DB_PASSWORD}';
  GRANT ALL PRIVILEGES ON *.* TO 'yqcard'@'%' WITH GRANT OPTION;
  CREATE DATABASE IF NOT EXISTS ${DB_NAME} DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
  FLUSH PRIVILEGES;" 2>/dev/null || \
"$MYSQL_BIN_DIR/mysql.exe" --default-character-set=utf8mb4 -h127.0.0.1 -P"$DB_PORT" -uroot -p"${DB_ROOT_PASSWORD:-yqcard}" -e "
  ALTER USER 'root'@'localhost' IDENTIFIED BY '${DB_ROOT_PASSWORD:-yqcard}';
  CREATE USER IF NOT EXISTS 'yqcard'@'%' IDENTIFIED BY '${DB_PASSWORD}';
  GRANT ALL PRIVILEGES ON *.* TO 'yqcard'@'%' WITH GRANT OPTION;
  CREATE DATABASE IF NOT EXISTS ${DB_NAME} DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
  FLUSH PRIVILEGES;"
echo "MySQL 已就绪：127.0.0.1:$DB_PORT  库 $DB_NAME  账号 $DB_USER/$DB_PASSWORD  root/${DB_ROOT_PASSWORD:-yqcard}"
echo "全部完成。开发前先执行：source scripts/env.sh"
