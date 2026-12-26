#!/usr/bin/env python3
"""Validate the generated Hornet resource pack against the format's hard limits.

    python3 tools/pack/check_pack.py [pack dir] [rig json] [rest scene json]

Exits with status 1 and a list of problems if anything is wrong.  It reads the
files from disk only (it shares no code with make_pack.py), so it also
catches hand edits.  The limits are the ones every Minecraft version from
1.21.1 to 26.x accepts:

* every element "from"/"to" coordinate within [-16, 32];
* at most one element rotation, about one axis, angle in -45/-22.5/0/22.5/45;
* face UVs within 0..16, face rotation one of 0/90/180/270;
* textures are square power-of-two PNGs (32 or 64) referenced as
  hornet:item/<name> and present in assets/hornet/textures/item/;
* no "display" and no "overrides" in the hornet models, a modest element count;
* the three ways of selecting a model exist and agree: assets/hornet/items/*.json
  (1.21.4+), assets/hornet/models/item/*.json (1.21.2/3) and the
  custom_model_data overrides on minecraft:structure_void (1.21.1);
* pack.mcmeta declares formats 34..9999 in both the old and the new style;
* the rig lists the eleven parts the Java side expects and the rest scene
  matches the rig.
"""

import json
import math
import os
import struct
import sys

NAMES = ("head", "cloak", "flap", "leg", "needle")
CUSTOM_MODEL_DATA = {"head": 7301, "cloak": 7302, "flap": 7303, "leg": 7304, "needle": 7305}
RIG_PARTS = (
    ("head", "head"),
    ("cloak", "cloak"),
    ("flap_0", "flap"),
    ("flap_1", "flap"),
    ("flap_2", "flap"),
    ("flap_3", "flap"),
    ("flap_4", "flap"),
    ("flap_5", "flap"),
    ("leg_left", "leg"),
    ("leg_right", "leg"),
    ("needle", "needle"),
)
FACE_NAMES = ("down", "up", "north", "south", "west", "east")
ALLOWED_ANGLES = (-45.0, -22.5, 0.0, 22.5, 45.0)
ALLOWED_TEXTURE_SIZES = (32, 64)
COORD_MIN, COORD_MAX = -16.0, 32.0
MAX_ELEMENTS = 14  # "roughly a dozen or fewer"
EXPECTED_MCMETA = {
    "pack": {
        "description": "Hornet's model",
        "pack_format": 34,
        "supported_formats": [34, 9999],
        "min_format": 34,
        "max_format": 9999,
    }
}


def _is_number(value):
    return isinstance(value, (int, float)) and not isinstance(value, bool) and math.isfinite(value)


def _load_json(path, problems):
    if not os.path.isfile(path):
        problems.append("missing file: %s" % path)
        return None
    try:
        with open(path, "r", encoding="utf-8") as fh:
            return json.load(fh)
    except (ValueError, OSError) as exc:
        problems.append("%s: not valid JSON (%s)" % (path, exc))
        return None


def _png_info(path):
    """(width, height, colour_type, bit_depth) from the PNG header, or None."""
    with open(path, "rb") as fh:
        head = fh.read(33)
    if len(head) < 33 or head[:8] != b"\x89PNG\r\n\x1a\n" or head[12:16] != b"IHDR":
        return None
    width, height, depth, colour = struct.unpack(">IIBB", head[16:26])
    return width, height, colour, depth


def check_texture(path, where, problems):
    if not os.path.isfile(path):
        problems.append("%s: missing texture file %s" % (where, path))
        return None
    info = _png_info(path)
    if info is None:
        problems.append("%s: %s is not a PNG" % (where, path))
        return None
    width, height, _colour, _depth = info
    if width != height:
        problems.append("%s: texture %s is not square (%dx%d)" % (where, path, width, height))
    if width & (width - 1) or height & (height - 1):
        problems.append("%s: texture %s size %dx%d is not a power of two" % (where, path, width, height))
    if width not in ALLOWED_TEXTURE_SIZES or height not in ALLOWED_TEXTURE_SIZES:
        problems.append(
            "%s: texture %s size %dx%d is not one of %s" % (where, path, width, height, list(ALLOWED_TEXTURE_SIZES))
        )
    return width, height


