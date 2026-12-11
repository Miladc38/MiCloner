"""Single source of truth for the Mi Cloner v1.3.0 (fast) splash icon animation.

Used by gen_drawables.py (writes the Android AnimatedVectorDrawable + static vector)
and render_preview.py (renders the same geometry/timing/easing frame by frame).
Coordinates: 108x108 viewport (Android 12 splash icon canvas = 288dp without icon background,
system mask = centred circle of 2/3 = radius 36). Our disc has radius 30 (=160dp), so nothing
ever reaches the mask edge even at the 6 % overshoot.
"""

TOTAL_MS = 420   # v1.3.0: was 800 in 1.2.2 (every keyframe ~0.53x, snappier springs)

# ---- colours (Āyineh brand) ----
LAPIS_TOP = "#3753B8"
LAPIS_DEEP = "#1B2D74"
GLOW = "#14A39A"          # radial glow, alpha 0x33 -> 0
PORCELAIN = "#F6F7FB"
FIROUZEH = "#14A39A"
MINT = "#9CEBE2"
SAFFRON = "#F0A43A"

# ---- geometry ----
DISC_R = 30.0
LOGO_SCALE = 0.75           # logo group, pivot 54,54
PILL = dict(x0=37.0, y0=34.0, x1=71.0, y1=74.0, r=10.0)   # stacked (centred) pill, logo space
SPLIT = 7.0                  # white -> -7, twin -> +7  (= original launcher logo positions)
SPARK = dict(x=74.5, y=36.5, r=6.5, k=1.1)  # 4-point star in logo space

# ---- interpolators: cubic-bezier path segments [(p0,c1,c2,p3), ...] ----
INTERP = {
    "linear": None,
    "decel": [((0, 0), (0.2, 0), (0.0, 1.0), (1, 1))],
    "accel": [((0, 0), (0.3, 0), (1.0, 1.0), (1, 1))],
    "spin": [((0, 0), (0.2, 0), (0.4, 1.0), (1, 1))],
    # spring-like: ~12 % overshoot, settles by the end (C1-continuous at the joint)
    "spring": [((0, 0), (0.18, 0), (0.22, 1.20), (0.45, 1.10)),
               ((0.45, 1.10), (0.62, 1.0261), (0.78, 0.99), (1, 1))],
}

# ---- timeline: (target, property, from, to, start_ms, dur_ms, interp) ----
ANIMS = [
    ("disc", "scaleX", 0.5, 1.0, 0, 220, "spring"),
    ("disc", "scaleY", 0.5, 1.0, 0, 220, "spring"),
    ("disc_fill", "fillAlpha", 0.0, 1.0, 0, 80, "linear"),
    ("disc_glow", "fillAlpha", 0.0, 1.0, 60, 160, "linear"),
    ("core", "scaleX", 0.4, 1.0, 50, 180, "spring"),
    ("core", "scaleY", 0.4, 1.0, 50, 180, "spring"),
    ("white_fill", "fillAlpha", 0.0, 1.0, 50, 80, "linear"),
    ("white", "translateX", 0.0, -SPLIT, 170, 200, "spring"),
    ("twin", "translateX", 0.0, SPLIT, 170, 200, "spring"),
    ("mint_shift", "translateX", 0.0, -2 * SPLIT, 170, 200, "spring"),
    ("twin_fill", "fillAlpha", 0.0, 1.0, 170, 60, "linear"),
    ("mint_fill", "fillAlpha", 0.0, 1.0, 170, 60, "linear"),
    ("spark", "scaleX", 0.0, 1.0, 290, 65, "decel"),
    ("spark", "scaleY", 0.0, 1.0, 290, 65, "decel"),
    ("spark", "scaleX", 1.0, 0.0, 355, 65, "accel"),
    ("spark", "scaleY", 1.0, 0.0, 355, 65, "accel"),
    ("spark", "rotation", 0.0, 90.0, 290, 130, "spin"),
]

# initial (start-frame) values for every animated property
INITIAL = {}
for t, p, a, b, s, d, i in ANIMS:
    INITIAL.setdefault((t, p), a)
FINAL = {}
for t, p, a, b, s, d, i in sorted(ANIMS, key=lambda x: x[4] + x[5]):
    FINAL[(t, p)] = b

# exit (Kotlin, setOnExitAnimationListener) — mirrored in the preview
EXIT_MS = 170            # splash view alpha 1->0, icon scale 1->1.12 + alpha 1->0 (decel)
EXIT_ICON_SCALE = 1.08
EXIT_ICON_MS = 120       # icon fades faster than the splash so the cross-fade never looks muddy
CONTENT_MS = 220         # Compose content: translationY 24dp -> 0, alpha 0 -> 1 (decel)
CONTENT_DY_DP = 24


def _bez(p0, c1, c2, p3, t):
    u = 1 - t
    return (u**3 * p0 + 3 * u * u * t * c1 + 3 * u * t * t * c2 + t**3 * p3)


def ease(name, x):
    x = min(max(x, 0.0), 1.0)
    segs = INTERP[name]
    if segs is None:
        return x
    for (p0, c1, c2, p3) in segs:
        if x <= p3[0] + 1e-12:
            lo, hi = 0.0, 1.0
            for _ in range(60):
                m = (lo + hi) / 2
                if _bez(p0[0], c1[0], c2[0], p3[0], m) < x:
                    lo = m
                else:
                    hi = m
            t = (lo + hi) / 2
            return _bez(p0[1], c1[1], c2[1], p3[1], t)
    return 1.0


def state(ms):
    """Value of every animated property at time ms (AVD semantics: last-started animator wins)."""
    v = dict(INITIAL)
    for t, p, a, b, s, d, i in sorted(ANIMS, key=lambda x: x[4]):
        if ms >= s:
            f = ease(i, (ms - s) / d)
            v[(t, p)] = a + (b - a) * f
    return v
