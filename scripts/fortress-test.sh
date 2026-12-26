#!/usr/bin/env bash
# Has a player who can be hurt, and who never fights back, walk through a Nether fortress with Hornet, in a
# real game client (client/src/fortressTest): to the blaze spawner, twenty seconds there, and back. A run
# passes if the player gets back alive.
#
#   scripts/fortress-test.sh 26.4.1 [extra Gradle arguments]
#
# Only for Minecraft 26.4 and later. Settings, as environment variables:
#   SEEDS="1 2 3 4"   the worlds to run in, one after the other
#   ALONE=1           leaves Hornet out, to see how the player fares without her
#   FILM=1            also makes a video of each run (needs ffmpeg)
#
# Monsters spawn at random, so two runs in the same world differ: compare several before drawing conclusions.
# Each run's log, and its video, are in client/build/fortress-test/seed-<seed>.
#
# The game needs a screen and OpenGL. On a machine without either, install Xvfb and Mesa's software
# renderer, and the script starts its own invisible screen:
#   apt-get install xvfb libgl1-mesa-dri libegl1 libglx-mesa0
set -euo pipefail
cd "$(dirname "$0")/.."
mc=$1
shift
export FORTRESS_ALONE=${ALONE:-0} FORTRESS_FILM=${FILM:-0}
if [ "$FORTRESS_FILM" = 1 ] && ! command -v ffmpeg > /dev/null; then
    echo "FILM=1 needs ffmpeg." >&2
    exit 1
fi
# See scripts/client-test.sh for these.
export SDL_VIDEO_FORCE_EGL=1
export ALSOFT_DRIVERS=null
screen=()
if [ -z "${DISPLAY:-}" ]; then
    screen=(xvfb-run -a -s "-screen 0 1280x720x24")
fi

run=client/build/fortress-test/game
failed=0
for seed in ${SEEDS:-1 2 3 4}; do
    export FORTRESS_SEED=$seed
    results=client/build/fortress-test/seed-$seed
    rm -rf "$run" "$results"
    mkdir -p "$run/config" "$run/resourcepacks" "$results"
    printf 'look=vanilla\nresourcePackUrl=none\nnaturalSpawns=false\n' > "$run/config/hornet.properties"
    if [ "$FORTRESS_FILM" = 1 ]; then
        ./gradlew :packZip -Pmc="$mc" "$@" > "$results/pack.txt" 2>&1 || { cat "$results/pack.txt"; exit 1; }
        cp build/pack/hornet-resources.zip "$run/resourcepacks/"
        sed -i.bak 's/^look=.*/look=custom/' "$run/config/hornet.properties"
        echo 'resourcePacks:["vanilla","fabric","file/hornet-resources.zip"]' > "$run/options.txt"
    fi
    log=$results/output.txt
    : > "$log"
    ${screen[@]+"${screen[@]}"} timeout -k 30 "${FORTRESS_TEST_TIMEOUT:-1500}" ./gradlew :client:runFortressTest -Pmc="$mc" "$@" > "$log" 2>&1 &
    gradle=$!
    tail -n +1 -f --pid="$gradle" "$log" | grep --line-buffered -E 'FORTRESS (route|SUMMARY|RESULT|[0-9]+ PLAYER)' | sed -u 's/^.*FORTRESS/FORTRESS/' || true
    wait "$gradle" || true
    if ! grep -q 'FORTRESS RESULT' "$log"; then
        echo "The run did not finish for Minecraft $mc, seed $seed. Last lines of $log:"
        tail -n 120 "$log"
    fi
    grep -q 'FORTRESS RESULT PASSED' "$log" || failed=1
    if [ -d "$run/frames" ]; then
        ffmpeg -v error -y -framerate 20 -start_number 0 -i "$run/frames/%05d.png" -vf format=yuv420p \
            -c:v libx264 -preset veryfast -crf 24 -movflags +faststart "$results/film.mp4"
        echo "Video: $results/film.mp4"
    fi
done
exit "$failed"
