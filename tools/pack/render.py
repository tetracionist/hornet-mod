#!/usr/bin/env python3
"""Offline preview renderer for the Hornet resource pack.

It draws a *scene* (a list of item-display parts, each with the translation,
rotation quaternion and scale the server would send) with the same conventions
the game uses for ``item_display`` entities, so the pictures can stand in for
the game when nobody can look at the game.

    render.py <pack dir> <scene.json> <out.png> [--yaw DEG] [--pitch DEG] [--size PX]

Scene file::

    {"parts":[{"model":"head","translation":[x,y,z],"rotation":[qx,qy,qz,qw],"scale":[sx,sy,sz]}, ...]}

How a part is drawn (identical to the game's item display)
----------------------------------------------------------
A model point ``p`` (0..16 model units) ends up at

    world = T + rotate(Q, S * rotY180((p - 8) / 16))

``rotY180`` is the half turn (x, y, z) -> (-x, y, -z) the item display renderer
applies to every item.  Models are authored facing north (-Z); in the world /
display space used here the character therefore faces +Z and her right-hand
side is -X.

Model conventions (same as the game's block-model JSON)
-------------------------------------------------------
* ``elements`` with ``from``/``to`` in 1/16 block units; one optional
  ``rotation`` {origin, axis, angle[, rescale]} per element, right-handed
  about the positive axis.
* Face UVs: ``uv`` = [u1, v1, u2, v2] in 0..16 units of the whole texture,
  (u1, v1) being the corner that is top-left when the face is looked at from
  outside the box:

      north (-Z): left edge = +X side, top = +Y
      south (+Z): left edge = -X side, top = +Y
      west  (-X): left edge = -Z side, top = +Y
      east  (+X): left edge = +Z side, top = +Y
      up    (+Y): left edge = -X side, texture top = -Z side
      down  (-Y): left edge = -X side, texture top = +Z side

  A face ``rotation`` (0/90/180/270) turns the texture clockwise on the face.
* Nearest-neighbour texture sampling, back-face culling (counter-clockwise
  front faces, as OpenGL), a z-buffer, and alpha cut-out (texels with
  alpha < 0.1 are discarded, everything else is opaque).

Lighting
--------
The game's entity/item shader, evaluated in world (= display) space::

    light = min(1, 0.4 + 0.6 * (max(0, n.L0) + max(0, n.L1)))
    L0 = normalize( 0.2, 1, -0.7)        L1 = normalize(-0.2, 1, 0.7)

so faces are brightest from above (1.0), then from the front/back (0.74),
then from the sides (0.50), and never darker than 0.4; a face turned towards
(-X, +Z) -- the viewer's front-left when looking at her front -- is brighter
than one turned towards (+X, +Z).  As in the game, the normal used for
lighting is not the true face normal but the *cardinal direction nearest to
it* after the element rotation (so a face of an element rotated by 22.5
degrees is lit exactly like the unrotated face), which is then carried through
the part's rotation.  (For 45 degree element rotations the nearest direction is
a tie that the game resolves by floating point noise; here the first of
down, up, north, south, west, east wins.)

Camera
------
Orthographic, orbiting the vertical axis through ``--center`` (default
0,1,0).  ``--yaw 0`` looks at her FRONT (camera on the +Z side looking
towards -Z; +X, her left, is on the right of the picture).  Positive yaw moves
the camera towards +X, i.e. to HER LEFT-hand side (counter-clockwise seen from
above): yaw 90 shows her left side, yaw -90 her right side, yaw 180 her back.
``--pitch`` raises the camera so that it looks down (90 = straight down, with
her front pointing to the bottom of the picture at yaw 0).  ``--span`` is the
height of the picture in blocks (default 3.2), so framing is fixed and
identical for every frame of an animation.

The module is importable: ``render_scene(pack_dir, scene, yaw=..., ...)``
returns a PIL image, ``load_scene(path)`` reads a scene file.
"""

import argparse
import json
import math
import os
import sys

import numpy as np
from PIL import Image

__all__ = ["render_scene", "load_scene", "load_model", "Model", "quat_rotate_matrix"]

# --------------------------------------------------------------------------
# Game conventions
# --------------------------------------------------------------------------

