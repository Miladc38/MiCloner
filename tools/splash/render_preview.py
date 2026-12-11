"""Frame-exact preview of the v1.2.2 splash (same geometry, timings and easing as the AVD + SplashExit).

python3 render_preview.py light|dark OUT_DIR [slow_factor]
Renders analytic signed-distance shapes (exact arcs, 1-px anti-aliasing) at 1080x2400, 60 fps.
"""
import os, sys
import numpy as np
from PIL import Image, ImageDraw, ImageFont
sys.path.insert(0, os.path.dirname(__file__))
from splash_spec import *

MODE, OUT = sys.argv[1], sys.argv[2]
SLOW = float(sys.argv[3]) if len(sys.argv) > 3 else 1.0
W, H, FPS = 1080, 2400, 60
DENS = 2.75                       # 440 dpi Xiaomi
K = 288 * DENS / 108.0            # px per vector unit (splash icon canvas 288dp, no icon background)
CX, CY = W / 2, H / 2
FONT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "app", "src", "main", "res", "font") + "/"


def rgb(h):
    h = h.lstrip("#")
    return np.array([int(h[i:i + 2], 16) for i in (0, 2, 4)], dtype=np.float32) / 255.0


BG = rgb("#F6F7FB") if MODE == "light" else rgb("#0E1222")

# ---- icon region grid (icon never exceeds the 36-unit mask radius * 1.12 exit scale) ----
R = int(36 * K * 1.15) + 4
X0, Y0 = int(CX - R), int(CY - R)
ys, xs = np.mgrid[Y0:Y0 + 2 * R, X0:X0 + 2 * R].astype(np.float32) + 0.5


def sd_round_rect(x, y, x0, y0, x1, y1, r):
    cx, cy = (x0 + x1) / 2, (y0 + y1) / 2
    hx, hy = (x1 - x0) / 2 - r, (y1 - y0) / 2 - r
    qx, qy = np.abs(x - cx) - hx, np.abs(y - cy) - hy
    return np.hypot(np.maximum(qx, 0), np.maximum(qy, 0)) + np.minimum(np.maximum(qx, qy), 0) - r


def cov(d_units, px_per_unit):
    return np.clip(0.5 - d_units * px_per_unit, 0.0, 1.0)


def over(dst, color, a):
    a = a[..., None]
    return dst * (1 - a) + color * a


def star_cov(x, y, scale, rot_deg, pxu):
    """Supersampled polygonised 4-point star (quadratic sides) -> coverage."""
    if scale <= 1e-4:
        return np.zeros_like(x)
    s = SPARK
    pts = []
    corners = [(0, -s["r"]), (s["r"], 0), (0, s["r"]), (-s["r"], 0)]
    ctrls = [(s["k"], -s["k"]), (s["k"], s["k"]), (-s["k"], s["k"]), (-s["k"], -s["k"])]
    for i in range(4):
        p0, c, p1 = corners[i], ctrls[i], corners[(i + 1) % 4]
        for t in np.linspace(0, 1, 24, endpoint=False):
            u = 1 - t
            pts.append((u * u * p0[0] + 2 * u * t * c[0] + t * t * p1[0], u * u * p0[1] + 2 * u * t * c[1] + t * t * p1[1]))
    th = np.radians(rot_deg)
    pts = [((px * np.cos(th) - py * np.sin(th)) * scale + s["x"], (px * np.sin(th) + py * np.cos(th)) * scale + s["y"]) for px, py in pts]
    # rasterise at 4x into the icon box using PIL, in logo-space -> pixel mapping supplied by caller
    return pts


