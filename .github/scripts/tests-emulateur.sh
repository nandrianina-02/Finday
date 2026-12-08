#!/usr/bin/env bash
# Lancé à l'intérieur de l'émulateur par android-emulator-runner : les tests
# instrumentés, puis, en cas d'échec, le journal système (le plantage d'une
# application s'y lit) pour l'artefact du travail.
set -o pipefail
mkdir -p app/build/diagnostic
gradle --no-daemon -PfindayEmulateur=true connectedDirectDebugAndroidTest 2>&1 | tee "$RUNNER_TEMP/build.log"
statut=$?
if [ "$statut" -ne 0 ]; then
  adb logcat -d -t 3000 > app/build/diagnostic/logcat.txt || true
fi
exit "$statut"