# Order matters: it is the game's Direction enum order, used for tie-breaking
# when looking for the cardinal direction nearest to a face normal.
DIRECTIONS = (
    ("down", (0.0, -1.0, 0.0)),
    ("up", (0.0, 1.0, 0.0)),
    ("north", (0.0, 0.0, -1.0)),
    ("south", (0.0, 0.0, 1.0)),
    ("west", (-1.0, 0.0, 0.0)),
    ("east", (1.0, 0.0, 0.0)),
)
DIRECTION_VECTORS = dict(DIRECTIONS)

# For every face the four corners in the order top-left, bottom-left,
# bottom-right, top-right as seen from outside the box.  Each corner picks,
# per axis, 0 = the "from" coordinate or 1 = the "to" coordinate.
# This is the game's FaceInfo table; the first corner receives (u1, v1).
FACE_CORNERS = {
    "north": ((1, 1, 0), (1, 0, 0), (0, 0, 0), (0, 1, 0)),
    "south": ((0, 1, 1), (0, 0, 1), (1, 0, 1), (1, 1, 1)),
    "west": ((0, 1, 0), (0, 0, 0), (0, 0, 1), (0, 1, 1)),
    "east": ((1, 1, 1), (1, 0, 1), (1, 0, 0), (1, 1, 0)),
    "up": ((0, 1, 0), (0, 1, 1), (1, 1, 1), (1, 1, 0)),
    "down": ((0, 0, 1), (0, 0, 0), (1, 0, 0), (1, 0, 1)),
}

LIGHT_0 = np.array([0.2, 1.0, -0.7]) / math.sqrt(0.2 * 0.2 + 1.0 + 0.7 * 0.7)
LIGHT_1 = np.array([-0.2, 1.0, 0.7]) / math.sqrt(0.2 * 0.2 + 1.0 + 0.7 * 0.7)
LIGHT_POWER = 0.6
LIGHT_AMBIENT = 0.4
ALPHA_CUTOFF = 0.1

DEFAULT_SPAN = 3.2
DEFAULT_CENTER = (0.0, 1.0, 0.0)


def light_for_normal(normal):
    """The entity shader's brightness for a unit world-space normal."""
    n = np.asarray(normal, dtype=np.float64)
    acc = max(0.0, float(n @ LIGHT_0)) + max(0.0, float(n @ LIGHT_1))
    return min(1.0, acc * LIGHT_POWER + LIGHT_AMBIENT)


def nearest_direction(normal):
    """Cardinal direction with the greatest dot product (game's calculateFacing)."""
    best, best_dot = None, 0.0
    for _name, vec in DIRECTIONS:
        d = float(np.dot(normal, vec))
        # the tiny epsilon only makes exact 45 degree ties deterministic
        if d >= 0.0 and d > best_dot + 1e-6:
            best_dot, best = d, vec
    return np.array(best if best is not None else (0.0, 1.0, 0.0))


def axis_rotation_matrix(axis, degrees):
    a = math.radians(degrees)
    c, s = math.cos(a), math.sin(a)
    if axis == "x":
        return np.array([[1, 0, 0], [0, c, -s], [0, s, c]], dtype=np.float64)
    if axis == "y":
        return np.array([[c, 0, s], [0, 1, 0], [-s, 0, c]], dtype=np.float64)
    if axis == "z":
        return np.array([[c, -s, 0], [s, c, 0], [0, 0, 1]], dtype=np.float64)
    raise ValueError("bad rotation axis %r" % (axis,))


def quat_rotate_matrix(q):
    """Rotation matrix of quaternion [qx, qy, qz, qw] (normalised first)."""
    x, y, z, w = (float(v) for v in q)
    n = math.sqrt(x * x + y * y + z * z + w * w)
    if n == 0.0:
        return np.eye(3)
    x, y, z, w = x / n, y / n, z / n, w / n
    return np.array(
        [
            [1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w)],
            [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w)],
            [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)],
        ],
        dtype=np.float64,
    )


# --------------------------------------------------------------------------
# Model loading
# --------------------------------------------------------------------------


def _split_id(identifier):
    if ":" in identifier:
        ns, path = identifier.split(":", 1)
    else:
        ns, path = "minecraft", identifier
    return ns, path