def render_icon(v, exit_scale, exit_alpha):
    """Returns (rgb premult-over-transparent, alpha) arrays for the icon box."""
    E = exit_scale
    ppu = K * E
    X = 54 + (xs - CX) / ppu
    Y = 54 + (ys - CY) / ppu
    col = np.zeros(xs.shape + (3,), np.float32)
    alpha = np.zeros(xs.shape, np.float32)

    def paint(c, a):
        nonlocal col, alpha
        a = a * exit_alpha
        col = col * (1 - a[..., None]) + c * a[..., None]
        alpha = alpha * (1 - a) + a

    ds = v[("disc", "scaleX")]
    Xd, Yd = 54 + (X - 54) / ds, 54 + (Y - 54) / ds
    dcov = cov(np.hypot(Xd - 54, Yd - 54) - DISC_R, ppu * ds)
    # linear gradient (33,27)->(75,81)
    gx, gy = 75 - 33, 81 - 27
    t = np.clip(((Xd - 33) * gx + (Yd - 27) * gy) / (gx * gx + gy * gy), 0, 1)[..., None]
    gcol = rgb(LAPIS_TOP) * (1 - t) + rgb(LAPIS_DEEP) * t
    paint(gcol, dcov * v[("disc_fill", "fillAlpha")])
    rg = np.clip(np.hypot(Xd - 54, Yd - 50) / 30.0, 0, 1)
    paint(rgb(GLOW), dcov * (0x33 / 255.0) * (1 - rg) * v[("disc_glow", "fillAlpha")])

    cs = v[("core", "scaleX")]
    sc = LOGO_SCALE * cs
    Xc = 54 + (X - 54) / sc
    Yc = 54 + (Y - 54) / sc
    p = PILL
    wtx, ttx, mtx = v[("white", "translateX")], v[("twin", "translateX")], v[("mint_shift", "translateX")]
    pw = cov(sd_round_rect(Xc - wtx, Yc, p["x0"], p["y0"], p["x1"], p["y1"], p["r"]), ppu * sc)
    paint(rgb(PORCELAIN), pw * v[("white_fill", "fillAlpha")])
    pt = cov(sd_round_rect(Xc - ttx, Yc, p["x0"], p["y0"], p["x1"], p["y1"], p["r"]), ppu * sc)
    paint(rgb(FIROUZEH), pt * v[("twin_fill", "fillAlpha")])
    pm = cov(sd_round_rect(Xc - ttx - mtx, Yc, p["x0"], p["y0"], p["x1"], p["y1"], p["r"]), ppu * sc)
    paint(rgb(MINT), np.minimum(pm, pt) * v[("mint_fill", "fillAlpha")])

    ss = v[("spark", "scaleX")]
    if ss > 1e-3:
        pts = star_cov(None, None, ss, v[("spark", "rotation")], ppu)
        SS = 4
        img = Image.new("L", (2 * R * SS, 2 * R * SS), 0)
        poly = [(((54 + (px - 54) * LOGO_SCALE - 54) * ppu + CX - X0) * SS,
                 ((54 + (py - 54) * LOGO_SCALE - 54) * ppu + CY - Y0) * SS) for px, py in pts]
        ImageDraw.Draw(img).polygon(poly, fill=255)
        a = np.asarray(img.resize((2 * R, 2 * R), Image.BOX), np.float32) / 255.0
        paint(rgb(SAFFRON), a)
    return col, alpha


def mock_home():
    """A simple mock of the home screen (apps grid) to show the content reveal (drawn at 2x, downsampled)."""
    global W, H
    W0, H0 = W, H
    W, H = W0 * 2, H0 * 2
    try:
        return _mock_home(2)
    finally:
        W, H = W0, H0


