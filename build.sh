#!/usr/bin/env bash
# 构建 NewMCBot：写入构建信息后打包，产物在 target/NewMCBot-<version>.jar
set -euo pipefail

cd "$(dirname "$0")"

VERSION=$(awk '/<artifactId>NewMCBot<\/artifactId>/{flag=1;next} flag && /<version>/{gsub(/.*<version>|<\/version>.*/,"");print;exit}' pom.xml)
VERSION=${VERSION:-1.0.0}

COMMIT=$(git rev-parse HEAD 2>/dev/null || echo unknown)
DATE=$(date +%Y-%m-%d)
TIME=$(date +%H:%M)

mkdir -p src/main/resources
cat > src/main/resources/build.properties <<EOF
version=$VERSION
build.date=$DATE
build.time=$TIME
git.commit=$COMMIT
repo.url=https://github.com/239LAN/NewMCBot
author=239LAN_
license=AGPL-3.0
EOF

echo "构建 NewMCBot v$VERSION ($COMMIT) $DATE $TIME"
mvn clean package "$@"

echo
echo "产物: target/NewMCBot-$VERSION.jar"
