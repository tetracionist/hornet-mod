#!/usr/bin/env bash
# Checks the client jar from `./gradlew build -Pmc=<version>` without starting a game: that it is the mod
# it claims to be, that the released server jar is nested inside it, and that neither model files nor
# anything of the self-test or the unit tests are in it.
#
#   scripts/client-jar-check.sh 1.21.11
#
# Whether a game client loads the jar and shows her is not something this can tell; it only reads files.
# Run the build first. Needs python3.
set -euo pipefail
cd "$(dirname "$0")/.."
mc=$1
# The newest, if older builds are still around.
client=$(ls -t build/libs/hornet-client-*+mc"$mc".jar 2>/dev/null | head -n 1) || true
if [ -z "$client" ]; then
    echo "There is no client jar for Minecraft $mc in build/libs. Run ./gradlew build -Pmc=$mc first."
    exit 1
fi
python3 - "$mc" "$client" <<'PY'
import io, json, pathlib, sys, zipfile

mc, client_path = sys.argv[1], pathlib.Path(sys.argv[2])
version = client_path.name[len("hornet-client-"):-len(".jar")]
server_path = client_path.with_name(f"hornet-server-{version}.jar")
failed = False


def check(what, passed, detail=""):
    global failed
    print(f"{'ok   ' if passed else 'FAIL '} {what}" + (f": {detail}" if detail and not passed else ""))
    failed = failed or not passed


def files_in(jar):
    return [name for name in jar.namelist() if not name.endswith("/")]


def metadata(jar):
    """The jar's fabric.mod.json, or {} if it has none that can be read."""
    try:
        data = json.loads(jar.read("fabric.mod.json"))
        return data if isinstance(data, dict) else {}
    except (KeyError, ValueError):
        return {}


def namespace(jar):
    """The names the jar's classes use for the game's: 'intermediary' is what an obfuscated game runs."""
    try:
        manifest = jar.read("META-INF/MANIFEST.MF").decode()
    except KeyError:
        return None
    for line in manifest.splitlines():
        if line.startswith("Fabric-Mapping-Namespace:"):
            return line.split(":", 1)[1].strip()
    return None


# The classes of the self-test (src/smoke), the unit tests (src/test), the client test
# (client/src/clientTest) and the fortress test (client/src/fortressTest), as they would be named in a jar.
test_sources = [source.relative_to(root).with_suffix("").as_posix()
                for root in (pathlib.Path("src/smoke/java"), pathlib.Path("src/test/java"),
                             pathlib.Path("client/src/clientTest/java"),
                             pathlib.Path("client/src/fortressTest/java"))
                for source in root.rglob("*.java")]


def test_classes(names):
    """The entries that were compiled from the self-test or the unit tests."""
    return [name for name in names for stem in test_sources
            if name == stem + ".class" or name.startswith(stem + "$")]


print(f"Checking {client_path}")
client = zipfile.ZipFile(client_path)
names = files_in(client)
check("no file is in the client jar twice", len(names) == len(set(names)),
      ", ".join(sorted({name for name in names if names.count(name) > 1})))

# What the mod says about itself.
mod = metadata(client)
check("fabric.mod.json is valid JSON", bool(mod))
check("the mod's id is hornet-client", mod.get("id") == "hornet-client", repr(mod.get("id")))
check("it is for game clients only", mod.get("environment") == "client", repr(mod.get("environment")))
check(f"its version is {version}, for Minecraft {mc}",
      mod.get("version") == version and mod.get("depends", {}).get("minecraft") == mc,
      f"version {mod.get('version')!r}, minecraft {mod.get('depends', {}).get('minecraft')!r}")
entrypoints = [entry for entries in mod.get("entrypoints", {}).values() for entry in entries]
missing = [entry for entry in entrypoints if entry.replace(".", "/") + ".class" not in names]
check("every entrypoint it names is a class in the jar", not missing, ", ".join(missing))

# The server mod, nested: Fabric Loader loads the jars that fabric.mod.json lists under "jars".
nested_names = [entry.get("file") for entry in mod.get("jars", [])]
check("fabric.mod.json names one nested jar", len(nested_names) == 1, repr(nested_names))
nested_bytes = client.read(nested_names[0]) if len(nested_names) == 1 and nested_names[0] in names else None
check("that nested jar is in the client jar", nested_bytes is not None)
if nested_bytes is not None:
    nested = zipfile.ZipFile(io.BytesIO(nested_bytes))
    inner = metadata(nested)
    check("the nested jar is the server mod, id hornet", inner.get("id") == "hornet", repr(inner.get("id")))
    check("it is the version the client mod depends on",
          inner.get("version") == version and mod.get("depends", {}).get("hornet") == version,
          f"nested {inner.get('version')!r}, depends on {mod.get('depends', {}).get('hornet')!r}")
    check(f"it is byte for byte {server_path}",
          server_path.is_file() and server_path.read_bytes() == nested_bytes)
    inner_names = files_in(nested)
    twice = sorted(name for name in set(names) & set(inner_names) if name.endswith(".class"))
    check("no class is in both jars", not twice, ", ".join(twice))
    stray = test_classes(inner_names)
    check("the nested jar has nothing of the self-test or the unit tests", bool(test_sources) and not stray,
          ", ".join(stray) or "found no test sources in src/smoke and src/test to compare with")
    if mc.startswith("1."):
        check("the nested jar uses the names of the obfuscated game", namespace(nested) == "intermediary",
              repr(namespace(nested)))

# What must not be in it. Her model is published as the resource pack only, never inside a jar.
bundled = sorted(name for name in names if name.startswith("assets/"))
check("the client jar carries no model or texture files", not bundled, ", ".join(bundled))
stray = test_classes(names)
check("the client jar has nothing of the self-test or the unit tests", bool(test_sources) and not stray,
      ", ".join(stray) or "found no test sources in src/smoke and src/test to compare with")
if mc.startswith("1."):
    check("the client jar uses the names of the obfuscated game", namespace(client) == "intermediary",
          repr(namespace(client)))

if failed:
    print(f"Client jar check failed for Minecraft {mc}.")
    sys.exit(1)
print(f"Client jar check passed for Minecraft {mc}.")
PY
