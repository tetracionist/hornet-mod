#!/usr/bin/env python3
"""Generate Hornet's resource pack, rig and rest-pose preview scene.

This file is the single source of truth for the character's look.  Running

    python3 tools/pack/make_pack.py

rewrites, deterministically (same bytes on every run):

    src/pack/pack.mcmeta
    src/pack/assets/hornet/models/item/{head,cloak,flap,leg,needle}.json
    src/pack/assets/hornet/textures/item/{head,cloak,flap,leg,needle}.png
    src/pack/assets/hornet/items/{head,cloak,flap,leg,needle}.json
    src/pack/assets/minecraft/models/item/structure_void.json
    src/main/resources/hornet-rig.json
    preview/rest.json

and then runs check_pack.py over the result (non-zero exit status on failure).

Conventions
-----------
Character space: blocks, origin on the ground between her feet, +Y up, she
faces north (-Z) and her right-hand side is +X.  In this file all geometry is
written in *units* of 1/16 block ("U"), again in character space.

Every part is a rigid model with a pivot.  Model files are written relative to
the pivot, which sits at the model centre (8, 8, 8):

    model_coord = 8 + 16 * (point_blocks - pivot_blocks) = 8 + (point_U - pivot_U)

The textures are painted procedurally, texel by texel, from the 3-D position
of each texel, using exactly the game's face/UV orientation rules (see
FACE_CORNERS); render.py implements the same rules independently.
"""

import json
import math
import os
import shutil
import sys
import zlib

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, "..", ".."))
PACK_DIR = os.path.join(ROOT, "src", "pack")
RIG_PATH = os.path.join(ROOT, "src", "main", "resources", "hornet-rig.json")
REST_PATH = os.path.join(ROOT, "preview", "rest.json")

NAMESPACE = "hornet"
PART_NAMES = ("head", "cloak", "flap", "leg", "needle")
CUSTOM_MODEL_DATA = {"head": 7301, "cloak": 7302, "flap": 7303, "leg": 7304, "needle": 7305}
ALLOWED_ANGLES = (-45.0, -22.5, 0.0, 22.5, 45.0)

# ==========================================================================
# A tiny modelling kit
# ==========================================================================

FACES = ("north", "east", "south", "west", "up", "down")

# Per face: the corners top-left, bottom-left, bottom-right, top-right as seen
# from outside the box; each corner picks per axis 0 = "from" or 1 = "to".
# The top-left corner is where (u1, v1) goes.  Same table as the game.
FACE_CORNERS = {
    "north": ((1, 1, 0), (1, 0, 0), (0, 0, 0), (0, 1, 0)),  # left edge = +X side
    "south": ((0, 1, 1), (0, 0, 1), (1, 0, 1), (1, 1, 1)),  # left edge = -X side
    "west": ((0, 1, 0), (0, 0, 0), (0, 0, 1), (0, 1, 1)),  # left edge = -Z side
    "east": ((1, 1, 1), (1, 0, 1), (1, 0, 0), (1, 1, 0)),  # left edge = +Z side
    "up": ((0, 1, 0), (0, 1, 1), (1, 1, 1), (1, 1, 0)),  # left = -X, texture top = -Z
    "down": ((0, 0, 1), (0, 0, 0), (1, 0, 0), (1, 0, 1)),  # left = -X, texture top = +Z
}
MIRROR_FACE = {"north": "north", "south": "south", "up": "up", "down": "down", "east": "west", "west": "east"}

PAINT = "paint"  # the face gets its own texture rectangle, painted texel by texel


def swatch(name):
    """Face mode: map the whole face onto a small shared colour swatch."""
    return "swatch:" + name


