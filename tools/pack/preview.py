#!/usr/bin/env python3
"""Render the standard previews of Hornet's model into preview/.

    python3 tools/pack/preview.py            # all previews + contact sheet
    python3 tools/pack/preview.py --quick    # the contact sheet only, smaller

Outputs (preview/):

    rest_front.png          yaw    0  pitch  0   her front (she faces +Z in display space)
    rest_back.png           yaw  180  pitch  0
    rest_left.png           yaw   90  pitch  0   camera on HER left-hand side (+X)
    rest_right.png          yaw  -90  pitch  0   camera on HER right-hand side (-X)
    rest_threequarter.png   yaw   30  pitch 15   like the standing reference screenshot
    rest_top.png            yaw    0  pitch 90   straight down; her front points to the bottom
    action.json             an action pose built from the rig (see action_scene below)
    action_front.png        yaw   20  pitch  5
    action_side.png         yaw  110  pitch 10
    sheet.png               everything on one contact sheet

It also shows how to use render.py as a library and how a pose is composed
from the rig file with the conventions the Java side has to follow.
"""

import json
import math
import os
import sys

from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, "..", ".."))
sys.path.insert(0, HERE)

import render  # noqa: E402

PACK_DIR = os.path.join(ROOT, "src", "pack")
RIG_PATH = os.path.join(ROOT, "src", "main", "resources", "hornet-rig.json")
PREVIEW_DIR = os.path.join(ROOT, "preview")

SHEET_BACKGROUND = (104, 122, 142)
LABEL_COLOUR = (255, 255, 255)


# ---------------------------------------------------------------------------
# quaternion helpers ([x, y, z, w], right-handed, v' = q v q^-1)
# ---------------------------------------------------------------------------


def q_axis(axis, degrees):
    a = math.radians(degrees) / 2.0
    s, c = math.sin(a), math.cos(a)
    return {"x": (s, 0.0, 0.0, c), "y": (0.0, s, 0.0, c), "z": (0.0, 0.0, s, c)}[axis]


def q_mul(a, b):
    """Rotation b first, then a."""
    ax, ay, az, aw = a
    bx, by, bz, bw = b
    return (
        aw * bx + ax * bw + ay * bz - az * by,
        aw * by - ax * bz + ay * bw + az * bx,
        aw * bz + ax * by - ay * bx + az * bw,
        aw * bw - ax * bx - ay * by - az * bz,
    )


def q_rotate(q, v):
    m = render.quat_rotate_matrix(q)
    return tuple(float(sum(m[r][c] * v[c] for c in range(3))) for r in range(3))


def _round(values):
    return [round(float(v), 6) + 0.0 for v in values]


# ---------------------------------------------------------------------------
# posing from the rig (display space: she faces +Z, her right is -X)
# ---------------------------------------------------------------------------


def load_rig(path=RIG_PATH):
    with open(path, "r", encoding="utf-8") as fh:
        return json.load(fh)["parts"]


def pose_scene(
    rig,
    root=(0.0, 0.0, 0.0),
    lean=0.0,
    head_pitch=0.0,
    head_yaw=0.0,
    flap_swing=(0, 0, 0, 0, 0, 0),
    leg_swing=(0.0, 0.0),
    needle_translation=None,
    needle_rotation=None,
):
    """Compose a scene from the rig.

    Display space is character space turned half a turn about the vertical
    axis, so a rig pivot (px, py, pz) rests at (-px, py, -pz).

    * ``lean``: the cloak (with head and flap hinges attached) leans forward by
      this many degrees about the hem centre: rotation +lean about +X.
    * ``head_pitch`` > 0 nods down (+ about +X), ``head_yaw`` > 0 turns the
      head to her left (+ about +Y); both about the head pivot.
    * ``flap_swing[k]`` > 0 swings flap k outward/upward about its hinge:
      Q = Q_cloak * rotY(yaw_k) * rotX(-swing).
    * ``leg_swing`` = (left, right), > 0 swings the foot forward:
      Q = rotX(-swing) about the hip.
    * the needle is free: translation of its grip and rotation; the model's
      tip points to +Z in display space when the rotation is identity.
    """
    rest = {p["name"]: (-p["pivot"][0], p["pivot"][1], -p["pivot"][2]) for p in rig}
    yaw = {p["name"]: p["yaw"] for p in rig}
    model = {p["name"]: p["model"] for p in rig}
    q_cloak = q_axis("x", lean)
    hem = rest["cloak"]

    def on_cloak(name):
        offset = tuple(rest[name][i] - hem[i] for i in range(3))
        moved = q_rotate(q_cloak, offset)
        return tuple(root[i] + hem[i] + moved[i] for i in range(3))

    parts = []

    def emit(name, translation, rotation):
        parts.append(
            {
                "model": model[name],
                "translation": _round(translation),
                "rotation": _round(rotation),
                "scale": [1, 1, 1],
            }
        )

    for p in rig:
        name = p["name"]
        if name == "head":
            q = q_mul(q_cloak, q_mul(q_axis("y", head_yaw), q_axis("x", head_pitch)))
            emit(name, on_cloak(name), q)
        elif name == "cloak":
            emit(name, on_cloak(name), q_cloak)
        elif name.startswith("flap_"):
            k = int(name.split("_")[1])
            q = q_mul(q_cloak, q_mul(q_axis("y", yaw[name]), q_axis("x", -flap_swing[k])))
            emit(name, on_cloak(name), q)
        elif name.startswith("leg_"):
            swing = leg_swing[0] if name == "leg_left" else leg_swing[1]
            emit(name, tuple(root[i] + rest[name][i] for i in range(3)), q_axis("x", -swing))
        elif name == "needle":
            t = needle_translation if needle_translation is not None else tuple(
                root[i] + rest[name][i] for i in range(3)
            )
            q = needle_rotation if needle_rotation is not None else q_axis("x", 20.0)
            emit(name, t, q)
    return {"parts": parts}


