#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT/account"
./mvnw -DskipTests package
./mvnw -Dtest=AccountUserSystem -DfailIfNoTests=false test
