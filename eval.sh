#!/usr/bin/env bash
# 跑评测：黄金断言 + 铁律不变量 + 未覆盖分支。一条命令。
set -euo pipefail
cd "$(dirname "$0")"
exec mvn -q test
