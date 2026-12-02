"""
Searchlight's bundled wallpapers, painted from code (no photos, no outside art).

Natural scenes in realistic light: a sky with cumulus, high cirrus, a mountain ridgeline at dawn,
a still lake, a minimal dawn-haze gradient and a night ridge. Each is 2000 x 2400: wide enough for
the unfolded screen and tall enough for the folded one, so the system only ever crops it (centred),
never stretches it. Run:  python3 tools/wallpapers/make_wallpapers.py
Writes app/src/main/assets/wallpapers/<id>.jpg
"""
import os
import sys

import numpy as np
from PIL import Image

W, H = 2000, 2400
OUT = os.path.join(os.path.dirname(__file__), "..", "..", "app", "src", "main", "assets", "wallpapers")


def rgb(h):
    h = h.lstrip("#")
    return np.array([int(h[i:i + 2], 16) for i in (0, 2, 4)], dtype=np.float32) / 255.0


def noise(rng, w, h, cells_x, cells_y):
    """Smooth value noise: a random grid of cells_x x cells_y, resized up bicubically."""
    g = rng.random((cells_y + 3, cells_x + 3)).astype(np.float32)
    im = Image.fromarray(g, mode="F").resize((w + w // cells_x * 3, h + h // cells_y * 3), Image.BICUBIC)
    a = np.asarray(im)
    return a[: h, : w]


def fbm(rng, w, h, base_x, base_y, octaves=6, gain=0.5):
    total = np.zeros((h, w), np.float32)
    amp, norm = 1.0, 0.0
    cx, cy = base_x, base_y
    for _ in range(octaves):
        total += amp * noise(rng, w, h, max(1, int(cx)), max(1, int(cy)))
        norm += amp
        amp *= gain
        cx *= 2
        cy *= 2
    return total / norm


def vgrad(stops, h=H, w=W):
    """A vertical gradient through (position 0..1, colour) stops."""
    y = np.linspace(0, 1, h, dtype=np.float32)
    pos = [p for p, _ in stops]
    out = np.zeros((h, 3), np.float32)
    for c in range(3):
        out[:, c] = np.interp(y, pos, [col[c] for _, col in stops])
    return np.repeat(out[:, None, :], w, axis=1)


def smooth(x, a, b):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


def lerp(a, b, t):
    if np.ndim(t) == 2:
        t = t[..., None]
    return a + (b - a) * t


def finish(img, rng, name):
    # A touch of grain, as in any real photo, and so the long gradients never band.
    img = img + (rng.random(img.shape[:2], dtype=np.float32)[..., None] - 0.5) * (2.2 / 255)
    img = np.clip(img, 0, 1)
    Image.fromarray((img * 255 + 0.5).astype(np.uint8), "RGB").save(
        os.path.join(OUT, name + ".jpg"), quality=88, optimize=True, progressive=True)
    print("wrote", name)


def clouds(rng):
    """Fair-weather cumulus over a deep blue sky, lit from above, soft at the edges."""
    sky = vgrad([(0, rgb("#2f5f9a")), (0.45, rgb("#5f8fc4")), (0.85, rgb("#a9c6e2")), (1, rgb("#d3e2ee"))])
    big = fbm(rng, W, H, 3, 4, octaves=4, gain=0.5)
    fine = fbm(rng, W, H, 24, 24, octaves=3, gain=0.5)
    y = np.linspace(0, 1, H, dtype=np.float32)[:, None]
    cover = big + 0.18 * smooth(y, 0.2, 0.9) + (fine - 0.5) * 0.06 - 0.04
    dens = smooth(cover, 0.53, 0.64)
    # Lit from above: compare a blurred copy with itself a little higher up.
    small = Image.fromarray(cover.astype(np.float32), mode="F").resize((W // 24, H // 24), Image.BILINEAR)
    blur = np.asarray(small.resize((W, H), Image.BICUBIC))
    up = np.concatenate([np.repeat(blur[:1], 45, axis=0), blur[:-45]], axis=0)
    light = np.clip(0.6 + (blur - up) * 9.0, 0.35, 1)
    cloud = lerp(rgb("#a3aebd"), rgb("#fbfbf8"), light ** 0.7)
    # Thin edges let the sky through.
    return lerp(sky, cloud, dens ** 1.3 * 0.96)


def cirrus(rng):
    """A clear high sky with long streaks of cirrus."""
    sky = vgrad([(0, rgb("#2b5a96")), (0.55, rgb("#5487c0")), (1, rgb("#b8d0e6"))])
    n = fbm(rng, W, H, 1, 9, octaves=6, gain=0.55)  # stretched sideways
    m = fbm(rng, W, H, 2, 4, octaves=3)
    streak = smooth(n, 0.55, 0.75) * smooth(m, 0.45, 0.65)
    return lerp(sky, rgb("#f3f6f9"), streak * 0.75)


def ridge_line(rng, w, octaves=7, cells=3):
    g = fbm(rng, w, 1, cells, 1, octaves=octaves, gain=0.55)[0]
    return g


def mountains(rng):
    """Ridges at dawn, each farther one paler in the haze."""
    sky = vgrad([(0, rgb("#4a6f9e")), (0.35, rgb("#9bb3cc")), (0.55, rgb("#e9cdb5")), (0.62, rgb("#f3d9bf")), (1, rgb("#f3d9bf"))])
    img = sky.copy()
    haze = rgb("#d9cfc6")
    near = rgb("#26313c")
    layers = [(0.50, 0.10, 0.85), (0.58, 0.11, 0.70), (0.66, 0.12, 0.52), (0.75, 0.12, 0.33), (0.86, 0.10, 0.0)]
    yy = np.arange(H, dtype=np.float32)[:, None]
    for base, amp, mist in layers:
        r = ridge_line(rng, W)
        top = (base - amp * (r - 0.5) * 2.0) * H
        mask = smooth(yy - top[None, :], -1.5, 1.5)
        col = lerp(near, haze, mist)
        # Lighter toward its own top edge (the light catches the ridge), darker lower down.
        depth = np.clip((yy - top[None, :]) / (0.25 * H), 0, 1)
        body = lerp(lerp(col, haze, 0.12), col * 0.92, depth)
        img = lerp(img, body, mask)
        # Mist pooling in the valley below each ridge.
        fog = np.exp(-np.clip(yy - top[None, :] - 0.06 * H, 0, None) / (0.05 * H)) * smooth(yy - top[None, :], 0.03 * H, 0.08 * H)
        img = lerp(img, haze, fog * 0.25 * (mist + 0.2))
    return img


def lake(rng):
    """A still lake at the foot of a dark treeline, the sky mirrored in it."""
    horizon = int(H * 0.52)
    sky = vgrad([(0, rgb("#3c6596")), (0.6, rgb("#8eaed0")), (1, rgb("#dbe4ea"))], h=horizon)
    n = fbm(rng, W, horizon, 3, 3, octaves=6)
    soft = smooth(n + 0.15 * np.linspace(0, 1, horizon, dtype=np.float32)[:, None], 0.58, 0.75)
    sky = lerp(sky, rgb("#f4f5f4"), soft * 0.8)
    # The far shore: a band of trees, ragged on top.
    low = ridge_line(rng, W, octaves=3, cells=3)
    tops = ridge_line(rng, W, octaves=3, cells=400)
    shore_h = (0.016 + 0.012 * low + 0.006 * tops) * H
    yy = np.arange(horizon, dtype=np.float32)[:, None]
    tree_mask = smooth(yy - (horizon - shore_h[None, :]), -1.0, 1.0)
    sky = lerp(sky, rgb("#1f2a26"), tree_mask * 0.95)
    # The water: the scene upside down, darker and a little bluer, rippled sideways.
    water_h = H - horizon
    mirror = sky[::-1][:water_h] if water_h <= horizon else np.concatenate([sky[::-1], np.repeat(sky[:1], water_h - horizon, 0)])
    y = np.linspace(0, 1, water_h, dtype=np.float32)
    rip = fbm(rng, W, water_h, 6, 160, octaves=3)
    shift = ((rip - 0.5) * (4 + 40 * y[:, None])).astype(np.int32)
    xs = np.clip(np.arange(W)[None, :] + shift, 0, W - 1)
    water = mirror[np.arange(water_h)[:, None], xs]
    tint = rgb("#1d3a52")
    water = lerp(water * 0.82, tint, (0.15 + 0.45 * y)[:, None])
    # Light streaks on the near water.
    streak = smooth(fbm(rng, W, water_h, 3, 200, octaves=3), 0.66, 0.76) * y[:, None]
    water = lerp(water, rgb("#c9d6e0"), streak * 0.12)
    return np.concatenate([sky, water], axis=0)


def haze(rng):
    """Minimal: the colours of a hazy dawn, nothing else."""
    img = vgrad([(0, rgb("#6d86a4")), (0.45, rgb("#aab8c6")), (0.75, rgb("#dcd2c8")), (1, rgb("#e8d9cb"))])
    n = fbm(rng, W, H, 2, 2, octaves=3)
    return lerp(img, rgb("#f1ebe4"), (n - 0.5) * 0.12 + 0.03)


def night(rng):
    """A clear night over a dark ridge: stars, and the last glow on the horizon."""
    sky = vgrad([(0, rgb("#060b1a")), (0.5, rgb("#0d1a36")), (0.7, rgb("#1c2d4f")), (0.78, rgb("#2f3f5f")), (1, rgb("#2f3f5f"))])
    img = sky.copy()
    stars = rng.random((H, W)).astype(np.float32)
    y = np.linspace(0, 1, H, dtype=np.float32)[:, None]
    bright = (stars > 0.9993) * (1 - smooth(y, 0.45, 0.75))
    size = Image.fromarray((bright * 255).astype(np.uint8)).resize((W, H))
    b = np.asarray(size, np.float32) / 255
    blur = np.asarray(Image.fromarray((bright * 255).astype(np.uint8)).filter(__import__("PIL.ImageFilter", fromlist=["x"]).GaussianBlur(2.2)), np.float32) / 255
    mag = rng.random((H, W)).astype(np.float32) * 0.6 + 0.4
    img = img + (b * mag)[..., None] * rgb("#f2f4ff") + (blur * 2.5 * mag)[..., None] * rgb("#c9d4ff") * 0.5
    # Faint band of the galaxy.
    band = fbm(rng, W, H, 4, 4, octaves=6)
    xx = np.linspace(0, 1, W, dtype=np.float32)[None, :]
    path = np.exp(-((y - (0.15 + 0.35 * xx)) ** 2) / 0.006)
    img = lerp(img, rgb("#3a4a74"), np.clip(path * smooth(band, 0.4, 0.8) * 0.35 * (1 - smooth(y, 0.5, 0.7)), 0, 1))
    yy = np.arange(H, dtype=np.float32)[:, None]
    for base, amp, col in [(0.74, 0.07, rgb("#141c2c")), (0.83, 0.09, rgb("#090d16"))]:
        r = ridge_line(rng, W)
        top = (base - amp * (r - 0.5) * 2.0) * H
        img = lerp(img, col, smooth(yy - top[None, :], -1.5, 1.5))
    return img


SCENES = [
    ("cumulus", clouds, 11),
    ("cirrus", cirrus, 23),
    ("ridgeline", mountains, 7),
    ("still_lake", lake, 5),
    ("dawn_haze", haze, 3),
    ("night_ridge", night, 17),
]

if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    only = set(sys.argv[1:])
    for name, paint, seed in SCENES:
        if only and name not in only:
            continue
        rng = np.random.default_rng(seed)
        finish(paint(rng), rng, name)
