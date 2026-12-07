#!/usr/bin/env python3
"""
The Sponge Weather widget's condition art: chunky sponge objects (a sun, a crescent moon,
clouds, rain drops, snowflakes, a bolt, fog bars), each covered in round pores of mixed sizes
with thin walls between them, lit softly from the upper left so they read as solid.

Every shape is drawn as a mask, rounded, turned into a signed distance field; its height is a
rounded-edge dome; the pores are cut into that height at three scales; the light comes from the
height's normals. Objects in front darken the ones behind them where they meet.

Writes app/src/main/res/drawable-nodpi/sponge_<name>.webp (transparent, 512 x 512).
Needs numpy, scipy and Pillow:  python3 tools/sponge/make_sponge.py
"""
import os
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFilter
from scipy import ndimage
from scipy.spatial import cKDTree

OUT = 512          # written size
SS = 2             # supersampling
N = OUT * SS       # working size
ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
DEST = os.path.join(ROOT, "app", "src", "main", "res", "drawable-nodpi")

# Colours: the object's face, and deep in its pores.
YELLOW = ((255, 200, 40), (214, 118, 8))
WHITE = ((246, 246, 244), (150, 152, 160))
# Medium violet, as in the references (not a deep blue-purple).
VIOLET = ((156, 124, 246), (96, 62, 200))
BLUE = ((88, 168, 255), (26, 84, 200))
FOG = ((226, 228, 236), (140, 144, 158))
# The day cloud: slate blue-gray, lighter than the night cloud, with deep pores of the same hue.
SLATE = ((214, 222, 238), (96, 108, 138))


def px(v):
    """Canvas units (-1..1) to working pixels."""
    return (v + 1.0) * 0.5 * N


def mask_of(draw_fn, round_px):
    img = Image.new("L", (N, N), 0)
    draw_fn(ImageDraw.Draw(img))
    if round_px > 0:
        img = img.filter(ImageFilter.GaussianBlur(round_px))
    return np.asarray(img, dtype=np.float32) / 255.0 > 0.5


def sdf(mask):
    """Signed distance in pixels: negative inside."""
    inside = ndimage.distance_transform_edt(mask)
    outside = ndimage.distance_transform_edt(~mask)
    return outside - inside


def pores(seed, spacing, radius, depth, shape):
    """Round pits on a jittered grid: their depth at every pixel (0 outside a pit)."""
    rng = np.random.default_rng(seed)
    n = int(np.ceil(N / spacing)) + 3
    gx, gy = np.meshgrid(np.arange(n), np.arange(int(np.ceil(n / 0.88))))
    # Hexagonal-ish packing: every other row shifted half a cell.
    x = (gx + 0.5 * (gy % 2) + rng.uniform(-0.32, 0.32, gx.shape)) * spacing - spacing
    y = (gy * 0.88 + rng.uniform(-0.28, 0.28, gy.shape)) * spacing - spacing
    pts = np.stack([x.ravel(), y.ravel()], 1)
    r = radius * spacing * rng.uniform(0.55, 1.12, len(pts))
    tree = cKDTree(pts)
    yy, xx = np.mgrid[0:N, 0:N]
    q = np.stack([xx.ravel() + 0.5, yy.ravel() + 0.5], 1)
    d, i = tree.query(q, k=1)
    rr = r[i]
    t = np.clip(d / rr, 0, 1)
    pit = np.sqrt(np.clip(1 - t ** 2.5, 0, 1)) * depth * np.clip(rr / (radius * spacing), 0.6, 1.0)
    return pit.reshape(shape)


