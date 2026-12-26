#!/usr/bin/env bash
# Sends a real survival player and a Hornet through a generated nether fortress, from an outer bridge to a
# blaze spawner, and films it. The player is a real game client whose keys a script presses
# (client/src/clientTest, FortressRun); Hornet decides for herself.
#
#   scripts/fortress-run.sh 26.1.2             films it: client/build/fortress-run/fortress-run.mp4
#   scripts/fortress-run.sh 26.1.2 --follow    films it with a camera that keeps both of them in the picture
#   scripts/fortress-run.sh 26.1.2 --no-video  only plays it, which is much quicker
#
# For Minecraft 26.1 and later. It needs what scripts/client-test.sh needs, and ffmpeg for the film. The
# film has no sound: it is drawn frame by frame, slower than the game would play, and
# leaves out the quiet waits between the spawner's waves. Monsters are random, so
# no two runs are alike and one can fail; the last line says how it went. The log is output.txt next to the film.
set -euo pipefail
cd "$(dirname "$0")/.."
mc=$1
record=true
follow=false
for option in "${@:2}"; do
    case $option in
        --no-video) record=false ;;
        --follow) follow=true ;;
        *) echo "Unknown option $option"; exit 2 ;;
    esac
done
run=client/build/fortress-run
rm -rf "$run"
mkdir -p "$run/config"
cat > "$run/config/hornet.properties" <<'P'
look=vanilla
resourcePackUrl=none
naturalSpawns=false
P
log=$run/output.txt
: > "$log"
# See scripts/client-test.sh for these two.
export SDL_VIDEO_FORCE_EGL=1
export ALSOFT_DRIVERS=null
screen=()
if [ -z "${DISPLAY:-}" ]; then
    screen=(xvfb-run -a -s "-screen 0 1280x720x24")
fi
${screen[@]+"${screen[@]}"} timeout -k 30 "${FORTRESS_TIMEOUT:-3600}" ./gradlew :client:runFortressRun -Pmc="$mc" -Precord="$record" -Pfollow="$follow" > "$log" 2>&1 &
gradle=$!
tail -n +1 -f --pid="$gradle" "$log" | grep --line-buffered FORTRESS | sed -u 's/^.*FORTRESS/FORTRESS/' || true
wait "$gradle" || true
if $record && [ -d "$run/frames" ]; then
    ffmpeg -loglevel error -y -framerate 30 -i "$run/frames/%06d.png" -vf eq=gamma=1.35 -c:v libx264 -crf 20 -pix_fmt yuv420p \
        -movflags +faststart "$run/fortress-run.mp4"
    rm -r "$run/frames"
    echo "Film: $run/fortress-run.mp4"
fi
if ! grep -q 'FORTRESS RESULT passed' "$log"; then
    echo "The run did not succeed. Last lines of $log:"
    tail -n 60 "$log"
    exit 1
fi
