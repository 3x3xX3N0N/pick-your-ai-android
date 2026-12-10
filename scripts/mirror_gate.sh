#!/usr/bin/env bash
# gate.sh <checkout>: the repo's own checks (mirrors .github/workflows/core.yml essentials + the opt-in preview build).
set -euo pipefail
cd "$1"
: "${JAVA_HOME:?set JAVA_HOME to a JDK 21}" "${ANDROID_HOME:?set ANDROID_HOME}"
export PATH="$JAVA_HOME/bin:$PATH"
step(){ echo "=== $*"; local t0=$SECONDS; "$@"; echo "ok ($((SECONDS-t0)) s): $*"; }
step git diff --check HEAD~1 HEAD
step sha256sum --check gradle/wrapper/wrapper.sha256
step python scripts/check_contracts.py
step python -m unittest discover -s tests
step python -m unittest discover -s scripts/tests -p 'test_android*.py'
step ./gradlew --no-daemon -Pkotlin.compiler.execution.strategy=in-process --dependency-verification=strict :core:check :core:assemble --console=plain
step ./gradlew --no-daemon -Pkotlin.compiler.execution.strategy=in-process -PandroidPreview=true assembleDebug lintDebug testDebugUnitTest --console=plain
echo "GATE GREEN"