class Box:
    """An axis-aligned box in character units, optionally rotated about one axis.

    ``rot`` is (axis, angle_degrees, (ox, oy, oz)) with the origin in character
    units.  ``faces`` overrides the mode of individual faces: PAINT (default),
    swatch(name) or None (face omitted from the model because it can never be
    seen).
    """

    def __init__(self, name, lo, hi, rot=None, faces=None, default=PAINT):
        self.name = name
        self.lo = tuple(float(v) for v in lo)
        self.hi = tuple(float(v) for v in hi)
        for a in range(3):
            if self.hi[a] < self.lo[a]:
                raise ValueError("box %s: from > to on axis %d" % (name, a))
        self.rot = rot
        if rot is not None and float(rot[1]) not in ALLOWED_ANGLES:
            raise ValueError("box %s: rotation angle %r not allowed" % (name, rot[1]))
        self.modes = {f: default for f in FACES}
        if faces:
            for f, mode in faces.items():
                if f not in self.modes:
                    raise ValueError("box %s: unknown face %s" % (name, f))
                self.modes[f] = mode
        self.mirror_of = None
        self.rects = {}  # face -> (x, y, w, h) in texels
        self.flip_u = False

    @property
    def size(self):
        return tuple(self.hi[a] - self.lo[a] for a in range(3))

    def face_units(self, face):
        """(width, height) of a face in units, in texture orientation."""
        dx, dy, dz = self.size
        if face in ("north", "south"):
            return dx, dy
        if face in ("east", "west"):
            return dz, dy
        return dx, dz

    def texel_position(self, face, a, b):
        """Character-space point (unrotated) at fraction a across / b down a face."""
        tl, bl, _br, tr = (
            tuple((self.lo, self.hi)[sel[k]][k] for k in range(3)) for sel in FACE_CORNERS[face]
        )
        return tuple(tl[k] + a * (tr[k] - tl[k]) + b * (bl[k] - tl[k]) for k in range(3))

    def rotated(self, point):
        """Where the element rotation takes a (character-space) point of this box."""
        if self.rot is None or float(self.rot[1]) == 0.0:
            return tuple(point)
        axis, angle, origin = self.rot
        a = math.radians(angle)
        c, s = math.cos(a), math.sin(a)
        x, y, z = (point[k] - origin[k] for k in range(3))
        if axis == "x":
            x, y, z = x, y * c - z * s, y * s + z * c
        elif axis == "y":
            x, y, z = x * c + z * s, y, -x * s + z * c
        else:
            x, y, z = x * c - y * s, x * s + y * c, z
        return (x + origin[0], y + origin[1], z + origin[2])

    def mirrored(self, name):
        """The mirror image across the x = 0 plane, sharing this box's texture."""
        lo = (-self.hi[0], self.lo[1], self.lo[2])
        hi = (-self.lo[0], self.hi[1], self.hi[2])
        rot = None
        if self.rot is not None:
            axis, angle, origin = self.rot
            rot = (axis, angle if axis == "x" else -angle, (-origin[0], origin[1], origin[2]))
        other = Box(name, lo, hi, rot=rot)
        other.mirror_of = self
        other.flip_u = True
        other.modes = {f: self.modes[MIRROR_FACE[f]] for f in FACES}
        return other


class Texel:
    """What a painter gets to know about the texel it is asked to colour."""

    __slots__ = ("box", "face", "i", "j", "w", "h", "x", "y", "z", "rx", "ry", "rz", "swatch")

    def __init__(self, box, face, i, j, w, h, pos, swatch_name=None):
        self.box = box  # Box, or None for a swatch
        self.face = face  # face name, or None for a swatch
        self.i, self.j = i, j  # column from the left, row from the top (seen from outside)
        self.w, self.h = w, h  # face size in texels
        self.x, self.y, self.z = pos  # texel centre, character units, before element rotation
        self.rx, self.ry, self.rz = box.rotated(pos) if box is not None else pos  # ... and after it
        self.swatch = swatch_name


