#!/usr/bin/env bash
# 后端测试（带隔离）：每个 Worker 用自己的测试库和构建目录，互不干扰。
#   bash scripts/backend-test.sh <slug>                 全量测试，库 yq_card_test_<slug>，目录 target/<slug>
#   bash scripts/backend-test.sh <slug> Card            只跑类名匹配 Card*Test 的测试
#   bash scripts/backend-test.sh <slug> 'Order*Test,Card*Test'   多个模式
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=scripts/env.sh
source "$ROOT/scripts/env.sh"
slug="${1:?用法: backend-test.sh <slug> [测试类模式]}"
pattern="${2:-}"
cd "$ROOT/backend"
export TEST_DB="yq_card_test_${slug}"
build_dir="target/${slug}"
if [[ -n "$pattern" ]]; then
  mvn -q test -Dyq.build.dir="$build_dir" -Dtest="$pattern" -Dsurefire.failIfNoSpecifiedTests=false
else
  mvn -q test -Dyq.build.dir="$build_dir"
fi
echo "backend tests passed (TEST_DB=$TEST_DB, build=$build_dir)"
