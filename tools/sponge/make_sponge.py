#!/usr/bin/env python3
"""
The Sponge Weather widget's condition art: soft, matte sponge objects (a sun, a crescent moon,
clouds, snowflakes, a bolt, fog bars), each covered in a fine foam of pores, from pinpricks up
to a few larger holes scattered unevenly, every pore shaded so the surface has depth. Rain is
the white cloud with clear water beading on top and dripping from underneath.

Every shape is drawn as a mask, rounded, turned into a signed distance field; its form is a
rounded-edge dome lit softly from the upper left; the pores are cut at five scales and lit by
their own slopes. Objects in front darken the ones behind them where they meet.

Writes app/src/main/res/drawable-nodpi/sponge_<name>.webp (transparent, 1024 x 1024).
Needs numpy, scipy and Pillow:  python3 tools/sponge/make_sponge.py
"""
import os
import sys
import zlib

import numpy as np
from PIL import Image, ImageDraw, ImageFilter
from scipy import ndimage
from scipy.spatial import cKDTree

OUT = 1024         # written size: sharp on a 2x2 widget even on a dense screen
SS = 2             # supersampling
N = OUT * SS       # working size
U = N / 1024.0     # working pixels per written pixel at 1024
ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
DEST = os.path.join(ROOT, "app", "src", "main", "res", "drawable-nodpi")

# Materials: the surface colour, the colour deep down in a pore, and how dark the pores go.
YELLOW = ((255, 204, 48), (205, 120, 10), 0.55)
WHITE = ((250, 250, 248), (190, 176, 150), 0.45)
# Medium violet, as in the references (not a deep blue-purple).
VIOLET = ((160, 130, 246), (70, 44, 160), 0.70)
FOG = ((230, 232, 238), (160, 160, 168), 0.45)
# The day cloud: slate blue-gray, lighter than the night cloud, with deep pores of the same hue.
SLATE = ((206, 214, 230), (66, 74, 94), 0.80)

LIGHT = np.array([-0.38, -0.62, 0.69])
LIGHT = LIGHT / np.linalg.norm(LIGHT)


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


# Holes over the foam: (radius range in written pixels at 1024, holes per 100 x 100 written
# pixels, how dark the bottom of such a hole goes). Mostly small, a few bigger, rare large ones.
HOLE_LAYERS = (
    ((1.0, 1.8), 55, 0.45),
    ((1.8, 3.2), 18, 0.60),
    ((3.2, 5.5), 9.0, 0.72),
    ((5.5, 9.0), 1.5, 0.82),
)
# The foam everywhere underneath: little cells with thin walls (cell size in written pixels).
FOAM_CELLS = ((2.6, 0.30), (5.5, 0.40))


def pores(seed, box):
    """Inside box (y0, y1, x0, x1): the pores' depth (working pixels) and their darkness (0..1).

    The whole surface is a fine foam of little cells with thin walls; over it, randomly placed
    round holes of many sizes, each a smooth bowl that is darkest at the bottom."""
    y0, y1, x0, x1 = box
    h, w = y1 - y0, x1 - x0
    rng = np.random.default_rng(seed)
    yy, xx = np.mgrid[y0:y1, x0:x1].astype(np.float32)
    q = np.stack([xx.ravel() + 0.5, yy.ravel() + 0.5], 1)
    pit = np.zeros(h * w, np.float32)
    occ = np.zeros(h * w, np.float32)
    for cell, dark in FOAM_CELLS:
        c = cell * U
        count = int(w * h / (c * c))
        pts = np.stack([rng.uniform(x0, x1, count), rng.uniform(y0, y1, count)], 1)
        d, _ = cKDTree(pts).query(q, k=2)
        t = np.clip(d[:, 0] / np.maximum((d[:, 0] + d[:, 1]) * 0.5, 1e-3), 0, 1)   # 0 centre, 1 wall
        bowl = (1 - t ** 2.2)
        pit = np.maximum(pit, bowl * c * 0.35)
        occ = np.maximum(occ, bowl ** 1.5 * dark)
    for (rmin, rmax), per, dark in HOLE_LAYERS:
        count = int(per * (w / U) * (h / U) / 10000)
        if count < 1:
            continue
        pts = np.stack([rng.uniform(x0, x1, count), rng.uniform(y0, y1, count)], 1)
        r = (rmin + (rmax - rmin) * rng.uniform(0, 1, count) ** 1.6) * U
        d, i = cKDTree(pts).query(q, k=1, distance_upper_bound=rmax * U)
        hit = np.isfinite(d)
        t = np.ones_like(pit)
        t[hit] = d[hit] / r[i[hit]]
        inside = t < 1
        bowl = np.zeros_like(pit)
        bowl[inside] = np.sqrt(1 - t[inside] ** 2)
        rr = np.zeros_like(pit)
        rr[inside] = r[i[inside]]
        pit = np.maximum(pit, bowl * rr * 1.1)
        occ = np.maximum(occ, bowl ** 2.2 * dark)
    return pit.reshape(h, w), occ.reshape(h, w)