def action_scene(rig):
    """A leaping strike: flaps flying, legs apart, needle held out to her right."""
    # needle: tip towards her right (-X), a little forward and upward
    needle_q = q_mul(q_axis("z", -12.0), q_mul(q_axis("y", -78.0), q_axis("x", 0.0)))
    return pose_scene(
        rig,
        root=(0.0, 0.22, 0.0),
        lean=14.0,
        head_pitch=-8.0,
        head_yaw=10.0,
        flap_swing=(38.0, 72.0, 58.0, 30.0, 66.0, 50.0),
        leg_swing=(34.0, -26.0),
        needle_translation=(-0.36, 1.16, 0.16),
        needle_rotation=needle_q,
    )


# ---------------------------------------------------------------------------
# views and the contact sheet
# ---------------------------------------------------------------------------

# name -> (yaw, pitch, picture width in blocks, centre)
REST_VIEWS = (
    ("rest_front", 0.0, 0.0, 1.5, (0.0, 1.0, 0.0)),
    ("rest_back", 180.0, 0.0, 1.5, (0.0, 1.0, 0.0)),
    ("rest_threequarter", 30.0, 15.0, 2.1, (0.0, 1.0, 0.25)),
    ("rest_left", 90.0, 0.0, 2.5, (0.0, 1.0, 0.6)),
    ("rest_right", -90.0, 0.0, 2.5, (0.0, 1.0, 0.6)),
    ("rest_top", 0.0, 90.0, 2.3, (0.0, 1.0, 0.45)),
)
ACTION_VIEWS = (
    ("action_front", 20.0, 5.0, 3.3, (-0.55, 1.05, 0.0)),
    ("action_side", 110.0, 10.0, 2.6, (-0.3, 1.05, 0.0)),
)
SPAN = 2.4  # picture height in blocks for every tile


def render_view(scene, yaw, pitch, width_blocks, center, pixels_per_block, supersample=3):
    height = int(round(SPAN * pixels_per_block))
    width = int(round(width_blocks * pixels_per_block))
    return render.render_scene(
        PACK_DIR,
        scene,
        yaw=yaw,
        pitch=pitch,
        size=height,
        width=width,
        span=SPAN,
        center=center,
        supersample=supersample,
    )


def contact_sheet(tiles, rows, background=SHEET_BACKGROUND, margin=14, label_height=22):
    """tiles: {name: image}; rows: list of lists of names.  Returns an RGB image."""
    font = ImageFont.load_default()
    row_sizes = []
    for row in rows:
        width = sum(tiles[name].width for name in row) + margin * (len(row) + 1)
        height = max(tiles[name].height for name in row) + label_height + margin
        row_sizes.append((width, height))
    sheet_w = max(w for w, _h in row_sizes)
    sheet_h = sum(h for _w, h in row_sizes) + margin
    sheet = Image.new("RGBA", (sheet_w, sheet_h), background + (255,))
    draw = ImageDraw.Draw(sheet)
    y = margin
    for row, (row_w, row_h) in zip(rows, row_sizes):
        x = margin + (sheet_w - row_w) // 2
        for name in row:
            tile = tiles[name]
            draw.text((x + 2, y), name, fill=LABEL_COLOUR, font=font)
            sheet.alpha_composite(tile, (x, y + label_height))
            x += tile.width + margin
        y += row_h
    return sheet.convert("RGB")


def main(argv=None):
    argv = list(sys.argv[1:] if argv is None else argv)
    quick = "--quick" in argv
    os.makedirs(PREVIEW_DIR, exist_ok=True)
    rig = load_rig()
    rest = render.load_scene(os.path.join(PREVIEW_DIR, "rest.json"))
    action = action_scene(rig)
    with open(os.path.join(PREVIEW_DIR, "action.json"), "w", encoding="utf-8", newline="\n") as fh:
        rows = ["    " + json.dumps(p, separators=(", ", ": ")) for p in action["parts"]]
        fh.write('{\n  "parts": [\n' + ",\n".join(rows) + "\n  ]\n}\n")

    ppb = 150 if quick else 230
    tiles = {}
    for name, yaw, pitch, width_blocks, center in REST_VIEWS:
        tiles[name] = render_view(rest, yaw, pitch, width_blocks, center, ppb, 2 if quick else 3)
    for name, yaw, pitch, width_blocks, center in ACTION_VIEWS:
        tiles[name] = render_view(action, yaw, pitch, width_blocks, center, ppb, 2 if quick else 3)
    if not quick:
        for name, tile in tiles.items():
            tile.save(os.path.join(PREVIEW_DIR, name + ".png"))
    sheet = contact_sheet(
        tiles,
        [
            ["rest_front", "rest_back", "rest_threequarter", "rest_top"],
            ["rest_left", "rest_right", "action_side"],
            ["action_front"],
        ],
    )
    sheet.save(os.path.join(PREVIEW_DIR, "sheet_quick.png" if quick else "sheet.png"))
    print("wrote previews to %s" % PREVIEW_DIR)
    return 0


if __name__ == "__main__":
    sys.exit(main())
