#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
git rev-parse --is-inside-work-tree >/dev/null
command -v python3 >/dev/null
chmod +x .githooks/pre-push mvnw
git config --local core.hooksPath .githooks
echo "Git pre-push hook installed. Claude Code must review the clean HEAD."