def render_object(mask, colors, seed, edge=0.16, look=None):
    """One sponge object: RGBA float arrays (premultiplied colour, alpha).

    look (optional) models the form more strongly: soft light from above, the top lighter and
    the underside darker, and pores shaded deep in the object's own hue."""
    d = sdf(mask)
    size = max(1.0, -d.min())                  # the object's half-thickness, in pixels
    rr = min(size, N * edge * 0.5)             # the rounded edge's radius
    inner = np.clip(-d, 0, None)
    # Rounded edge, then a gentle dome over the whole object.
    k = np.clip(inner / rr, 0, 1)
    h = np.sqrt(1 - (1 - k) ** 2) * rr * 1.1 + np.sqrt(np.clip(inner / size, 0, 1)) * size * 0.55

    s = N / 512.0
    big = pores(seed, 21 * s, 0.46, 1.0, h.shape)
    mid = pores(seed + 1, 10 * s, 0.44, 0.75, h.shape)
    small = pores(seed + 2, 5 * s, 0.40, 0.5, h.shape)
    # Small pores in the walls between the big ones, and tiny ones down in the big ones too.
    wall = big < 0.05
    pit = np.maximum(big, np.where(wall, mid, 0.0))
    pit = np.maximum(pit, np.where((big < 0.05) & (mid < 0.05), small, 0.0))
    pit = np.maximum(pit, np.where(big > 0.6, small * 1.4, 0.0))
    # Fewer, shallower pores right at the silhouette, so the outline stays clean.
    fade = np.clip(inner / (2.5 * s), 0, 1)
    pit = np.clip(pit * fade, 0, 1)

    # The object's form (not the pores) takes the light: solid and soft.
    def lit(hh):
        gy, gx = np.gradient(hh)
        nrm = np.sqrt(gx * gx + gy * gy + 1)
        nx, ny, nz = -gx / nrm, -gy / nrm, 1 / nrm
        L = np.array(look["light"] if look else [-0.45, -0.55, 0.70]); L = L / np.linalg.norm(L)
        diff = np.clip(nx * L[0] + ny * L[1] + nz * L[2], 0, 1)
        Hv = L + np.array([0, 0, 1.0]); Hv = Hv / np.linalg.norm(Hv)
        spec = np.clip(nx * Hv[0] + ny * Hv[1] + nz * Hv[2], 0, 1) ** 30
        return diff, spec
    diff, spec = lit(h)
    # Each pore's inner wall: the side facing the light lit, the side toward it in shadow.
    py_, px_ = np.gradient(pit)
    rim = np.clip(-(px_ * 0.45 + py_ * 0.55) * 7 * SS, -1, 1)

    face = np.array(colors[0], np.float32) / 255
    deep = np.array(colors[1], np.float32) / 255
    if look is None:
        t = np.clip(pit * 1.3, 0, 1)[..., None]
        base = face * (1 - t) + deep * t
        # Deep in a pore it's dark (but still its colour); on the walls it's the object's own bright colour.
        ao = 1 - 0.55 * pit ** 2
        form = 0.48 + 0.70 * diff
        light = form * ao * (1 + 0.45 * rim * np.clip(pit * 3, 0, 1))
        rgb = np.clip(base * light[..., None] + (0.22 * spec * (1 - pit))[..., None], 0, 1)
    else:
        # Pores go down in tones of the same hue, darkest at the bottom.
        t = np.clip(pit * 1.15, 0, 1) ** 0.8
        base = face * (1 - t[..., None]) + deep * t[..., None]
        ao = 1 - 0.35 * pit ** 1.5
        # Top to bottom across the whole object: lighter on top, darker underneath.
        ys = np.where(mask.any(1))[0]
        yy = np.arange(N, dtype=np.float32)[:, None]
        v = np.clip((yy - ys.min()) / max(1, ys.max() - ys.min()), 0, 1)
        grad = look["top"] * (1 - v) + look["bottom"] * v
        # Soft, wide shading on the form: an ambient floor plus the light.
        form = look["ambient"] + look["diffuse"] * diff
        light = form * grad * ao * (1 + 0.35 * rim * np.clip(pit * 3, 0, 1))
        rgb = np.clip(base * light[..., None] + (look["spec"] * spec * (1 - pit))[..., None], 0, 1)

    # Anti-aliased alpha from the distance field.
    alpha = np.clip(0.5 - d / (1.0 * SS), 0, 1)
    return rgb * alpha[..., None], alpha


