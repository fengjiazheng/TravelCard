#!/usr/bin/env bash
# 关闭便携版 MySQL（端口见 scripts/env.sh 的 DB_PORT）。
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=scripts/env.sh
source "$ROOT/scripts/env.sh"
"$MYSQL_BIN_DIR/mysqladmin.exe" --connect-timeout=5 -h127.0.0.1 -P"${DB_PORT}" -uroot -p"${DB_ROOT_PASSWORD:-yqcard}" shutdown
echo "MySQL 已关闭"
