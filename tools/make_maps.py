#!/usr/bin/env python3
"""Builds the effect maps for Ashen from the portrait.

    python3 tools/make_maps.py app/src/main/assets/portrait.jpg app/src/main/assets

Writes, next to the portrait:
  maps.png   half-resolution RGB (no alpha: decoders premultiply it), same framing as the portrait:
             R = crack mask (where the ember glow lives and embers spawn)
             G = depth (0 = far background, 1 = nearest) for parallax
             B = smoke density (where smoke wisps may appear: rising from hair and shoulders,
                 kept off the centre of the face)
  noise.png  256x256 tileable fractal noise, three independent channels.

Only numpy + Pillow. Re-run whenever the portrait changes; the face and eye positions below are
in portrait pixels and must be updated by hand for a different image (the eye centres are also
in AshenRenderer.EYES).
"""
import sys
import numpy as np
from PIL import Image, ImageFilter

EYES = [(390, 935), (722, 937)]      # iris centres, portrait pixels (1080 x 2519)
EYE_R = (92, 44)                       # half-width, half-height of the eye opening
FACE_C, FACE_R = (552, 1085), (300, 395)


def blur(a, r):
    return np.asarray(Image.fromarray(np.clip(a * 255, 0, 255).astype(np.uint8)).filter(
        ImageFilter.GaussianBlur(r)), dtype=np.float32) / 255.0


def rank(a, size, fn):
    img = Image.fromarray(np.clip(a * 255, 0, 255).astype(np.uint8))
    return np.asarray(img.filter(fn(size)), dtype=np.float32) / 255.0


def ellipse(h, w, c, r):
    y, x = np.mgrid[0:h, 0:w].astype(np.float32)
    return ((x - c[0]) / r[0]) ** 2 + ((y - c[1]) / r[1]) ** 2


def smoothstep(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0), 0, 1)
    return t * t * (3 - 2 * t)


