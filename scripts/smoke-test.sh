#!/usr/bin/env bash
# Starts a throwaway server for one Minecraft version with the mod and its self-test (src/smoke) loaded.
# The self-test has Hornet use every skill, plays through the friendship, then stops the server.
#
#   scripts/smoke-test.sh 1.21.11 [extra Gradle arguments]
#
# Running this accepts the Minecraft EULA (https://aka.ms/MinecraftEULA) for that throwaway server.
set -euo pipefail
cd "$(dirname "$0")/.."
mc=$1
shift
rm -rf build/smoke
mkdir -p build/smoke
echo 'eula=true' > build/smoke/eula.txt
cat > build/smoke/server.properties <<'P'
level-type=minecraft\:flat
generate-structures=false
difficulty=normal
online-mode=false
server-ip=127.0.0.1
server-port=0
max-tick-time=-1
pause-when-empty-seconds=-1
sync-chunk-writes=false
P
log=build/smoke/output.txt
: > "$log"
# The server writes to the log; its SMOKE lines are shown as they appear, so that a run which is cut
# short still shows how far it got.
timeout 600 ./gradlew runSmoke -Pmc="$mc" "$@" > "$log" 2>&1 &
gradle=$!
tail -n +1 -f --pid="$gradle" "$log" | grep --line-buffered 'SMOKE' | sed -u 's/^.*SMOKE/SMOKE/' || true
wait "$gradle" || true
if ! grep -q 'SMOKE RESULT PASSED' "$log"; then
    echo "Self-test failed for Minecraft $mc. Last lines of $log:"
    tail -n 200 "$log"
    exit 1
fi