def composite(layers):
    """Back to front: each layer darkens what is behind it where they meet."""
    rgb = np.zeros((N, N, 3), np.float32)
    a = np.zeros((N, N), np.float32)
    for prem, al in layers:
        if a.max() > 0:
            shade = ndimage.gaussian_filter(al, 9 * SS)
            k = 1 - 0.45 * np.clip(shade * 1.4, 0, 1)
            rgb = rgb * k[..., None]
        rgb = prem + rgb * (1 - al[..., None])
        a = al + a * (1 - al)
    return rgb, a


def save(name, rgb, a):
    out = np.zeros((N, N, 4), np.float32)
    safe = np.where(a > 1e-4, a, 1)[..., None]
    out[..., :3] = rgb / safe
    out[..., 3] = a
    img = Image.fromarray((np.clip(out, 0, 1) * 255 + 0.5).astype(np.uint8), "RGBA")
    img = img.resize((OUT, OUT), Image.LANCZOS)
    os.makedirs(DEST, exist_ok=True)
    img.save(os.path.join(DEST, f"sponge_{name}.webp"), "WEBP", quality=90, method=6)
    return img


# ------------------------------------------------------------------ shapes (canvas units -1..1)

def circle(dr, cx, cy, r):
    dr.ellipse([px(cx - r), px(cy - r), px(cx + r), px(cy + r)], fill=255)


def capsule(dr, x0, y0, x1, y1, r):
    circle(dr, x0, y0, r)
    circle(dr, x1, y1, r)
    v = np.array([x1 - x0, y1 - y0])
    n = np.array([-v[1], v[0]]) / (np.linalg.norm(v) + 1e-9) * r
    pts = [(x0 + n[0], y0 + n[1]), (x1 + n[0], y1 + n[1]), (x1 - n[0], y1 - n[1]), (x0 - n[0], y0 - n[1])]
    dr.polygon([(px(a), px(b)) for a, b in pts], fill=255)


def sun(cx, cy, s):
    def draw(dr):
        circle(dr, cx, cy, 0.62 * s)
        for k in range(8):
            ang = k * np.pi / 4 + np.pi / 8
            dx, dy = np.cos(ang), np.sin(ang)
            # A plump, rounded lobe, narrowing outward.
            for t, r in ((0.62, 0.21), (0.72, 0.175), (0.79, 0.14)):
                circle(dr, cx + dx * t * s, cy + dy * t * s, r * s)
    return mask_of(draw, 6 * SS)