def bounds(mask, pad):
    ys, xs = np.where(mask)
    return (max(0, ys.min() - pad), min(N, ys.max() + pad + 1), max(0, xs.min() - pad), min(N, xs.max() + pad + 1))


def render_object(mask, mat, seed, edge=0.16):
    """One sponge object: premultiplied colour and alpha, full canvas.

    The object is a soft, rounded, matte form lit from the upper left; its surface is a fine
    foam with holes of many sizes, each shaded: dark at the bottom, its far wall catching light."""
    face, deep, dark = mat
    d = sdf(mask)
    size = max(1.0, -d.min())                  # the object's half-thickness, in pixels
    rr = min(size, N * edge * 0.5)             # the rounded edge's radius
    inner = np.clip(-d, 0, None)
    k = np.clip(inner / rr, 0, 1)
    edge_h = np.sqrt(1 - (1 - k) ** 2) * rr * 1.1
    # The body: puffy, each lobe bulging on its own (a blur of the shape swells where it is
    # thick and dips between lobes), plus the rounded edge.
    m = mask.astype(np.float32)
    body = (ndimage.gaussian_filter(m, size * 0.22) * 0.6 + ndimage.gaussian_filter(m, size * 0.5) * 0.4) * size * 1.3
    form = edge_h + body * mask

    box = bounds(mask, 4)
    pit = np.zeros((N, N), np.float32)
    occ = np.zeros((N, N), np.float32)
    pit[box[0]:box[1], box[2]:box[3]], occ[box[0]:box[1], box[2]:box[3]] = pores(seed, box)
    # Shallower pores right at the silhouette, so the outline stays clean and round.
    rim = np.clip((inner - 1.0 * U) / (5 * U), 0, 1)
    pit = ndimage.gaussian_filter(pit * rim, 0.55 * U)
    occ = ndimage.gaussian_filter(occ * rim, 0.55 * U)

    # Light on the form: soft and matte.
    gy, gx = np.gradient(ndimage.gaussian_filter(form, 2 * U))
    nrm = np.sqrt(gx * gx + gy * gy + 1)
    diff = np.clip((-gx * LIGHT[0] - gy * LIGHT[1] + LIGHT[2]) / nrm, 0, 1)
    shade = 0.58 + 0.56 * diff
    ys = np.where(mask.any(1))[0]
    v = np.clip((np.arange(N, dtype=np.float32)[:, None] - ys.min()) / max(1, ys.max() - ys.min()), 0, 1)
    shade = shade * (1.05 - 0.14 * v)

    # Light inside the pores: each wall's slope against the light.
    py_, px_ = np.gradient(pit)
    wall = np.clip((px_ * LIGHT[0] + py_ * LIGHT[1]) * 1.2, -1, 1)   # >0: the wall faces the light
    t = np.clip(occ, 0, 1)[..., None]
    base = np.array(face, np.float32) / 255 * (1 - t) + np.array(deep, np.float32) / 255 * t
    light = shade * (1 - dark * occ ** 1.2) * (1 + 0.40 * wall)
    rgb = np.clip(base * np.minimum(light, 1.04)[..., None], 0, 1)

    alpha = np.clip(0.5 - d / (1.0 * SS), 0, 1)
    return rgb * alpha[..., None], alpha


def render_water(mask, seed=0):
    """Clear water: see-through in the middle, a darker refracting rim, a bright ring inside the
    rim away from the light, and a sharp white highlight up and to the left."""
    d = sdf(mask)
    inner = np.clip(-d, 0, None)
    # Each drop's own radius: the largest edge distance nearby.
    loc = ndimage.maximum_filter(inner, size=int(30 * U) | 1)
    loc = np.maximum(ndimage.gaussian_filter(loc, 2 * U), 1)
    e = np.clip(inner / loc, 0, 1)                          # 0 at the edge, 1 at the middle
    hh = np.sqrt(np.clip(1 - (1 - e) ** 2, 0, 1)) * loc
    gy, gx = np.gradient(ndimage.gaussian_filter(hh, 0.8 * U))
    nrm = np.sqrt(gx * gx + gy * gy + 1)
    nx, ny, nz = -gx / nrm, -gy / nrm, 1 / nrm
    Hv = LIGHT + np.array([0, 0, 1.0]); Hv /= np.linalg.norm(Hv)
    spec = np.clip(nx * Hv[0] + ny * Hv[1] + nz * Hv[2], 0, 1) ** 80
    away = np.clip(-(nx * LIGHT[0] + ny * LIGHT[1]) / np.maximum(np.sqrt(nx * nx + ny * ny), 1e-3), 0, 1)
    ring = np.exp(-((e - 0.30) / 0.13) ** 2) * away
    edge = np.clip(1 - e / 0.22, 0, 1) ** 1.3
    # Layers, back to front: a faint cool body, the dark rim, the bright ring, the highlight.
    a = np.full(e.shape, 0.10, np.float32)
    rgb = np.empty(e.shape + (3,), np.float32); rgb[:] = np.array([200, 222, 240], np.float32) / 255

    def over(c, al):
        nonlocal a, rgb
        c = np.array(c, np.float32) / 255
        na = al + a * (1 - al)
        rgb = (c * al[..., None] + rgb * (a * (1 - al))[..., None]) / np.maximum(na, 1e-4)[..., None]
        a = na
    over((58, 74, 96), edge * 0.62)
    over((246, 250, 255), ring * 0.75)
    over((255, 255, 255), np.clip(spec * 2.0, 0, 1))
    cover = np.clip(0.5 - d / (1.0 * SS), 0, 1)
    a = a * cover
    return np.clip(rgb, 0, 1) * a[..., None], a


