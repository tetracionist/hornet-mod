#!/usr/bin/env bash
# Starts a real game client for one Minecraft version with both mods and the client test
# (client/src/clientTest). The test opens a single-player world, makes the player a Hornet's friend and
# checks that the display of her health and silk gets its numbers from the server and is drawn when it
# should be. Then the game closes.
#
#   scripts/client-test.sh 26.4.1 [extra Gradle arguments]
#
# Only for Minecraft 26.1 and later, the versions that have the display. The full log is
# client/build/client-test/output.txt. The one picture it takes, of the display alone against the sky, is
# in client/build/client-test/screenshots.
#
# The game needs a screen and OpenGL. On a machine without either, install Xvfb and Mesa's software
# renderer, and the script starts its own invisible screen:
#   apt-get install xvfb libgl1-mesa-dri libegl1 libglx-mesa0
set -euo pipefail
cd "$(dirname "$0")/.."
mc=$1
shift
run=client/build/client-test
rm -rf "$run"
mkdir -p "$run/config"
# The plain look and no pack on offer: nothing here is about how she looks.
cat > "$run/config/hornet.properties" <<'P'
look=vanilla
resourcePackUrl=none
naturalSpawns=false
P
log=$run/output.txt
: > "$log"

# From Minecraft 26.3 the window is made by SDL, which asks the X server for a kind of display that Xvfb
# does not have; going through EGL avoids the question. Older versions do not read the variable.
export SDL_VIDEO_FORCE_EGL=1
# No sound card is needed.
export ALSOFT_DRIVERS=null
screen=()
if [ -z "${DISPLAY:-}" ]; then
    screen=(xvfb-run -a -s "-screen 0 1280x720x24")
fi

# A client that cannot open its window waits for a click on an error box nobody can see, hence the limit.
${screen[@]+"${screen[@]}"} timeout -k 30 "${CLIENT_TEST_TIMEOUT:-900}" ./gradlew :client:runClientTest -Pmc="$mc" "$@" > "$log" 2>&1 &
gradle=$!
tail -n +1 -f --pid="$gradle" "$log" | grep --line-buffered -E 'CLIENT (ok|FAIL|RESULT)' | sed -u 's/^.*CLIENT/CLIENT/' || true
wait "$gradle" || true
if ! grep -q 'CLIENT RESULT PASSED' "$log"; then
    echo "Client test failed for Minecraft $mc. Last lines of $log:"
    tail -n 120 "$log"
    exit 1
fi
