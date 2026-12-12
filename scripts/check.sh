#!/data/data/com.termux/files/usr/bin/bash
# The local gate. There is no CI on purpose (owner's call: iteration speed),
# so this is the one command that has to be green before a build is trusted.
#
#   bash scripts/check.sh            audit + contract tests + shaders
#   bash scripts/check.sh --fast     audit + contract tests only
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

echo "== audit (static rules + baselines)"
python3 scripts/audit.py

echo "== contract tests (pure Java, no android.jar)"
bash tools/contract-tests/run.sh

if [ "${1:-}" != "--fast" ]; then
  echo "== Android API compatibility (minSdk 24)"
  mkdir -p "${SPK_TMPDIR:-$HOME/spk-debug/tmp}"
  TMPDIR="${SPK_TMPDIR:-$HOME/spk-debug/tmp}" bash scripts/check-android-api.sh
  echo "== packaged shader registry (if local assets are available)"
  SHADER_ASSETS="${SPK_VULKAN_ASSETS:-$HOME/SpektraLab-apk/app/src/main/assets/resources/vulkan}"
  if [ -d "$SHADER_ASSETS" ]; then
    python3 app/build/check-apk-assets.py "$SHADER_ASSETS" "${SPK_ENGINE:-$HOME/SpektraLab-android-adreno/engine}"
  else
    echo "runtime SPIR-V asset check: no local package tree; final APK build gate remains mandatory"
  fi
  echo "== shaders (compile + orphan check)"
  bash scripts/check-shaders.sh
fi
echo "== all gates green"