def check_model(pack_dir, name, problems):
    path = os.path.join(pack_dir, "assets", "hornet", "models", "item", name + ".json")
    model = _load_json(path, problems)
    if model is None:
        return
    where = "model %s" % name
    if not isinstance(model, dict):
        problems.append("%s: top level is not an object" % where)
        return
    for forbidden in ("display", "overrides"):
        if forbidden in model:
            problems.append('%s: must not have a "%s" section' % (where, forbidden))
    for key in model:
        if key not in ("textures", "elements", "parent", "display", "overrides"):
            problems.append("%s: unexpected key %r" % (where, key))
    if "parent" in model:
        problems.append("%s: must not depend on a parent model" % where)

    textures = model.get("textures")
    sizes = {}
    if not isinstance(textures, dict) or not textures:
        problems.append('%s: missing "textures"' % where)
        textures = {}
    expected_ref = "hornet:item/%s" % name
    for key, ref in textures.items():
        if ref != expected_ref:
            problems.append("%s: texture %r is %r, expected %r" % (where, key, ref, expected_ref))
            continue
        tex_path = os.path.join(pack_dir, "assets", "hornet", "textures", "item", name + ".png")
        sizes[key] = check_texture(tex_path, where, problems)

    elements = model.get("elements")
    if not isinstance(elements, list) or not elements:
        problems.append('%s: missing or empty "elements"' % where)
        return
    if len(elements) > MAX_ELEMENTS:
        problems.append("%s: %d elements, more than the %d allowed" % (where, len(elements), MAX_ELEMENTS))
    for index, element in enumerate(elements):
        ewhere = "%s element %d" % (where, index)
        if not isinstance(element, dict):
            problems.append("%s: not an object" % ewhere)
            continue
        for key in element:
            if key not in ("from", "to", "rotation", "faces"):
                problems.append("%s: unexpected key %r" % (ewhere, key))
        corners = {}
        for key in ("from", "to"):
            value = element.get(key)
            if not (isinstance(value, list) and len(value) == 3 and all(_is_number(v) for v in value)):
                problems.append('%s: "%s" must be three numbers' % (ewhere, key))
                continue
            corners[key] = value
            for axis, v in zip("xyz", value):
                if v < COORD_MIN or v > COORD_MAX:
                    problems.append(
                        '%s: "%s" %s = %s is outside [%g, %g]' % (ewhere, key, axis, v, COORD_MIN, COORD_MAX)
                    )
        if len(corners) == 2:
            flat = 0
            for axis in range(3):
                if corners["from"][axis] > corners["to"][axis]:
                    problems.append('%s: "from" is greater than "to" on axis %s' % (ewhere, "xyz"[axis]))
                if corners["from"][axis] == corners["to"][axis]:
                    flat += 1
            if flat > 1:
                problems.append("%s: degenerate box (flat on %d axes)" % (ewhere, flat))
        rotation = element.get("rotation")
        if rotation is not None:
            if not isinstance(rotation, dict):
                problems.append('%s: "rotation" is not an object' % ewhere)
            else:
                for key in rotation:
                    if key not in ("origin", "axis", "angle", "rescale"):
                        problems.append('%s: rotation has unsupported key %r (one axis only)' % (ewhere, key))
                origin = rotation.get("origin")
                if not (isinstance(origin, list) and len(origin) == 3 and all(_is_number(v) for v in origin)):
                    problems.append('%s: rotation "origin" must be three numbers' % ewhere)
                if rotation.get("axis") not in ("x", "y", "z"):
                    problems.append('%s: rotation "axis" must be x, y or z' % ewhere)
                angle = rotation.get("angle")
                if not _is_number(angle) or float(angle) not in ALLOWED_ANGLES:
                    problems.append(
                        '%s: rotation "angle" %r is not one of -45, -22.5, 0, 22.5, 45' % (ewhere, angle)
                    )
                if "rescale" in rotation and not isinstance(rotation["rescale"], bool):
                    problems.append('%s: rotation "rescale" must be a boolean' % ewhere)
        faces = element.get("faces")
        if not isinstance(faces, dict) or not faces:
            problems.append('%s: missing or empty "faces"' % ewhere)
            continue
        for face_name, face in faces.items():
            fwhere = "%s face %s" % (ewhere, face_name)
            if face_name not in FACE_NAMES:
                problems.append("%s: unknown face name" % fwhere)
                continue
            if not isinstance(face, dict):
                problems.append("%s: not an object" % fwhere)
                continue
            for key in face:
                if key not in ("uv", "texture", "rotation"):
                    problems.append("%s: unexpected key %r" % (fwhere, key))
            uv = face.get("uv")
            if not (isinstance(uv, list) and len(uv) == 4 and all(_is_number(v) for v in uv)):
                problems.append('%s: "uv" must be four numbers' % fwhere)
                uv = None
            else:
                for v in uv:
                    if v < 0.0 or v > 16.0:
                        problems.append('%s: "uv" value %s is outside 0..16' % (fwhere, v))
                if uv[0] == uv[2] or uv[1] == uv[3]:
                    problems.append('%s: "uv" rectangle is empty' % fwhere)
            texture = face.get("texture")
            if not (isinstance(texture, str) and texture.startswith("#") and texture[1:] in textures):
                problems.append('%s: "texture" %r does not name a texture variable of the model' % (fwhere, texture))
            elif uv is not None and sizes.get(texture[1:]):
                width, height = sizes[texture[1:]]
                for v, size in ((uv[0], width), (uv[2], width), (uv[1], height), (uv[3], height)):
                    texels = v / 16.0 * size
                    if abs(texels - round(texels)) > 1e-3:
                        problems.append('%s: "uv" value %s does not fall on a texel boundary' % (fwhere, v))
            if face.get("rotation", 0) not in (0, 90, 180, 270):
                problems.append('%s: face "rotation" must be 0, 90, 180 or 270' % fwhere)