def moon(cx, cy, s, tilt=-0.5):
    big = mask_of(lambda dr: circle(dr, cx, cy, 0.62 * s), 0)
    ox, oy = 0.44 * s, -0.24 * s
    c, sn = np.cos(tilt), np.sin(tilt)
    ox, oy = ox * c - oy * sn, ox * sn + oy * c
    cut = mask_of(lambda dr: circle(dr, cx + ox, cy + oy, 0.50 * s), 0)
    m = big & ~cut
    # Round the tips.
    img = Image.fromarray((m * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(9 * SS))
    return np.asarray(img, np.float32) / 255 > 0.5


def cloud(cx, cy, s):
    def draw(dr):
        circle(dr, cx - 0.02 * s, cy - 0.16 * s, 0.40 * s)
        circle(dr, cx - 0.40 * s, cy + 0.06 * s, 0.28 * s)
        circle(dr, cx + 0.38 * s, cy + 0.02 * s, 0.31 * s)
        capsule(dr, cx - 0.46 * s, cy + 0.16 * s, cx + 0.46 * s, cy + 0.16 * s, 0.22 * s)
    return mask_of(draw, 7 * SS)


def drop(cx, cy, s):
    def draw(dr):
        circle(dr, cx, cy + 0.08 * s, 0.17 * s)
        dr.polygon([(px(cx - 0.165 * s), px(cy + 0.06 * s)), (px(cx), px(cy - 0.26 * s)), (px(cx + 0.165 * s), px(cy + 0.06 * s))], fill=255)
    return mask_of(draw, 3 * SS)


def flake(cx, cy, s):
    """Six chunky arms with a knob at each end and a short pair of barbs."""
    def draw(dr):
        circle(dr, cx, cy, 0.075 * s)
        for k in range(6):
            ang = k * np.pi / 3 + np.pi / 6
            dx, dy = np.cos(ang), np.sin(ang)
            capsule(dr, cx, cy, cx + dx * 0.24 * s, cy + dy * 0.24 * s, 0.05 * s)
            circle(dr, cx + dx * 0.25 * s, cy + dy * 0.25 * s, 0.065 * s)
            bx, by = cx + dx * 0.15 * s, cy + dy * 0.15 * s
            for side in (-1, 1):
                a2 = ang + side * 0.9
                capsule(dr, bx, by, bx + np.cos(a2) * 0.07 * s, by + np.sin(a2) * 0.07 * s, 0.035 * s)
    return mask_of(draw, 1 * SS)


def bolt(cx, cy, s):
    pts = [(0.08, -0.42), (-0.24, 0.06), (-0.03, 0.06), (-0.14, 0.44), (0.26, -0.10), (0.05, -0.10), (0.22, -0.42)]
    return mask_of(lambda dr: dr.polygon([(px(cx + x * s), px(cy + y * s)) for x, y in pts], fill=255), 4 * SS)


def bars(cx, cy, s):
    def draw(dr):
        capsule(dr, cx - 0.52 * s, cy, cx + 0.36 * s, cy, 0.085 * s)
        capsule(dr, cx - 0.30 * s, cy + 0.24 * s, cx + 0.56 * s, cy + 0.24 * s, 0.085 * s)
    return mask_of(draw, 2 * SS)


# ------------------------------------------------------------------ scenes

def scenes():
    seed = [100]

    def obj(mask, colors, look=None):
        seed[0] += 10
        return render_object(mask, colors, seed[0], look=look)

    # The day cloud as a solid 3D sponge: light from above, top lighter, underside darker.
    solid = {"light": [-0.15, -0.80, 0.58], "ambient": 0.55, "diffuse": 0.62, "top": 1.08, "bottom": 0.74, "spec": 0.10}

    # Night: the moon with a violet cloud. Rain, snow, thunder and fog: the white cloud, day or night.
    def rain():
        c = obj(cloud(0.0, -0.22, 1.25), WHITE)
        ds = [obj(drop(x, y, 0.95), BLUE) for x, y in ((-0.40, 0.58), (0.02, 0.68), (0.42, 0.56))]
        return ds + [c]

    def snow():
        c = obj(cloud(0.0, -0.22, 1.25), WHITE)
        fs = [obj(flake(x, y, 1.1), WHITE) for x, y in ((-0.32, 0.56), (0.34, 0.60))]
        return fs + [c]

    def thunder():
        c = obj(cloud(0.0, -0.24, 1.25), WHITE)
        return [obj(bolt(0.04, 0.50, 1.1), YELLOW), c]

    def fog():
        c = obj(cloud(0.0, -0.20, 1.25), WHITE)
        return [c, obj(bars(0.0, 0.50, 1.15), FOG)]

    return {
        "clear_day": lambda: [obj(sun(0.0, 0.0, 1.0), YELLOW)],
        "clear_night": lambda: [obj(moon(0.0, 0.0, 1.25), YELLOW)],
        "partly_day": lambda: [obj(sun(-0.24, -0.26, 0.72), YELLOW), obj(cloud(0.14, 0.28, 1.15), WHITE)],
        "partly_night": lambda: [obj(moon(-0.22, -0.20, 0.95), YELLOW), obj(cloud(0.14, 0.30, 1.15), VIOLET)],
        "cloudy_day": lambda: [obj(cloud(0.0, 0.05, 1.32), SLATE, solid)],
        # More cloud than partly: the moon beside a bigger violet cloud.
        "cloudy_night": lambda: [obj(moon(-0.20, -0.36, 0.84), YELLOW), obj(cloud(0.06, 0.24, 1.28), VIOLET)],
        "rain": rain,
        "snow": snow,
        "thunder": thunder,
        "fog": fog,
    }


def main():
    only = set(sys.argv[1:])
    for name, build in scenes().items():
        if only and name not in only:
            continue
        rgb, a = composite(build())
        save(name, rgb, a)
        print("wrote", name)


if __name__ == "__main__":
    main()
