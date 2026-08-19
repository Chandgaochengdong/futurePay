#!/usr/bin/env bash
# 跑整个异常队列。一条命令。
set -euo pipefail
cd "$(dirname "$0")"
[ -f target/triage.jar ] || mvn -q -DskipTests package
mkdir -p out
exec java -jar target/triage.jar \
  --materials materials \
  --out out/decisions.jsonl \
  "$@"