def check_selectors(pack_dir, problems):
    for name in NAMES:
        path = os.path.join(pack_dir, "assets", "hornet", "items", name + ".json")
        data = _load_json(path, problems)
        expected = {"model": {"type": "minecraft:model", "model": "hornet:item/%s" % name}}
        if data is not None and data != expected:
            problems.append("%s: expected exactly %s" % (path, json.dumps(expected)))
    path = os.path.join(pack_dir, "assets", "minecraft", "models", "item", "structure_void.json")
    data = _load_json(path, problems)
    if data is not None:
        expected = {
            "parent": "minecraft:item/generated",
            "textures": {"layer0": "minecraft:item/structure_void"},
            "overrides": [
                {"predicate": {"custom_model_data": CUSTOM_MODEL_DATA[name]}, "model": "hornet:item/%s" % name}
                for name in sorted(NAMES, key=lambda n: CUSTOM_MODEL_DATA[n])
            ],
        }
        if data != expected:
            problems.append("%s: expected exactly %s" % (path, json.dumps(expected)))
    path = os.path.join(pack_dir, "pack.mcmeta")
    data = _load_json(path, problems)
    if data is not None and data != EXPECTED_MCMETA:
        problems.append("%s: expected exactly %s" % (path, json.dumps(EXPECTED_MCMETA)))


def check_no_strays(pack_dir, problems):
    expected = set()
    for name in NAMES:
        expected.add(os.path.join("models", "item", name + ".json"))
        expected.add(os.path.join("textures", "item", name + ".png"))
        expected.add(os.path.join("items", name + ".json"))
    base = os.path.join(pack_dir, "assets", "hornet")
    for folder, _dirs, files in os.walk(base):
        for filename in files:
            rel = os.path.relpath(os.path.join(folder, filename), base)
            if rel not in expected:
                problems.append("unexpected file in assets/hornet: %s" % rel)