class Part:
    def __init__(self, name, pivot, texture_size, painter, density=2, gap=2, background=(0, 0, 0)):
        self.name = name
        self.pivot = tuple(float(v) for v in pivot)  # character units
        self.texture_size = int(texture_size)
        self.painter = painter
        self.density = density  # texels per unit
        self.gap = gap  # empty texels kept between texture islands (filled by edge bleed)
        self.background = background
        self.boxes = []
        self.swatches = {}  # name -> (x, y, w, h)
        self.swatch_size = 2

    def add(self, box):
        self.boxes.append(box)
        return box

    def add_mirrored(self, box, name):
        return self.add(box.mirrored(name))

    # ----- texture layout -------------------------------------------------

    def layout(self):
        items = []  # (height, width, order, kind, box/None, face/name)
        order = 0
        swatch_names = []
        for box in self.boxes:
            for face in FACES:
                mode = box.modes[face]
                if mode is None:
                    continue
                if mode != PAINT:
                    sw = mode.split(":", 1)[1]
                    if sw not in swatch_names:
                        swatch_names.append(sw)
                    continue
                if box.mirror_of is not None:
                    continue
                wu, hu = box.face_units(face)
                w = max(1, int(round(wu * self.density)))
                h = max(1, int(round(hu * self.density)))
                items.append((h, w, order, "face", box, face))
                order += 1
        for sw in swatch_names:
            items.append((self.swatch_size, self.swatch_size, order, "swatch", None, sw))
            order += 1
        items.sort(key=lambda it: (-it[0], -it[1], it[2]))
        size, gap = self.texture_size, self.gap
        border = max(1, gap // 2)
        x, y, shelf_h = border, border, 0
        for h, w, _order, kind, box, key in items:
            if x + w + border > size:
                x = border
                y += shelf_h + gap
                shelf_h = 0
            if y + h + border > size or x + w + border > size:
                raise ValueError("part %s: texture %dx%d is too small for its faces" % (self.name, size, size))
            if kind == "face":
                box.rects[key] = (x, y, w, h)
            else:
                self.swatches[key] = (x, y, w, h)
            x += w + gap
            shelf_h = max(shelf_h, h)
        self.used_height = y + shelf_h + border

    def face_rect(self, box, face):
        mode = box.modes[face]
        if mode is None:
            return None
        if mode != PAINT:
            return self.swatches[mode.split(":", 1)[1]]
        if box.mirror_of is not None:
            return box.mirror_of.rects[MIRROR_FACE[face]]
        return box.rects[face]

    # ----- painting -------------------------------------------------------

    def paint(self):
        size = self.texture_size
        image = Image.new("RGBA", (size, size), tuple(self.background) + (255,))
        px = image.load()
        owned = {}
        rects = []
        for box in self.boxes:
            if box.mirror_of is not None:
                continue
            for face in FACES:
                if box.modes[face] != PAINT:
                    continue
                x0, y0, w, h = box.rects[face]
                rects.append((x0, y0, w, h))
                for j in range(h):
                    for i in range(w):
                        pos = box.texel_position(face, (i + 0.5) / w, (j + 0.5) / h)
                        colour = self.painter(Texel(box, face, i, j, w, h, pos))
                        px[x0 + i, y0 + j] = _rgba(colour)
                        owned[(x0 + i, y0 + j)] = True
        for name, (x0, y0, w, h) in sorted(self.swatches.items()):
            rects.append((x0, y0, w, h))
            for j in range(h):
                for i in range(w):
                    colour = self.painter(Texel(None, None, i, j, w, h, (0.0, 0.0, 0.0), name))
                    px[x0 + i, y0 + j] = _rgba(colour)
                    owned[(x0 + i, y0 + j)] = True
        # bleed every island one texel outwards so that mip-mapping and UV
        # rounding never pick up the background colour
        bleed = max(1, self.gap // 2)
        for x0, y0, w, h in rects:
            for j in range(-bleed, h + bleed):
                for i in range(-bleed, w + bleed):
                    if 0 <= i < w and 0 <= j < h:
                        continue
                    tx, ty = x0 + i, y0 + j
                    if not (0 <= tx < size and 0 <= ty < size) or (tx, ty) in owned:
                        continue
                    sx = x0 + min(max(i, 0), w - 1)
                    sy = y0 + min(max(j, 0), h - 1)
                    px[tx, ty] = px[sx, sy]
        return image

    # ----- model JSON -----------------------------------------------------

    def model_json(self):
        size = float(self.texture_size)
        elements = []
        for box in self.boxes:
            element = {
                "from": [_num(8.0 + box.lo[a] - self.pivot[a]) for a in range(3)],
                "to": [_num(8.0 + box.hi[a] - self.pivot[a]) for a in range(3)],
            }
            if box.rot is not None and float(box.rot[1]) != 0.0:
                axis, angle, origin = box.rot
                element["rotation"] = {
                    "origin": [_num(8.0 + origin[a] - self.pivot[a]) for a in range(3)],
                    "axis": axis,
                    "angle": _num(angle),
                }
            faces = {}
            for face in FACES:
                rect = self.face_rect(box, face)
                if rect is None:
                    continue
                wu, hu = box.face_units(face)
                if wu <= 0.0 or hu <= 0.0:
                    continue
                x, y, w, h = rect
                u1, v1, u2, v2 = x / size * 16.0, y / size * 16.0, (x + w) / size * 16.0, (y + h) / size * 16.0
                if box.flip_u:
                    u1, u2 = u2, u1
                faces[face] = {"uv": [_num(u1), _num(v1), _num(u2), _num(v2)], "texture": "#0"}
            element["faces"] = faces
            elements.append(element)
        texture = "%s:item/%s" % (NAMESPACE, self.name)
        return {"textures": {"0": texture, "particle": texture}, "elements": elements}


def _rgba(colour):
    if len(colour) == 3:
        return (int(colour[0]), int(colour[1]), int(colour[2]), 255)
    return tuple(int(c) for c in colour)


def _num(value):
    """JSON-friendly number: at most 4 decimals, integers without a fraction."""
    value = round(float(value), 4)
    if value == int(value):
        return int(value)
    return value


# ----- painting helpers -----------------------------------------------------


def hash01(*key):
    """Deterministic pseudo-random number in [0, 1) for a key."""
    return (zlib.crc32(repr(key).encode("utf-8")) & 0xFFFFFFFF) / 4294967296.0


def ramp(colours, t, jitter=0.0, key=None):
    """Pick from a light-to-dark ramp; t = 0 lightest .. 1 darkest."""
    n = len(colours) - 1
    pos = t * n
    if jitter and key is not None:
        pos += (hash01(*key) - 0.5) * 2.0 * jitter
    return colours[min(n, max(0, int(round(pos))))]


def clamp01(v):
    return 0.0 if v < 0.0 else 1.0 if v > 1.0 else v


# ==========================================================================
# The character
# ==========================================================================
# All numbers below are character-space units (1/16 block): x = her right,
# y = up from the ground, z = behind her (she faces -z).

D = 2  # texels per unit: 32 texels per block, twice the vanilla density

# ----- palette (light -> dark) ---------------------------------------------
WHITE = [(252, 252, 254), (240, 241, 244), (224, 227, 232), (204, 208, 216), (180, 185, 195), (152, 158, 170)]
BLACK = [(40, 40, 48), (28, 28, 34), (20, 20, 25), (14, 14, 18)]
RED = [
    (176, 46, 66),
    (156, 41, 60),
    (136, 36, 54),
    (118, 31, 48),
    (100, 27, 42),
    (82, 22, 36),
    (64, 18, 30),
    (48, 14, 24),
]
LINING = [(52, 15, 26), (40, 12, 21), (30, 9, 17)]
STEEL = [
    (214, 216, 224),
    (184, 186, 196),
    (154, 156, 168),
    (126, 128, 142),
    (98, 100, 114),
    (72, 75, 88),
    (52, 56, 66),
]
WRAP = [(92, 86, 92), (64, 60, 68), (44, 42, 50)]

# ----- vertical layout ------------------------------------------------------
HEM_Y = 7.5  # the hem: flaps hinge here, the cloak leans from here
COLLAR_Y0 = HEM_Y + 8.0  # 15.5
COLLAR_Y1 = COLLAR_Y0 + 2.0  # 17.5
COLLAR_HALF = 3.5
NECK_HALF = 1.25
MASK_Y0 = COLLAR_Y1 + 0.75  # 18.25
MASK_W, MASK_H, MASK_D = 6.5, 6.5, 6.0
MASK_Y1 = MASK_Y0 + MASK_H  # 24.75
HIP_Y = 5.0
HIP_X = 1.25
FLAP_LEN = 5.5
NEEDLE_HAND = (4.5, 13.0, -0.5)  # needle grip in the rest pose (her right side)
NEEDLE_REST_PITCH = 20.0


# ----- head -------------------------------------------------------------------

# Black columns per texture row (row 0 = top of the mask), counted from the
# outer edge of the front face / from the front edge of a side face.
EYE_FRONT = {4: 2, 5: 3, 6: 4, 7: 4, 8: 4, 9: 4}
EYE_SIDE = {4: 3, 5: 3, 6: 2, 7: 2, 8: 1, 9: 1}


def paint_head(t):
    if t.swatch is not None:
        return BLACK[2]
    name = t.box.name
    key = (name, t.face, t.i, t.j)
    if name == "neck":
        return ramp(BLACK, 0.6, 0.5, key)
    if name == "mask":
        row = int((MASK_Y1 - t.y) * D)
        if t.face == "north":
            col = int((MASK_W / 2.0 - abs(t.x)) * D)
            if col < EYE_FRONT.get(row, 0):
                return ramp(BLACK, 0.85, 0.4, key)
            shade = 0.12
            if row == 0:
                shade = 0.0
            if row >= 11:
                shade = 0.35
            if row == 12:
                shade = 0.5
            return ramp(WHITE, shade, 0.35, key)
        if t.face in ("east", "west"):
            col = int((t.z + MASK_D / 2.0) * D)
            if col < EYE_SIDE.get(row, 0):
                return ramp(BLACK, 0.85, 0.4, key)
            shade = 0.15 + 0.12 * (t.z + MASK_D / 2.0) / MASK_D
            if row >= 11:
                shade += 0.22
            return ramp(WHITE, shade, 0.35, key)
        if t.face == "south":
            shade = 0.2 + (0.25 if row >= 11 else 0.0) + (0.1 if row >= 12 else 0.0)
            return ramp(WHITE, shade, 0.35, key)
        if t.face == "up":
            return ramp(WHITE, 0.05, 0.35, key)
        # underside: in shadow, darkest around the neck
        r = max(abs(t.x), abs(t.z))
        return ramp(WHITE, 0.95 if r < NECK_HALF + 0.5 else 0.75, 0.3, key)
    # horns
    seg = {"hornA": 0, "hornB": 1, "hornC": 2, "hornD": 3}[name]
    lo, hi = t.box.lo, t.box.hi
    up = (t.y - lo[1]) / max(1e-6, hi[1] - lo[1])  # 0 bottom .. 1 top of this segment
    shade = 0.26 - 0.07 * seg - 0.06 * up
    if t.face == "west":  # the side facing the other horn
        shade += 0.2
    elif t.face == "east":
        shade += 0.05
    elif t.face == "down":
        shade += 0.45
    elif t.face == "up":
        # the game lights these (tilted) tops as fully lit "up" faces; a darker
        # paint keeps them from showing as white bands around the next segment
        shade += 0.5 if seg < len(HORN_SEGMENTS) - 1 else 0.1
    elif t.face == "south":
        shade += 0.08
    if t.face in ("north", "south", "east", "west") and t.j == t.h - 1 and seg > 0:
        shade += 0.14  # a darker ring where the segment grows out of the previous one
    return ramp(WHITE, clamp01(shade), 0.3, key)


# Her right horn as a chain of boxes in the x/y plane: (name, width, height,
# depth, lean) with lean in degrees from vertical, positive = outward.  Each
# box starts HORN_OVERLAP below the top of the previous one, so the horn first
# sweeps outward and then curves back in towards the other horn.
HORN_START = (1.9, 24.0)  # bottom centre of the first box (sunk into the mask)
HORN_Z = 0.5  # the horns sit a little behind the middle of the mask
HORN_OVERLAP = 0.6
HORN_SEGMENTS = (
    ("hornA", 3.0, 3.0, 3.0, 22.5),
    ("hornB", 2.5, 2.6, 2.5, 22.5),
    ("hornC", 2.0, 2.0, 2.0, 0.0),
    ("hornD", 1.5, 2.0, 1.5, -22.5),
)


def build_head():
    part = Part("head", (0.0, COLLAR_Y1, 0.0), 64, paint_head, density=D, background=WHITE[2])
    part.add(
        Box(
            "neck",
            (-NECK_HALF, COLLAR_Y1 - 0.75, -NECK_HALF),
            (NECK_HALF, MASK_Y0 + 0.5, NECK_HALF),
            faces={"up": None, "down": None},
        )
    )
    part.add(Box("mask", (-MASK_W / 2, MASK_Y0, -MASK_D / 2), (MASK_W / 2, MASK_Y1, MASK_D / 2)))
    # her right horn (+x); the left one is its mirror image and shares the texture
    horn = []
    x, y = HORN_START
    for name, w, h, d, lean in HORN_SEGMENTS:
        horn.append(
            Box(
                name,
                (x - w / 2, y, HORN_Z - d / 2),
                (x + w / 2, y + h, HORN_Z + d / 2),
                rot=("z", -lean, (x, y, HORN_Z)) if lean else None,
            )
        )
        sn, cs = math.sin(math.radians(lean)), math.cos(math.radians(lean))
        x, y = x + (h - HORN_OVERLAP) * sn, y + (h - HORN_OVERLAP) * cs
    for box in horn:
        part.add(box)
    for box in horn:
        part.add_mirrored(box, box.name + "_left")
    return part


# ----- cloak ------------------------------------------------------------------
# The cone is a stack of tiers.  Every tier is two identical flat boxes turned
# +22.5 and -22.5 degrees about the vertical axis: together they make an
# eight-cornered outline that is very nearly a hexagon with flat front and
# back (corners at the hexagon's corners, a shallow fold down the middle of
# the front and of the back), which is what a ring of six flaps needs.

# (half length a, half width b) of the boxes, top tier first
TIERS = ((2.5, 1.75), (2.75, 2.0), (3.0, 2.25), (3.25, 2.5), (3.5, 2.75))
TIER_TOPS = (COLLAR_Y0, 14.0, 12.5, 11.0, 9.5)  # top of each tier; the last one ends at the hem
FLAP_RING = 3.4  # distance of the flap hinges from the vertical axis
FLAP_T = 1.0  # flap thickness


def cloak_shade(y):
    """Darkness 0..1 of the cloak cloth by height."""
    t = (y - HEM_Y) / (COLLAR_Y0 - HEM_Y)  # 0 at the hem .. 1 under the collar
    shade = 0.42
    shade -= 0.2 * math.exp(-(((t - 0.58) / 0.2) ** 2))  # soft highlight band
    shade += 0.3 * clamp01((t - 0.82) / 0.18)  # shadow under the collar
    shade += 0.12 * clamp01((0.25 - t) / 0.25)  # a little darker towards the hem
    return shade


def paint_cloak(t):
    if t.swatch == "ledge":
        return RED[5]
    if t.swatch == "under":
        return RED[7]
    if t.swatch == "lining":
        return LINING[1] if (t.i + t.j) % 2 == 0 else LINING[2]
    name = t.box.name
    key = (name, t.face, t.i, t.j)
    if name == "collar":
        if t.face == "up":
            r = max(abs(t.x), abs(t.z))
            if r > COLLAR_HALF - 0.5:
                return ramp(RED, 0.42, 0.5, key)
            if r > COLLAR_HALF - 1.0:
                return ramp(RED, 0.72, 0.5, key)
            if r > COLLAR_HALF - 1.5:
                return LINING[1]
            return LINING[2]
        shade = 0.55
        if t.j == 0:
            shade -= 0.16
        if t.j == t.h - 1:
            shade += 0.2
        return ramp(RED, clamp01(shade), 0.45, key)
    shade = cloak_shade(t.ry)
    return ramp(RED, clamp01(shade), 0.5, key)


def build_cloak():
    part = Part("cloak", (0.0, HEM_Y, 0.0), 64, paint_cloak, density=D, background=RED[5])
    part.add(
        Box(
            "collar",
            (-COLLAR_HALF, COLLAR_Y0, -COLLAR_HALF),
            (COLLAR_HALF, COLLAR_Y1, COLLAR_HALF),
            faces={"down": swatch("under")},
        )
    )
    n = len(TIERS)
    for k, (a, b) in enumerate(TIERS):
        y1 = TIER_TOPS[k]
        y0 = TIER_TOPS[k + 1] - 0.5 if k < n - 1 else HEM_Y  # half a unit tucked into the tier below
        faces = {"up": None if k == 0 else swatch("ledge"), "down": None}
        if k == n - 1:
            faces["down"] = swatch("under")
        box = Box("tier%d" % (k + 1), (-a, y0, -b), (a, y1, b), rot=("y", 22.5, (0.0, y0, 0.0)), faces=faces)
        part.add(box)
        part.add_mirrored(box, "tier%d_b" % (k + 1))
    # what shows under the hem when the flaps fly up: a dark core the legs come out of
    # Its top is cloth-coloured: it closes the small openings between the fold in
    # the front/back of the hem and the tops of the flaps.  It stays inside the
    # ring of flaps (it only reaches into their thickness, never through them).
    part.add(
        Box(
            "core",
            (-2.4, 4.5, -3.3),
            (2.4, HEM_Y, 3.3),
            default=swatch("lining"),
            faces={"up": swatch("ledge")},
        )
    )
    return part


# ----- flap -------------------------------------------------------------------
# Authored as the FRONT flap: hinge (pivot) at the middle of the top inner
# edge, hanging down (-y) on the outside (-z) of the hem.


def paint_flap(t):
    if t.swatch == "lining":
        return LINING[0] if (t.i + t.j) % 2 == 0 else LINING[1]
    if t.swatch == "edge":
        return RED[5]
    name = t.box.name
    key = (name, t.face, t.i, t.j)
    down = (HEM_Y - t.y) / FLAP_LEN  # 0 at the hinge .. 1 at the tip
    half = t.box.size[0] / 2.0
    across = abs(t.x) / half  # 0 centre .. 1 edge
    if t.face == "north":  # the outside
        shade = 0.3 + 0.34 * across ** 1.8
        shade += 0.14 * clamp01((0.18 - down) / 0.18)
        shade += 0.1 * clamp01((down - 0.55) / 0.45)
        if across > 0.86:
            shade += 0.12
        if down > 0.93:
            shade += 0.14
        return ramp(RED, clamp01(shade), 0.5, key)
    if t.face == "south":  # the inside
        return ramp(RED, 0.85 + 0.1 * down, 0.3, key)
    if t.face == "up":
        return ramp(RED, 0.5 + 0.2 * across, 0.4, key)
    if t.face == "down":
        return ramp(RED, 0.9, 0.3, key)
    return ramp(RED, 0.62 + 0.15 * down, 0.4, key)  # the narrow sides


def build_flap():
    part = Part("flap", (0.0, HEM_Y, -FLAP_RING), 32, paint_flap, density=D, gap=1, background=RED[5])
    z_in = -FLAP_RING
    # widths that just close the hexagonal ring at the outer face
    w_top = math.ceil(1.1547 * (FLAP_RING + FLAP_T) * 2.0) / 2.0
    w_low = math.ceil(1.1547 * (FLAP_RING + FLAP_T + 0.5) * 2.0) / 2.0
    part.add(
        Box(
            "flap_upper",
            (-w_top / 2, HEM_Y - 2.5, z_in - FLAP_T),
            (w_top / 2, HEM_Y, z_in),
            faces={"down": swatch("lining")},
        )
    )
    part.add(
        Box(
            "flap_lower",
            (-w_low / 2, HEM_Y - 5.0, z_in - FLAP_T - 0.5),
            (w_low / 2, HEM_Y - 2.5, z_in - 0.5),
            faces={"up": swatch("edge")},
        )
    )
    part.add(
        Box(
            "flap_tip",
            (-w_low / 2 + 0.5, HEM_Y - FLAP_LEN, z_in - FLAP_T - 0.5),
            (w_low / 2 - 0.5, HEM_Y - 5.0, z_in - 0.5),
            faces={"up": None},
        )
    )
    return part


# ----- leg --------------------------------------------------------------------


def paint_leg(t):
    if t.swatch is not None:
        return BLACK[2]
    key = (t.box.name, t.face, t.i, t.j)
    shade = 0.62
    if t.face == "up":
        shade = 0.3
    elif t.face == "north":
        shade = 0.5
    elif t.face == "down":
        shade = 0.95
    return ramp(BLACK, shade, 0.45, key)


def build_leg():
    part = Part("leg", (0.0, HIP_Y, 0.0), 32, paint_leg, density=D, gap=2, background=BLACK[2])
    part.add(Box("leg", (-0.5, 1.0, -0.5), (0.5, HIP_Y, 0.5), faces={"up": None, "down": None}))
    part.add(Box("foot", (-0.5, 0.0, -1.5), (0.5, 1.0, 0.5)))
    return part


# ----- needle -----------------------------------------------------------------
# Authored along z, tip towards -z, ring towards +z, pivot at the grip.


def paint_needle(t):
    if t.swatch is not None:
        return STEEL[3]
    name = t.box.name
    key = (name, t.face, t.i, t.j)
    if name == "grip":
        band = int(math.floor((t.z + 8.0) * D)) % 2
        return ramp(WRAP, 0.25 + 0.5 * band + (0.25 if t.face == "down" else 0.0), 0.3, key)
    shade = 0.36
    if t.face == "up":
        shade = 0.1
    elif t.face == "down":
        shade = 0.72
    elif t.face in ("east", "west"):
        shade = 0.36
        if t.h >= 2 and t.j == 0:
            shade = 0.16
        if t.h >= 3 and t.j == t.h - 1:
            shade = 0.56
    elif t.face == "north":
        shade = 0.2
    elif t.face == "south":
        shade = 0.5
    if name.startswith("ring"):
        shade += 0.08
    if name == "ferrule":
        shade -= 0.1
    return ramp(STEEL, clamp01(shade), 0.3, key)


def build_needle():
    hx, hy, hz = NEEDLE_HAND
    part = Part("needle", NEEDLE_HAND, 64, paint_needle, density=D, gap=2, background=STEEL[3])

    def box(name, x, y, z0, z1, **kw):
        """Box of cross-section x by y centred on the needle axis, from z0 to z1 (relative to the grip)."""
        return part.add(Box(name, (hx - x / 2, hy - y / 2, hz + z0), (hx + x / 2, hy + y / 2, hz + z1), **kw))

    box("blade_a", 0.5, 1.5, -12.0, -2.0)
    box("blade_b", 0.5, 1.0, -19.0, -12.0, faces={"south": None})
    box("blade_c", 0.5, 0.5, -24.0, -19.0, faces={"south": None})
    box("ferrule", 1.0, 2.0, -2.0, -1.25)
    box("grip", 0.75, 0.75, -1.25, 1.0, faces={"north": None, "south": None})
    # the ring, seen from the side: outer 3 x 3, hole 1.5 x 1.5
    t = 0.5  # thickness across (x)
    part.add(Box("ring_front", (hx - t / 2, hy - 1.5, hz + 1.0), (hx + t / 2, hy + 1.5, hz + 1.75)))
    part.add(Box("ring_back", (hx - t / 2, hy - 1.5, hz + 3.25), (hx + t / 2, hy + 1.5, hz + 4.0)))
    part.add(
        Box(
            "ring_top",
            (hx - t / 2, hy + 0.75, hz + 1.75),
            (hx + t / 2, hy + 1.5, hz + 3.25),
            faces={"north": None, "south": None},
        )
    )
    part.add(
        Box(
            "ring_bottom",
            (hx - t / 2, hy - 1.5, hz + 1.75),
            (hx + t / 2, hy - 0.75, hz + 3.25),
            faces={"north": None, "south": None},
        )
    )
    return part


BUILDERS = {"head": build_head, "cloak": build_cloak, "flap": build_flap, "leg": build_leg, "needle": build_needle}


# ==========================================================================
# Rig and rest pose
# ==========================================================================


def _blocks(units):
    return [round(u / 16.0, 6) + 0.0 for u in units]


def rotate_y(point, degrees):
    """Rotate about the vertical axis, positive = counter-clockwise seen from above."""
    a = math.radians(degrees)
    x, y, z = point
    return (x * math.cos(a) + z * math.sin(a), y, -x * math.sin(a) + z * math.cos(a))


def build_rig(parts):
    rig = []

    def entry(name, model, pivot_units, yaw):
        rig.append(
            {
                "name": name,
                "model": model,
                "customModelData": CUSTOM_MODEL_DATA[model],
                "pivot": _blocks(pivot_units),
                "yaw": yaw,
            }
        )

    entry("head", "head", parts["head"].pivot, 0)
    entry("cloak", "cloak", parts["cloak"].pivot, 0)
    for k in range(6):
        yaw = 60 * k
        entry("flap_%d" % k, "flap", rotate_y(parts["flap"].pivot, yaw), yaw)
    # her left is -x in character space
    entry("leg_left", "leg", (-HIP_X, HIP_Y, 0.0), 0)
    entry("leg_right", "leg", (HIP_X, HIP_Y, 0.0), 0)
    entry("needle", "needle", NEEDLE_HAND, 0)
    return {"parts": rig}


def quat_axis(axis, degrees):
    a = math.radians(degrees) / 2.0
    s, c = math.sin(a), math.cos(a)
    q = {"x": (s, 0.0, 0.0, c), "y": (0.0, s, 0.0, c), "z": (0.0, 0.0, s, c)}[axis]
    return [round(v, 6) + 0.0 for v in q]


def build_rest_scene(rig):
    """The rest pose as a render.py scene (display space: she faces +Z)."""
    scene = []
    for entry in rig["parts"]:
        px, py, pz = entry["pivot"]
        # display space = character space turned half a turn about the vertical
        # axis; a yaw about that axis commutes with the half turn, so the rest
        # rotation is simply +yaw about +Y.
        rotation = quat_axis("y", entry["yaw"])
        if entry["name"] == "needle":
            # pointing forward (+Z in display space) and NEEDLE_REST_PITCH degrees down
            rotation = quat_axis("x", NEEDLE_REST_PITCH)
        scene.append(
            {
                "model": entry["model"],
                "translation": [round(-px, 6) + 0.0, py, round(-pz, 6) + 0.0],
                "rotation": rotation,
                "scale": [1, 1, 1],
            }
        )
    return {"parts": scene}


# ==========================================================================
# Writing
# ==========================================================================


def dump_compact(data):
    return json.dumps(data, separators=(",", ":"), ensure_ascii=True)


def dump_model(model):
    """Model JSON with one element per line (stable, diff-friendly)."""
    lines = ["{", '  "textures": %s,' % json.dumps(model["textures"], separators=(", ", ": ")), '  "elements": [']
    rows = ["    " + json.dumps(e, separators=(", ", ": ")) for e in model["elements"]]
    lines.append(",\n".join(rows))
    lines.append("  ]")
    lines.append("}")
    return "\n".join(lines) + "\n"


def dump_parts(data):
    """{"parts": [...]} with one part per line."""
    rows = ["    " + json.dumps(p, separators=(", ", ": ")) for p in data["parts"]]
    return '{\n  "parts": [\n' + ",\n".join(rows) + "\n  ]\n}\n"


def write_text(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as fh:
        fh.write(text)


def generate(verbose=True):
    parts = {name: BUILDERS[name]() for name in PART_NAMES}

    # start from scratch, but only remove what this generator owns
    for owned in (
        os.path.join(PACK_DIR, "assets", NAMESPACE),
        os.path.join(PACK_DIR, "assets", "minecraft", "models", "item", "structure_void.json"),
        os.path.join(PACK_DIR, "pack.mcmeta"),
    ):
        if os.path.isdir(owned):
            shutil.rmtree(owned)
        elif os.path.isfile(owned):
            os.remove(owned)

    write_text(
        os.path.join(PACK_DIR, "pack.mcmeta"),
        dump_compact(
            {
                "pack": {
                    "description": "Hornet's model",
                    "pack_format": 34,
                    "supported_formats": [34, 9999],
                    "min_format": 34,
                    "max_format": 9999,
                }
            }
        )
        + "\n",
    )
    assets = os.path.join(PACK_DIR, "assets", NAMESPACE)
    for name in PART_NAMES:
        part = parts[name]
        part.layout()
        texture = part.paint()
        os.makedirs(os.path.join(assets, "textures", "item"), exist_ok=True)
        texture.save(os.path.join(assets, "textures", "item", name + ".png"), format="PNG", optimize=False)
        write_text(os.path.join(assets, "models", "item", name + ".json"), dump_model(part.model_json()))
        write_text(
            os.path.join(assets, "items", name + ".json"),
            dump_compact({"model": {"type": "minecraft:model", "model": "%s:item/%s" % (NAMESPACE, name)}}) + "\n",
        )
        if verbose:
            print(
                "  %-6s %2d elements, texture %dx%d (%d rows used)"
                % (name, len(part.boxes), part.texture_size, part.texture_size, part.used_height)
            )
    overrides = [
        {"predicate": {"custom_model_data": CUSTOM_MODEL_DATA[name]}, "model": "%s:item/%s" % (NAMESPACE, name)}
        for name in sorted(PART_NAMES, key=lambda n: CUSTOM_MODEL_DATA[n])
    ]
    write_text(
        os.path.join(PACK_DIR, "assets", "minecraft", "models", "item", "structure_void.json"),
        dump_compact(
            {
                "parent": "minecraft:item/generated",
                "textures": {"layer0": "minecraft:item/structure_void"},
                "overrides": overrides,
            }
        )
        + "\n",
    )
    rig = build_rig(parts)
    write_text(RIG_PATH, dump_parts(rig))
    write_text(REST_PATH, dump_parts(build_rest_scene(rig)))
    return parts


def main(argv=None):
    print("generating pack in %s" % PACK_DIR)
    generate()
    sys.path.insert(0, HERE)
    import check_pack

    problems = check_pack.check(PACK_DIR, RIG_PATH, REST_PATH)
    if problems:
        print("VALIDATION FAILED:", file=sys.stderr)
        for line in problems:
            print("  - " + line, file=sys.stderr)
        return 1
    print("validation ok")
    return 0


if __name__ == "__main__":
    sys.exit(main())
