#!/usr/bin/env bash
# ktlint + Android lint, no emulator required.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
if grep -RnE 'TextButton[[:space:]]*\(' app/src/main; then
  echo "Error: TextButton is not allowed under app/src/main. Use OutlinedButton for secondary actions or Button for the single primary action (DECISIONS.md: Interactive Text Is A Button)." >&2
  exit 1
fi
./gradlew ktlintCheck lintDebug