def make_maps(src):
    im = Image.open(src).convert("L")
    W, H = im.size
    lum = np.asarray(im, dtype=np.float32) / 255.0
    face_d = ellipse(H, W, FACE_C, FACE_R)
    face = smoothstep(1.15, 0.75, face_d)

    # --- cracks. On the face: dark stone sitting on bright skin, i.e. pixels much darker than
    # the skin around them (a wide closing finds the skin level, even across the broad nose crack).
    y = np.arange(H, dtype=np.float32)[:, None] / H
    closed = rank(rank(lum, 61, ImageFilter.MaxFilter), 61, ImageFilter.MinFilter)
    skin = blur(closed, 10)
    dark = blur(lum, 1.5)
    rel = dark / np.maximum(skin, 0.05)
    face_crack = smoothstep(0.62, 0.38, rel) * smoothstep(0.28, 0.50, skin) \
        * smoothstep(1.10, 0.95, face_d)
    # Body: the ash on the shoulders. Fissures are the dark gaps between the pale ash patches.
    # Thin dark lines inside the pale patches only, so the glow reads as fissures in the ash.
    closed_b = rank(rank(lum, 11, ImageFilter.MaxFilter), 11, ImageFilter.MinFilter)
    blackhat = np.clip(closed_b - dark, 0, 1)
    body = smoothstep(0.66, 0.74, y) * smoothstep(0.99, 0.95, y)
    body_crack = smoothstep(0.12, 0.30, blackhat) * smoothstep(0.45, 0.65, blur(closed_b, 4)) * body
    # The thin cracks running down the cheeks to the jaw, where the skin is in shadow.
    closed_s = rank(rank(lum, 17, ImageFilter.MaxFilter), 17, ImageFilter.MinFilter)
    thin = smoothstep(0.07, 0.18, np.clip(closed_s - dark, 0, 1)) * smoothstep(0.18, 0.32, blur(closed_s, 5)) \
        * smoothstep(1.12, 0.98, face_d) * smoothstep(0.42, 0.47, y)
    crack = np.maximum.reduce([face_crack, thin * 0.8, body_crack * 0.6])
    # Keep the glow out of the eyes, brows, lips and nostrils: dark, but not cracks.
    keep_out = np.zeros_like(lum)
    for c in EYES:
        keep_out = np.maximum(keep_out, smoothstep(1.25, 0.95, ellipse(H, W, (c[0], c[1] - 5), (125, 58))))
        keep_out = np.maximum(keep_out, smoothstep(1.2, 0.9, ellipse(H, W, (c[0], c[1] - 95), (150, 38))))  # brows
    keep_out = np.maximum(keep_out, smoothstep(1.25, 0.9, ellipse(H, W, (552, 1305), (185, 75))))   # lips
    keep_out = np.maximum(keep_out, smoothstep(1.2, 0.85, ellipse(H, W, (552, 1218), (95, 32))))    # nostrils
    crack *= 1 - keep_out
    crack = blur(crack, 1.5)

    # --- depth: background far, the figure mid, the face (and nose) nearest.
    figure = smoothstep(0.05, 0.22, blur(lum, 28))
    depth = 0.12 + 0.43 * figure
    depth += 0.33 * smoothstep(1.2, 0.2, face_d)
    depth += 0.12 * smoothstep(1.0, 0.0, ellipse(H, W, (552, 1150), (70, 120)))   # nose
    depth = blur(np.clip(depth, 0, 1), 18)

    # --- smoke: emitters along the crown of rocks and the shoulders, smeared upward
    # (smoke rises), widened, and kept off the face.
    crown = smoothstep(0.08, 0.25, blur(lum, 8)) * smoothstep(0.36, 0.30, y)
    sides = smoothstep(0.08, 0.20, blur(lum, 12)) * (1 - smoothstep(0.55, 1.05, face_d) * 0) \
        * smoothstep(0.95, 1.35, face_d) * smoothstep(0.75, 0.30, y)
    shoulders = smoothstep(0.08, 0.22, blur(lum, 12)) * smoothstep(0.62, 0.72, y)
    emit = np.maximum.reduce([crown, sides * 0.8, shoulders * 0.75])
    rise = emit.copy()
    decay = 0.996 ** (1.0)  # per pixel row, going up
    for r in range(H - 2, -1, -1):
        rise[r] = np.maximum(rise[r], rise[r + 1] * decay)
    smoke = blur(rise, 40)
    smoke = np.maximum(smoke, blur(emit, 25))
    smoke *= 1 - 0.92 * smoothstep(1.05, 0.55, face_d)          # face stays clear
    smoke = np.clip(smoke / max(smoke.max(), 1e-6), 0, 1) ** 0.9

    rgb = np.stack([crack, depth, smoke], axis=-1)
    out = Image.fromarray(np.clip(rgb * 255 + 0.5, 0, 255).astype(np.uint8), "RGB")
    return out.resize((W // 2, H // 2), Image.LANCZOS)


def make_noise(n=256, seed=7):
    """Three channels of periodic 1/f noise (FFT-filtered, so it tiles seamlessly)."""
    rng = np.random.default_rng(seed)
    fy = np.fft.fftfreq(n)[:, None]
    fx = np.fft.fftfreq(n)[None, :]
    f = np.sqrt(fx * fx + fy * fy)
    f[0, 0] = 1
    chans = []
    # Low, band-limited octaves: ridges of these become a few long, smooth wisps, not marbling.
    for beta, lo, hi in [(2.0, 1, 6), (2.0, 2, 9), (1.6, 1, 16)]:
        spec = np.fft.fft2(rng.standard_normal((n, n)))
        amp = f ** (-beta / 2)
        k = f * n
        amp *= (k >= lo) & (k <= hi)
        c = np.real(np.fft.ifft2(spec * amp))
        c = (c - c.mean()) / (c.std() * 4.2) + 0.5          # ~±2.1σ → 0..1
        chans.append(np.clip(c, 0, 1))
    rgb = np.stack(chans, -1)
    return Image.fromarray((rgb * 255 + 0.5).astype(np.uint8), "RGB")


if __name__ == "__main__":
    src, outdir = sys.argv[1], sys.argv[2]
    make_maps(src).save(f"{outdir}/maps.png", optimize=True)
    make_noise().save(f"{outdir}/noise.png", optimize=True)
    print("ok")