class Quad:
    __slots__ = ("corners", "uvs", "light_dir", "texture", "uv_box")

    def __init__(self, corners, uvs, light_dir, texture, uv_box):
        self.corners = corners  # 4x3 model units: TL, BL, BR, TR
        self.uvs = uvs  # 4x2 in 0..16 units, per corner
        self.light_dir = light_dir  # cardinal unit vector used for lighting
        self.texture = texture  # index into Model.textures
        self.uv_box = uv_box  # (umin, vmin, umax, vmax)


class Model:
    """Quads of one model JSON, in model units, element rotations applied."""

    def __init__(self, pack_dir, name):
        self.name = name
        self.textures = []  # list of HxWx4 uint8 arrays
        self._texture_index = {}
        self.quads = []
        data = self._load_json(pack_dir, name)
        texture_vars = dict(data.get("textures", {}))
        elements = data.get("elements")
        parent = data.get("parent")
        depth = 0
        while parent is not None and depth < 16:
            ns, path = _split_id(parent)
            parent_file = os.path.join(pack_dir, "assets", ns, "models", path + ".json")
            if not os.path.isfile(parent_file):
                if elements is None:
                    raise ValueError(
                        "model %s: parent %s is not in the pack and the model has no elements" % (name, parent)
                    )
                break
            with open(parent_file, "r", encoding="utf-8") as fh:
                pdata = json.load(fh)
            for key, value in pdata.get("textures", {}).items():
                texture_vars.setdefault(key, value)
            if elements is None:
                elements = pdata.get("elements")
            parent = pdata.get("parent")
            depth += 1
        if not elements:
            raise ValueError("model %s has no elements" % name)
        for index, element in enumerate(elements):
            self._add_element(pack_dir, element, texture_vars, index)

    @staticmethod
    def _load_json(pack_dir, name):
        ns, path = _split_id(name)
        if ":" not in name and "/" not in name:
            ns, path = "hornet", "item/" + name
        filename = os.path.join(pack_dir, "assets", ns, "models", path + ".json")
        if not os.path.isfile(filename):
            raise FileNotFoundError("model file not found: %s" % filename)
        with open(filename, "r", encoding="utf-8") as fh:
            return json.load(fh)

    def _texture(self, pack_dir, ref, texture_vars, where):
        seen = 0
        while ref.startswith("#"):
            key = ref[1:]
            if key not in texture_vars or seen > 16:
                raise ValueError("%s: unresolved texture variable %s" % (where, ref))
            ref = texture_vars[key]
            seen += 1
        if ref in self._texture_index:
            return self._texture_index[ref]
        ns, path = _split_id(ref)
        filename = os.path.join(pack_dir, "assets", ns, "textures", path + ".png")
        if not os.path.isfile(filename):
            raise FileNotFoundError("%s: texture file not found: %s" % (where, filename))
        with Image.open(filename) as im:
            pixels = np.array(im.convert("RGBA"), dtype=np.uint8)
        self._texture_index[ref] = len(self.textures)
        self.textures.append(pixels)
        return self._texture_index[ref]

    def _add_element(self, pack_dir, element, texture_vars, index):
        lo = np.array(element["from"], dtype=np.float64)
        hi = np.array(element["to"], dtype=np.float64)
        bounds = (lo, hi)
        rot = element.get("rotation")
        rot_matrix = None
        if rot is not None and float(rot.get("angle", 0.0)) != 0.0:
            rot_matrix = axis_rotation_matrix(rot["axis"], float(rot["angle"]))
            rot_origin = np.array(rot.get("origin", (8.0, 8.0, 8.0)), dtype=np.float64)
            rot_scale = np.ones(3)
            if rot.get("rescale", False):
                k = 1.0 / math.cos(math.radians(abs(float(rot["angle"]))))
                rot_scale = np.array([1.0 if rot["axis"] == a else k for a in "xyz"])
        where = "model %s element %d" % (self.name, index)
        for face_name, face in element.get("faces", {}).items():
            if face_name not in FACE_CORNERS:
                raise ValueError("%s: unknown face %r" % (where, face_name))
            corners = np.array(
                [[bounds[sel[axis]][axis] for axis in range(3)] for sel in FACE_CORNERS[face_name]],
                dtype=np.float64,
            )
            if rot_matrix is not None:
                corners = (corners - rot_origin) @ rot_matrix.T * rot_scale + rot_origin
            edge_a = corners[3] - corners[0]
            edge_b = corners[1] - corners[0]
            normal = np.cross(edge_b, edge_a)
            length = float(np.linalg.norm(normal))
            if length < 1e-9:
                continue  # degenerate (zero area) face
            light_dir = nearest_direction(normal / length)
            if "uv" in face:
                u1, v1, u2, v2 = (float(v) for v in face["uv"])
            else:
                u1, v1, u2, v2 = self._default_uv(face_name, lo, hi)
            base = [(u1, v1), (u1, v2), (u2, v2), (u2, v1)]
            shift = (int(face.get("rotation", 0)) // 90) % 4
            uvs = np.array([base[(i + shift) % 4] for i in range(4)], dtype=np.float64)
            uv_box = (min(u1, u2), min(v1, v2), max(u1, u2), max(v1, v2))
            texture = self._texture(pack_dir, face.get("texture", "#missing"), texture_vars, where)
            self.quads.append(Quad(corners, uvs, light_dir, texture, uv_box))

    @staticmethod
    def _default_uv(face_name, lo, hi):
        if face_name == "down":
            return lo[0], 16 - hi[2], hi[0], 16 - lo[2]
        if face_name == "up":
            return lo[0], lo[2], hi[0], hi[2]
        if face_name == "north":
            return 16 - hi[0], 16 - hi[1], 16 - lo[0], 16 - lo[1]
        if face_name == "south":
            return lo[0], 16 - hi[1], hi[0], 16 - lo[1]
        if face_name == "west":
            return lo[2], 16 - hi[1], hi[2], 16 - lo[1]
        return 16 - hi[2], 16 - hi[1], 16 - lo[2], 16 - lo[1]  # east


_MODEL_CACHE = {}


def load_model(pack_dir, name):
    """Load (and cache by file modification time) a model of the pack."""
    key = (os.path.abspath(pack_dir), name)
    ns, path = _split_id(name)
    if ":" not in name and "/" not in name:
        ns, path = "hornet", "item/" + name
    filename = os.path.join(pack_dir, "assets", ns, "models", path + ".json")
    stamp = os.path.getmtime(filename) if os.path.isfile(filename) else None
    cached = _MODEL_CACHE.get(key)
    if cached is not None and cached[0] == stamp:
        return cached[1]
    model = Model(pack_dir, name)
    _MODEL_CACHE[key] = (stamp, model)
    return model


def load_scene(path):
    with open(path, "r", encoding="utf-8") as fh:
        scene = json.load(fh)
    if not isinstance(scene, dict) or not isinstance(scene.get("parts"), list):
        raise ValueError("%s: a scene is an object with a 'parts' list" % path)
    return scene


# --------------------------------------------------------------------------
# Rasteriser
# --------------------------------------------------------------------------


def camera_basis(yaw, pitch):
    """(right, up, towards-camera) unit vectors for the orbiting camera."""
    y, p = math.radians(yaw), math.radians(pitch)
    towards = np.array([math.sin(y) * math.cos(p), math.sin(p), math.cos(y) * math.cos(p)])
    right = np.array([math.cos(y), 0.0, -math.sin(y)])
    up = np.array([-math.sin(y) * math.sin(p), math.cos(p), -math.cos(y) * math.sin(p)])
    return right, up, towards


def part_matrix(part):
    """Linear part (3x3) and translation of world = T + Q * S * rotY180(local)."""
    translation = np.array(part.get("translation", (0.0, 0.0, 0.0)), dtype=np.float64)
    rotation = quat_rotate_matrix(part.get("rotation", (0.0, 0.0, 0.0, 1.0)))
    scale = part.get("scale", (1.0, 1.0, 1.0))
    if isinstance(scale, (int, float)):
        scale = (scale, scale, scale)
    scale = np.array(scale, dtype=np.float64)
    half_turn = np.diag([-1.0, 1.0, -1.0])
    linear = rotation @ np.diag(scale) @ half_turn
    return linear, translation, rotation, scale


def render_scene(
    pack_dir,
    scene,
    yaw=0.0,
    pitch=0.0,
    size=512,
    span=DEFAULT_SPAN,
    center=DEFAULT_CENTER,
    supersample=3,
    width=None,
    height=None,
    background=None,
    lighting=True,
):
    """Render ``scene`` (dict as in the scene file) and return an RGBA PIL image.

    ``size`` is the picture height (and width unless ``width`` is given) in
    pixels, ``span`` the height of the picture in blocks, ``center`` the world
    point in the middle of the picture, ``background`` an optional RGB(A)
    colour (default transparent).
    """
    out_h = int(height or size)
    out_w = int(width or size)
    ss = max(1, int(supersample))
    H, W = out_h * ss, out_w * ss
    pixels_per_block = H / float(span)
    right, up, towards = camera_basis(yaw, pitch)
    center = np.asarray(center, dtype=np.float64)

    color = np.zeros((H, W, 3), dtype=np.float32)
    alpha = np.zeros((H, W), dtype=np.float32)
    zbuf = np.full((H, W), -np.inf, dtype=np.float64)

    for part in scene["parts"]:
        model = load_model(pack_dir, part["model"])
        linear, translation, rotation, scale = part_matrix(part)
        half_turn = np.diag([-1.0, 1.0, -1.0])
        with np.errstate(divide="ignore", invalid="ignore"):
            inv_scale = np.where(scale != 0.0, 1.0 / scale, 0.0)
        normal_matrix = rotation @ np.diag(inv_scale) @ half_turn
        for quad in model.quads:
            world = ((quad.corners - 8.0) / 16.0) @ linear.T + translation
            rel = world - center
            sx = W / 2.0 + (rel @ right) * pixels_per_block
            sy = H / 2.0 - (rel @ up) * pixels_per_block
            depth = rel @ towards
            # back-face culling on the true geometry (counter-clockwise = front)
            ax, ay = sx[3] - sx[0], sy[3] - sy[0]  # along u (TL -> TR)
            bx, by = sx[1] - sx[0], sy[1] - sy[0]  # along v (TL -> BL)
            det = ax * by - ay * bx
            if det <= 1e-9:
                continue
            x0 = max(0, int(math.floor(min(sx))))
            x1 = min(W, int(math.ceil(max(sx))) + 1)
            y0 = max(0, int(math.floor(min(sy))))
            y1 = min(H, int(math.ceil(max(sy))) + 1)
            if x0 >= x1 or y0 >= y1:
                continue
            px = np.arange(x0, x1, dtype=np.float64) + 0.5 - sx[0]
            py = np.arange(y0, y1, dtype=np.float64) + 0.5 - sy[0]
            gx, gy = np.meshgrid(px, py)
            a = (gx * by - gy * bx) / det
            b = (gy * ax - gx * ay) / det
            eps = 1e-7
            inside = (a >= -eps) & (a <= 1 + eps) & (b >= -eps) & (b <= 1 + eps)
            if not inside.any():
                continue
            z = depth[0] + a * (depth[3] - depth[0]) + b * (depth[1] - depth[0])
            region_z = zbuf[y0:y1, x0:x1]
            visible = inside & (z > region_z)
            if not visible.any():
                continue
            texture = model.textures[quad.texture]
            th, tw = texture.shape[0], texture.shape[1]
            u = quad.uvs[0, 0] + a * (quad.uvs[3, 0] - quad.uvs[0, 0]) + b * (quad.uvs[1, 0] - quad.uvs[0, 0])
            v = quad.uvs[0, 1] + a * (quad.uvs[3, 1] - quad.uvs[0, 1]) + b * (quad.uvs[1, 1] - quad.uvs[0, 1])
            umin, vmin, umax, vmax = quad.uv_box
            tx_lo = int(math.floor(umin / 16.0 * tw + 1e-6))
            tx_hi = max(tx_lo, int(math.ceil(umax / 16.0 * tw - 1e-6)) - 1)
            ty_lo = int(math.floor(vmin / 16.0 * th + 1e-6))
            ty_hi = max(ty_lo, int(math.ceil(vmax / 16.0 * th - 1e-6)) - 1)
            tx = np.clip(np.floor(u / 16.0 * tw).astype(np.int64), tx_lo, tx_hi)
            ty = np.clip(np.floor(v / 16.0 * th).astype(np.int64), ty_lo, ty_hi)
            tx = np.clip(tx, 0, tw - 1)
            ty = np.clip(ty, 0, th - 1)
            texel = texture[ty, tx]
            visible &= texel[..., 3] >= ALPHA_CUTOFF * 255.0
            if not visible.any():
                continue
            if lighting:
                n = normal_matrix @ quad.light_dir
                length = float(np.linalg.norm(n))
                shade = light_for_normal(n / length) if length > 0 else 1.0
            else:
                shade = 1.0
            region_c = color[y0:y1, x0:x1]
            region_a = alpha[y0:y1, x0:x1]
            region_c[visible] = texel[..., :3][visible].astype(np.float32) * shade
            region_a[visible] = 1.0
            region_z[visible] = z[visible]

    # resolve the supersampling with premultiplied alpha
    premult = color * alpha[..., None]
    if ss > 1:
        premult = premult.reshape(out_h, ss, out_w, ss, 3).mean(axis=(1, 3))
        cover = alpha.reshape(out_h, ss, out_w, ss).mean(axis=(1, 3))
    else:
        cover = alpha
    with np.errstate(divide="ignore", invalid="ignore"):
        rgb = np.where(cover[..., None] > 0, premult / np.maximum(cover[..., None], 1e-6), 0.0)
    out = np.zeros((out_h, out_w, 4), dtype=np.uint8)
    out[..., :3] = np.clip(np.rint(rgb), 0, 255).astype(np.uint8)
    out[..., 3] = np.clip(np.rint(cover * 255.0), 0, 255).astype(np.uint8)
    image = Image.fromarray(out)
    if background is not None:
        bg = tuple(int(c) for c in background)
        if len(bg) == 3:
            bg = bg + (255,)
        canvas = Image.new("RGBA", image.size, bg)
        canvas.alpha_composite(image)
        image = canvas
    return image


def _parse_triple(text):
    parts = [float(v) for v in text.split(",")]
    if len(parts) != 3:
        raise argparse.ArgumentTypeError("expected x,y,z")
    return tuple(parts)


def main(argv=None):
    parser = argparse.ArgumentParser(
        description="Render an item-display scene of the Hornet pack to a PNG (orthographic, game conventions)."
    )
    parser.add_argument("pack", help="resource pack directory (the one containing assets/)")
    parser.add_argument("scene", help="scene JSON file")
    parser.add_argument("out", help="output PNG")
    parser.add_argument("--yaw", type=float, default=0.0, help="0 = her front; positive = camera towards her left side")
    parser.add_argument("--pitch", type=float, default=0.0, help="camera elevation in degrees, 90 = top-down")
    parser.add_argument("--size", type=int, default=512, help="picture height (and width) in pixels")
    parser.add_argument("--width", type=int, default=None, help="picture width in pixels (default: --size)")
    parser.add_argument("--span", type=float, default=DEFAULT_SPAN, help="picture height in blocks (default %(default)s)")
    parser.add_argument(
        "--center", type=_parse_triple, default=DEFAULT_CENTER, help="world point at the picture centre, x,y,z"
    )
    parser.add_argument("--supersample", type=int, default=3, help="supersampling factor (default 3)")
    parser.add_argument("--background", default=None, help="background colour r,g,b (default transparent)")
    parser.add_argument("--no-light", action="store_true", help="disable lighting (flat texture colours)")
    args = parser.parse_args(argv)
    background = None
    if args.background:
        background = tuple(int(v) for v in args.background.split(","))
    scene = load_scene(args.scene)
    image = render_scene(
        args.pack,
        scene,
        yaw=args.yaw,
        pitch=args.pitch,
        size=args.size,
        span=args.span,
        center=args.center,
        supersample=args.supersample,
        width=args.width,
        background=background,
        lighting=not args.no_light,
    )
    os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
    image.save(args.out)
    return 0


if __name__ == "__main__":
    sys.exit(main())