def check_rig(rig_path, rest_path, problems):
    rig = _load_json(rig_path, problems)
    if rig is None:
        return
    parts = rig.get("parts") if isinstance(rig, dict) else None
    if not isinstance(parts, list):
        problems.append('%s: missing "parts" list' % rig_path)
        return
    names = [p.get("name") if isinstance(p, dict) else None for p in parts]
    if names != [n for n, _m in RIG_PARTS]:
        problems.append("%s: parts must be exactly %s, found %s" % (rig_path, [n for n, _m in RIG_PARTS], names))
        return
    by_name = {}
    for part, (name, model) in zip(parts, RIG_PARTS):
        where = "%s part %s" % (rig_path, name)
        if set(part.keys()) != {"name", "model", "customModelData", "pivot", "yaw"}:
            problems.append("%s: keys must be name, model, customModelData, pivot, yaw" % where)
            continue
        if part["model"] != model:
            problems.append("%s: model must be %r" % (where, model))
        if part["customModelData"] != CUSTOM_MODEL_DATA[model]:
            problems.append("%s: customModelData must be %d" % (where, CUSTOM_MODEL_DATA[model]))
        pivot = part["pivot"]
        if not (isinstance(pivot, list) and len(pivot) == 3 and all(_is_number(v) for v in pivot)):
            problems.append("%s: pivot must be three numbers" % where)
            continue
        if not _is_number(part["yaw"]):
            problems.append("%s: yaw must be a number" % where)
            continue
        by_name[name] = part
    if len(by_name) != len(RIG_PARTS):
        return
    # flaps: yaw 60k, pivot = front pivot turned by the same angle (an ellipse
    # is tolerated: same angle, radius may differ between x and z)
    front = by_name["flap_0"]["pivot"]
    if abs(front[0]) > 1e-6 or front[2] >= 0:
        problems.append("%s: flap_0 must be the front flap (x = 0, z < 0)" % rig_path)
    for k in range(6):
        part = by_name["flap_%d" % k]
        if part["yaw"] != 60 * k:
            problems.append("%s: flap_%d yaw must be %d" % (rig_path, k, 60 * k))
        a = math.radians(60 * k)
        ex, ez = front[2] * math.sin(a), front[2] * math.cos(a)
        px, py, pz = part["pivot"]
        if abs(py - front[1]) > 1e-6:
            problems.append("%s: flap_%d is not at the hem height" % (rig_path, k))
        # same direction from the axis as the rotated front pivot
        if (px * ex + pz * ez) <= 0 or abs(px * ez - pz * ex) > 1e-3 * max(1e-6, abs(front[2])):
            if not (abs(px - ex) < 1e-4 and abs(pz - ez) < 1e-4):
                problems.append("%s: flap_%d pivot is not the front pivot turned by its yaw" % (rig_path, k))
    for name in ("head", "cloak", "leg_left", "leg_right", "needle"):
        if by_name[name]["yaw"] != 0:
            problems.append("%s: %s yaw must be 0" % (rig_path, name))
    if by_name["leg_left"]["pivot"][0] >= 0 or by_name["leg_right"]["pivot"][0] <= 0:
        problems.append("%s: leg_left must be at -x and leg_right at +x (her right is +x)" % rig_path)
    if by_name["needle"]["pivot"][0] <= 0:
        problems.append("%s: the needle hand must be on her right side (+x)" % rig_path)

    if rest_path is None:
        return
    rest = _load_json(rest_path, problems)
    if rest is None:
        return
    scene = rest.get("parts") if isinstance(rest, dict) else None
    if not isinstance(scene, list) or len(scene) != len(parts):
        problems.append("%s: must list one scene part per rig part" % rest_path)
        return
    for entry, part in zip(scene, parts):
        where = "%s part %s" % (rest_path, part["name"])
        if not isinstance(entry, dict) or set(entry.keys()) != {"model", "translation", "rotation", "scale"}:
            problems.append("%s: keys must be model, translation, rotation, scale" % where)
            continue
        if entry["model"] != part["model"]:
            problems.append("%s: model must be %r" % (where, part["model"]))
        px, py, pz = part["pivot"]
        want = [-px, py, -pz]
        got = entry["translation"]
        if not (isinstance(got, list) and len(got) == 3 and all(abs(g - w) < 1e-5 for g, w in zip(got, want))):
            problems.append("%s: translation must be (-px, py, -pz) = %s" % (where, want))
        q = entry["rotation"]
        if not (isinstance(q, list) and len(q) == 4 and all(_is_number(v) for v in q)):
            problems.append("%s: rotation must be [qx, qy, qz, qw]" % where)
        elif abs(math.sqrt(sum(v * v for v in q)) - 1.0) > 1e-4:
            problems.append("%s: rotation quaternion is not normalised" % where)
        elif part["name"] != "needle":
            half = math.radians(part["yaw"]) / 2.0
            want_q = [0.0, math.sin(half), 0.0, math.cos(half)]
            if not all(abs(g - w) < 1e-5 for g, w in zip(q, want_q)):
                problems.append("%s: rest rotation must be +yaw about +Y = %s" % (where, want_q))
        if entry["scale"] != [1, 1, 1]:
            problems.append("%s: scale must be [1, 1, 1]" % where)


def check(pack_dir, rig_path=None, rest_path=None):
    """Return a list of problems (empty when everything is fine)."""
    problems = []
    for name in NAMES:
        check_model(pack_dir, name, problems)
    check_selectors(pack_dir, problems)
    if os.path.isdir(os.path.join(pack_dir, "assets", "hornet")):
        check_no_strays(pack_dir, problems)
    if rig_path is not None:
        check_rig(rig_path, rest_path, problems)
    return problems


def main(argv=None):
    argv = list(sys.argv[1:] if argv is None else argv)
    here = os.path.dirname(os.path.abspath(__file__))
    root = os.path.normpath(os.path.join(here, "..", ".."))
    pack_dir = argv[0] if len(argv) > 0 else os.path.join(root, "src", "pack")
    rig_path = argv[1] if len(argv) > 1 else os.path.join(root, "src", "main", "resources", "hornet-rig.json")
    rest_path = argv[2] if len(argv) > 2 else os.path.join(root, "preview", "rest.json")
    if not os.path.isfile(rest_path):
        rest_path = None
    problems = check(pack_dir, rig_path, rest_path)
    if problems:
        print("pack check FAILED (%d problems):" % len(problems), file=sys.stderr)
        for line in problems:
            print("  - " + line, file=sys.stderr)
        return 1
    print("pack check ok: %s" % pack_dir)
    return 0


if __name__ == "__main__":
    sys.exit(main())
