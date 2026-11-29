#!/usr/bin/env bash
# 全量验证：后端测试 + 三个 Web 前端类型检查/单测/构建 + 小程序骨架检查。全部通过打印 ALL GREEN。
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=scripts/env.sh
source "$ROOT/scripts/env.sh"

echo "===== 1/4 后端测试（mvn test）====="
cd "$ROOT/backend"
export TEST_DB="${TEST_DB:-yq_card_test_verify}"
mvn -q test -Dyq.build.dir=target/verify
echo "backend: ok"

echo "===== 2/4 Web 前端：类型检查 ====="
cd "$ROOT"
pnpm -r type-check

echo "===== 3/4 Web 前端：单测 + 构建 ====="
pnpm -r test:unit
pnpm -r exec vite build --outDir dist-verify --emptyOutDir

echo "===== 4/4 小程序 ====="
node scripts/check-miniprogram.js
for t in miniprogram/tests/*.test.js; do node "$t"; done

echo "ALL GREEN"
