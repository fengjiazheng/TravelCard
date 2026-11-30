#!/usr/bin/env bash
# 后端统一入口：source 后执行传入的命令（缺省输出帮助）。
#   bash scripts/backend.sh build        编译并打包（跳过测试）
#   bash scripts/backend.sh test        全量测试（TEST_DB 指定库名，默认 yq_card_test）
#   bash scripts/backend.sh test Card   只跑类名匹配 Card*Test 的测试
#   bash scripts/backend.sh run         启动后端（dev，端口 18080，见 env.sh 的 SERVER_PORT）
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
    # 本地开发：工会 H5 跑在 5175（pnpm --filter yq-h5-union dev），和后端不同源，
    # 后台建档给出的入口链接要指向它；生产不设这个变量，按请求地址拼
    export CHANNEL_ENTRY_BASE="${CHANNEL_ENTRY_BASE:-http://localhost:5175}"
    mvn -q spring-boot:run
    ;;
  clean)
    mvn -q clean
    ;;
  *)
    sed -n '2,8p' "$0"
    ;;
esac