def composite(layers):
    """Back to front: each sponge layer darkens what is behind it where they meet; water does not."""
    rgb = np.zeros((N, N, 3), np.float32)
    a = np.zeros((N, N), np.float32)
    for prem, al, solid in layers:
        if solid and a.max() > 0:
            shade = ndimage.gaussian_filter(al, 9 * SS)
            k = 1 - 0.40 * np.clip(shade * 1.4, 0, 1)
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
    img.save(os.path.join(DEST, f"sponge_{name}.webp"), "WEBP", quality=86, method=6)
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

def drips(cloud_bottom):
    """Water hanging from the bottom of the cloud: strands that end in fat drops, and drops
    already falling below them."""
    rng = np.random.default_rng(7)

    def draw(dr):
        for x, length, w in ((-0.50, 0.22, 0.020), (-0.30, 0.38, 0.026), (-0.12, 0.16, 0.018),
                             (0.04, 0.46, 0.030), (0.22, 0.26, 0.022), (0.40, 0.40, 0.026), (0.56, 0.18, 0.018)):
            top = cloud_bottom - 0.10
            end = cloud_bottom + length
            w *= 1.35
            bulb = w * 2.0
            # A strand, thick where it leaves the cloud, thinning, then swelling into the drop.
            capsule(dr, x, top, x, top + 0.10, w * 1.6)
            capsule(dr, x, top, x, end - bulb, w)
            circle(dr, x, end, bulb)
            dr.polygon([(px(x - bulb * 0.98), px(end - bulb * 0.2)), (px(x), px(end - bulb * 2.4)),
                        (px(x + bulb * 0.98), px(end - bulb * 0.2))], fill=255)
            # A drop or two already falling below.
            yy = end + bulb + 0.06
            for _ in range(rng.integers(1, 3)):
                r = rng.uniform(0.018, 0.034)
                if yy + r > 0.97:
                    break
                xx = x + rng.uniform(-0.03, 0.03)
                circle(dr, xx, yy, r)
                dr.polygon([(px(xx - r * 0.98), px(yy - r * 0.2)), (px(xx), px(yy - r * 2.3)),
                            (px(xx + r * 0.98), px(yy - r * 0.2))], fill=255)
                yy += rng.uniform(0.07, 0.12)
    return mask_of(draw, 1.5 * SS)


def beads(mask, seed):
    """Clear water beading on the top of the cloud."""
    rng = np.random.default_rng(seed)
    d = sdf(mask)
    ys, xs = np.where((d < -6 * U) & (d > -40 * U))
    top = ys < np.percentile(np.where(mask)[0], 55)
    ys, xs = ys[top], xs[top]
    pick = rng.choice(len(ys), 9, replace=False)

    def draw(dr):
        for i in pick:
            r = rng.uniform(0.016, 0.034) * N / 2
            dr.ellipse([xs[i] - r, ys[i] - r, xs[i] + r, ys[i] + r], fill=255)
    return mask_of(draw, 0)


SEED = [100]


def scenes():
    seed = SEED

    def obj(mask, mat):
        seed[0] += 10
        prem, a = render_object(mask, mat, seed[0])
        return prem, a, True

    def water(mask):
        prem, a = render_water(mask)
        return prem, a, False

    # Night: the moon with a violet cloud. Rain, snow, thunder and fog: the white cloud, day or night.
    def rain():
        m = cloud(0.0, -0.28, 1.25)
        bottom = -0.28 + 0.38 * 1.25
        return [water(drips(bottom)), obj(m, WHITE), water(beads(m, 5))]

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
        "cloudy_day": lambda: [obj(cloud(0.0, 0.05, 1.32), SLATE)],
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
        # Each scene's own seeds, so making one scene again gives exactly the same picture.
        SEED[0] = zlib.crc32(name.encode()) % 100000
        rgb, a = composite(build())
        save(name, rgb, a)
        print("wrote", name)


if __name__ == "__main__":
    main()
