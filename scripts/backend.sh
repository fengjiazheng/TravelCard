#!/usr/bin/env bash
# 后端统一入口：source 后执行传入的命令（缺省输出帮助）。
#   bash scripts/backend.sh build        编译并打包（跳过测试）
#   bash scripts/backend.sh test        全量测试（TEST_DB 指定库名，默认 yq_card_test）
#   bash scripts/backend.sh test Card   只跑类名匹配 Card*Test 的测试
#   bash scripts/backend.sh run         启动后端（dev，端口 8080）
#   bash scripts/backend.sh clean
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=scripts/env.sh
source "$ROOT/scripts/env.sh"
cd "$ROOT/backend"

cmd="${1:-help}"
case "$cmd" in
  build)
    mvn -q -DskipTests package
    ;;
  test)
    pattern="${2:-}"
    if [[ -n "$pattern" ]]; then
      mvn -q test -Dtest="${pattern}*Test" -Dsurefire.failIfNoSpecifiedTests=false
    else
      mvn -q test
    fi
    ;;
  run)
    mvn -q spring-boot:run
    ;;
  clean)
    mvn -q clean
    ;;
  *)
    sed -n '2,8p' "$0"
    ;;
esac
