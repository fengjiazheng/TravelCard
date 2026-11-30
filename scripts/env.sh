#!/usr/bin/env bash
# 统一环境变量：所有脚本和开发/测试命令都先 source 本文件。
#
# 关键点：
#   1. 工作目录的真实路径含中文（E:\阳泉文旅卡\CTworkspace），MySQL 在 Windows 下
#      不支持非 ASCII 路径，所以用目录联接点 E:\yq-card-ws 提供一个纯 ASCII 路径。
#      JDK / Maven / MySQL 一律放在 tools/ 下，通过联接点访问。
#   2. 便携工具不装进系统：JDK、Maven、MySQL 都在 tools/（已 git-ignore）。
#   3. Maven 本地仓库也放 tools/m2-repo，避免污染用户目录，并使用阿里云镜像。
set -euo pipefail

export YQ_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# 纯 ASCII 的联接点路径（见 scripts/setup-tools.sh 里的 mklink /J）
export YQ_ROOT_WIN="${YQ_ROOT_WIN:-E:/yq-card-ws}"
export TOOLS_DIR="$YQ_ROOT/tools"
export WIN_TOOLS_DIR="$YQ_ROOT_WIN/tools"

export JDK_VERSION="17.0.21.1+2"
export MAVEN_VERSION="3.9.16"
export MYSQL_VERSION="8.4.6"

export JAVA_HOME="$WIN_TOOLS_DIR/jdk-$JDK_VERSION"
export MAVEN_HOME="$WIN_TOOLS_DIR/apache-maven-$MAVEN_VERSION"
export M2_HOME="$MAVEN_HOME"
export MYSQL_BIN_DIR="$TOOLS_DIR/mysql-$MYSQL_VERSION-winx64/bin"
export PATH="$TOOLS_DIR/jdk-$JDK_VERSION/bin:$TOOLS_DIR/apache-maven-$MAVEN_VERSION/bin:$PATH"

# 平台默认编码是 GBK，强制 UTF-8，保证中文日志/测试输出不乱码。
export JAVA_TOOL_OPTIONS="-Dfile.encoding=UTF-8 -Dsun.stdout.encoding=UTF-8 -Dsun.stderr.encoding=UTF-8"
export MAVEN_OPTS="-Dfile.encoding=UTF-8 -Xmx1024m"
export MAVEN_ARGS="-s $YQ_ROOT/scripts/maven-settings.xml -Dmaven.repo.local=$WIN_TOOLS_DIR/m2-repo"

# 数据库：开发库 yq_card；每个开发者/agent 的测试库用 TEST_DB 区分，避免并发互踩。
export DB_HOST=127.0.0.1
export DB_PORT=3307
export DB_USER=yqcard
export DB_PASSWORD=yqcard
export DB_ROOT_PASSWORD="${DB_ROOT_PASSWORD:-}"
export DB_NAME="${DB_NAME:-yq_card}"
export TEST_DB="${TEST_DB:-yq_card_test}"

# 后端（本机 8080 / 8081 被另一个项目占用，默认用 18080；可用 SERVER_PORT 覆盖）
export SERVER_PORT="${SERVER_PORT:-18080}"
export APP_PROFILE="${APP_PROFILE:-dev}"
export JWT_SECRET="${JWT_SECRET:-yq-card-dev-secret-change-me-0123456789abcdef}"
export CARD_HMAC_KEYS="${CARD_HMAC_KEYS:-yq-card-dynamic-code-dev-secret}"
export UPLOAD_DIR="${UPLOAD_DIR:-$YQ_ROOT/var/uploads}"
