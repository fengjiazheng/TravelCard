#!/usr/bin/env bash
# 启动便携版 MySQL 8.4（端口 3307，仅监听 127.0.0.1）。
# 用法: bash scripts/mysql-start.sh   （已在运行则直接退出 0）
# 说明: 本目录路径含中文，MySQL 在 Windows 下不支持非 ASCII 路径，
#       所以一律通过 ASCII 联接点 E:\yq-card-ws 访问（见 scripts/env.sh）。
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=scripts/env.sh
source "$ROOT/scripts/env.sh"

# mysqladmin ping 在「账号不允许连接」时也可能返回 0，所以以输出里是否含 alive 为准。
if "$MYSQL_BIN_DIR/mysqladmin.exe" --connect-timeout=3 -h127.0.0.1 -P"${DB_PORT}" -u"root" -p"${DB_ROOT_PASSWORD:-yqcard}" ping 2>&1 | grep -q "mysqld is alive"; then
  echo "MySQL 已在运行: 127.0.0.1:${DB_PORT}"
  exit 0
fi

mkdir -p "$TOOLS_DIR/mysql-data"
# --console 让错误打到 stdout；显式传全部参数，不依赖 my.ini 的路径解析。
"$MYSQL_BIN_DIR/mysqld.exe" \
  --no-defaults \
  --basedir="$WIN_TOOLS_DIR/mysql-${MYSQL_VERSION}" \
  --datadir="$WIN_TOOLS_DIR/mysql-data" \
  --port="$DB_PORT" \
  --bind-address=127.0.0.1 \
  --mysqlx=0 \
  --character-set-server=utf8mb4 \
  --collation-server=utf8mb4_general_ci \
  --default-time-zone=+08:00 \
  --log-error="$WIN_TOOLS_DIR/mysql-data/error.log" \
  --pid-file="$WIN_TOOLS_DIR/mysql-data/mysqld.pid" \
  --max_connections=400 \
  --innodb_buffer_pool_size=256M \
  --console