def _mock_home(S):
    dark = MODE == "dark"
    img = Image.new("RGB", (W, H), tuple(int(c * 255) for c in BG))
    d0 = ImageDraw.Draw(img)

    class D:  # scales 1x coordinates to the 2x canvas
        def text(self, xy, t, font, fill, anchor):
            d0.text((xy[0] * S, xy[1] * S), t, font=font, fill=fill, anchor=anchor)

        def rounded_rectangle(self, b, radius, fill):
            d0.rounded_rectangle([v * S for v in b], radius=radius * S, fill=fill)
    d = D()
    Wl, Hl = W // S, H // S
    fg = (232, 235, 245) if dark else (24, 28, 44)
    sub = (150, 156, 176) if dark else (102, 108, 128)
    card = (24, 30, 52) if dark else (255, 255, 255)
    fb = ImageFont.truetype(FONT + "vazirmatn_extrabold.ttf", 78 * S)
    fr = ImageFont.truetype(FONT + "vazirmatn_medium.ttf", 38 * S)
    fs = ImageFont.truetype(FONT + "vazirmatn_regular.ttf", 30 * S)
    d.text((Wl - 70, 210), "برنامه‌ها", font=fb, fill=fg, anchor="ra")
    d.text((Wl - 72, 320), "یک برنامه را برای کلون انتخاب کنید", font=fr, fill=sub, anchor="ra")
    d.rounded_rectangle((60, 410, Wl - 60, 540), radius=65, fill=card)
    d.text((Wl - 120, 475), "جست‌وجو", font=fr, fill=sub, anchor="rm")
    palette = [(46, 74, 168), (20, 163, 154), (240, 164, 58), (214, 69, 92), (92, 107, 192), (38, 166, 91),
               (126, 87, 194), (0, 150, 199), (230, 112, 50), (70, 90, 120), (200, 60, 140), (20, 120, 110)]
    names = ["تلگرام", "پلاس", "واتس‌اپ", "اینستاگرام", "روبیکا", "بله", "ایتا", "کروم", "نشان", "دیوار", "اسنپ", "بانک"]
    cols, size, top = 4, 170, 620
    gap = (Wl - 120 - cols * size) / (cols - 1)
    for i in range(12):
        r, c = divmod(i, cols)
        x = Wl - 60 - size - c * (size + gap)
        y = top + r * 300
        d.rounded_rectangle((x, y, x + size, y + size), radius=48, fill=palette[i])
        d.rounded_rectangle((x + 48, y + 58, x + size - 48, y + size - 58), radius=18, fill=(255, 255, 255, 255))
        d.text((x + size / 2, y + size + 44), names[i], font=fs, fill=fg, anchor="mm")
    # floating bottom bar
    d.rounded_rectangle((150, Hl - 260, Wl - 150, Hl - 110), radius=75, fill=card)
    for j, cx in enumerate(np.linspace(260, Wl - 260, 4)):
        colr = (46, 74, 168) if j == 3 else sub
        d.rounded_rectangle((cx - 34, Hl - 219, cx + 34, Hl - 151), radius=20, fill=colr)
    return np.asarray(img.resize((Wl, Hl), Image.LANCZOS), np.float32) / 255.0


HOME = mock_home()
LEAD_MS, HOLD_MS = 250, 500
EXIT_START = TOTAL_MS            # AVD has finished -> SplashExit starts (remaining wait = 0)
END_MS = EXIT_START + max(EXIT_MS, CONTENT_MS) + HOLD_MS
os.makedirs(OUT, exist_ok=True)
n = int(round((LEAD_MS + END_MS) * SLOW / 1000 * FPS))
dy_px = CONTENT_DY_DP * DENS
for fi in range(n):
    ms = fi * 1000 / FPS / SLOW - LEAD_MS
    v = state(max(ms, 0) if ms >= 0 else -1)
    if ms < 0:
        v = dict(INITIAL)
    e = 0.0 if ms < EXIT_START else min((ms - EXIT_START) / EXIT_MS, 1)
    ee = ease("decel", e)
    c = 0.0 if ms < EXIT_START else min((ms - EXIT_START) / CONTENT_MS, 1)
    ce = ease("decel", c)
    frame = np.empty((H, W, 3), np.float32)
    frame[:] = BG
    if ce > 0:  # content: alpha ce, translated down by (1-ce)*24dp
        sh = int(round((1 - ce) * dy_px))
        shifted = np.empty_like(HOME); shifted[:] = BG
        shifted[sh:] = HOME[:H - sh] if sh > 0 else HOME
        frame = frame * (1 - ce) + shifted * ce
    splash_a = 1 - ee
    if splash_a > 0:
        sp = np.empty((H, W, 3), np.float32); sp[:] = BG
        ie = ease("decel", 0.0 if ms < EXIT_START else min((ms - EXIT_START) / EXIT_ICON_MS, 1))
        col, a = render_icon(v, 1 + (EXIT_ICON_SCALE - 1) * ie, 1 - ie)
        box = sp[Y0:Y0 + 2 * R, X0:X0 + 2 * R]
        sp[Y0:Y0 + 2 * R, X0:X0 + 2 * R] = box * (1 - a[..., None]) + col
        frame = frame * (1 - splash_a) + sp * splash_a
    Image.fromarray((np.clip(frame, 0, 1) * 255 + 0.5).astype(np.uint8)).save(f"{OUT}/f_{fi:04d}.png")
print(n, "frames")
