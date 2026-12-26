#!/usr/bin/env bash
# Boots the server jar from `./gradlew build -Pmc=<version>` on a production Fabric server, the way a
# server owner runs it, then summons Hornet from the console and checks that she survives Peaceful
# difficulty.
#
#   scripts/prod-check.sh 1.21.11
#
# The self-test (smoke-test.sh) runs in the development setup, where the game's classes have readable
# names. Before 26.1 the released jar is translated to the names the real game uses, and only this
# check runs that translated jar. Peaceful is the probe because Hornet only survives it if the mod's
# hooks into the game were applied.
#
# Run the build first: this reuses the Minecraft server jar the build downloaded.
# Running this accepts the Minecraft EULA (https://aka.ms/MinecraftEULA) for that throwaway server.
set -euo pipefail
cd "$(dirname "$0")/.."
mc=$1
loader=$(sed -n 's/^loader_version=//p' gradle.properties)
api=$(python3 -c 'import json, sys; print(json.load(open("versions.json"))[sys.argv[1]]["fabricApi"])' "$mc")
jar=$(ls -t build/libs/hornet-server-*+mc"$mc".jar | head -n 1) # the newest, if older builds are still around
vanilla="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/fabric-loom/$mc/minecraft-server.jar"

dir=build/prod
rm -rf "$dir"
mkdir -p "$dir/mods" "$dir/libs"
cp "$jar" "$dir/mods/"
cp "$vanilla" "$dir/server.jar"
cd "$dir"

fetch() { curl -fsSL --retry 3 -o "$1" "$2"; }
fetch mods/fabric-api.jar "https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/$api/fabric-api-$api.jar"
# The libraries and main class that the official Fabric server launcher uses for this version.
fetch profile.json "https://meta.fabricmc.net/v2/versions/loader/$mc/$loader/server/json"
python3 - > libs.txt <<'PY'
import json
for lib in json.load(open("profile.json"))["libraries"]:
    group, name, version = lib["name"].split(":")
    print(f"{lib['url']}{group.replace('.', '/')}/{name}/{version}/{name}-{version}.jar")
PY
while read -r url; do fetch "libs/$(basename "$url")" "$url"; done < libs.txt
main=$(python3 -c 'import json; print(json.load(open("profile.json"))["mainClass"])')

echo 'eula=true' > eula.txt
cat > server.properties <<'P'
level-type=minecraft\:flat
generate-structures=false
difficulty=normal
online-mode=false
server-ip=127.0.0.1
server-port=0
max-tick-time=-1
pause-when-empty-seconds=-1
P

log=server.log
mkfifo console
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -Xmx1G -Dfabric.gameJarPath=server.jar -cp "$(echo libs/*.jar | tr ' ' ':')" \
    "$main" nogui < console > "$log" 2>&1 &
server=$!
exec 3> console

# Waits until the log contains the text; gives up if the server exits or the time runs out.
seen() {
    local deadline=$((SECONDS + $2))
    until grep -q -- "$1" "$log" 2>/dev/null; do
        kill -0 "$server" 2>/dev/null || return 1
        ((SECONDS < deadline)) || return 1
        sleep 1
    done
}
say() { echo "$1" >&3 2>/dev/null || true; }

hornet='@e[type=minecraft:wither_skeleton,limit=1]'
if seen 'Done (' 300; then
    sleep 2 # console commands typed before the world exists fail in vanilla
    say 'forceload add 4080 4080 4127 4127'
    for _ in $(seq 1 30); do # the chunks take a moment to load
        say 'execute positioned 4096.5 -60 4096.5 run hornet summon'
        seen 'Hornet has arrived' 2 && break
    done
    say 'difficulty peaceful'
    sleep 3
    say "data get entity $hornet Health"
    seen 'has the following entity data' 10 || true
    # With her own model (a release build) the skeleton carries the model's parts as item displays.
    say 'data get entity @e[type=minecraft:item_display,limit=1] item.id'
    sleep 2
fi
say 'stop'
exec 3>&-
status=0
wait "$server" || status=$?

failed=0
check() {
    if eval "$2"; then echo "ok    $1"; else echo "FAIL  $1"; failed=1; fi
}
check "the server stopped cleanly" '[ "$status" = 0 ]'
check "the mod was loaded" 'grep -q -- "- hornet .*+mc$mc" "$log"'
check "/hornet summon works" 'grep -q "Hornet has arrived" "$log"'
check "she is still there, unhurt, in Peaceful" 'grep -q "Hornet has the following entity data: 60.0f" "$log"'
if grep -q 'Hornet is shown with her own model' "$log"; then
    check "her model's parts exist" 'grep -q "has the following entity data: \"minecraft:structure_void\"" "$log"'
fi
if [ "$failed" != 0 ]; then
    echo "Production check failed for Minecraft $mc. Last lines of $dir/$log:"
    tail -n 60 "$log"
    exit 1
fi
echo "Production check passed for Minecraft $mc."
