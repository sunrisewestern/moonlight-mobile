"""Builds app/src/main/assets/touch_layout/glyphs.tsv from the @mdi/svg package.

usage: make_glyphs.py <package>/svg glyphs.tsv

Every path is converted to absolute M, L, C and Z commands so that the app only needs a tiny parser.
"""
import math, pathlib, re, sys

SETS = {
    "attack": "sword sword-cross axe-battle axe mace hammer spear knife-military knife bow-arrow arrow-projectile arrow-projectile-multiple magic-staff boomerang fencing karate arm-flex hand-back-right bullseye-arrow crosshairs target",
    "element": "fire wall-fire meteor bomb nuke snowflake snowflake-variant snowflake-melt lightning-bolt weather-lightning flash water waves weather-tornado weather-windy weather-hail creation star-four-points star-shooting white-balance-sunny weather-night radioactive biohazard virus leaf sprout terrain diamond-stone hexagon-multiple auto-fix blur",
    "defense": "shield shield-sword shield-star shield-cross shield-half-full heart heart-plus heart-pulse flask flask-round-bottom bottle-tonic-plus bottle-tonic-skull bottle-tonic medical-bag hands-pray cross-celtic pillar candle torch campfire bell bullhorn flag-variant link-variant timer-sand infinity eye",
    "summon": "skull skull-crossbones skull-scan ghost spider spider-web paw snake bat bird horse-variant ladybug crown wizard-hat account-group human-handsup",
    "move": "run-fast run walk exit-run debug-step-over chevron-double-right chevron-triple-right chevron-triple-up feather arrow-all rotate-3d-variant arrow-up-bold arrow-down-bold arrow-left-bold arrow-right-bold",
    "ui": "map map-legend compass-rose bag-personal sack treasure-chest account door-open gate-open swap-horizontal-bold sync refresh menu cog book-open-variant keyboard mouse mouse-left-click mouse-right-click mouse-scroll-wheel mouse-move-up mouse-move-down cursor-default-click gesture-tap chat magnify-plus hand-pointing-up check-bold close-thick plus-thick minus-thick store hammer-wrench home microsoft-xbox-controller microsoft-xbox-controller-menu microsoft-xbox-controller-view star",
    # Only for the app's own buttons, not offered in the icon list
    "app": "undo redo delete content-copy check close plus pencil drag dots-vertical chevron-left chevron-right chevron-up chevron-down crop image-plus image-off-outline export-variant import selection-multiple tune-variant eye-off pan arrow-expand-all screen-rotation",
}
HEADER = """# Icons for touch controls: category<TAB>name<TAB>path on a 24x24 grid.
# From Material Design Icons 7.4.47 by Pictogrammers (https://pictogrammers.com), Apache License 2.0
# (https://www.apache.org/licenses/LICENSE-2.0). Modified: paths use absolute M, L, C and Z only.
"""
NUMBER = re.compile(r"[\s,]*([+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?)")
FLAG = re.compile(r"[\s,]*([01])")
COUNT = dict(M=2, L=2, H=1, V=1, C=6, S=4, Q=4, T=2, A=7, Z=0)


def arc(x0, y0, rx, ry, phi, large, sweep, x, y):
    """Splits an SVG arc into cubic Bezier curves."""
    if (x0, y0) == (x, y):
        return []
    rx, ry = abs(rx), abs(ry)
    if not rx or not ry:
        return [(x0, y0, x, y, x, y)]
    phi = math.radians(phi)
    c, s = math.cos(phi), math.sin(phi)
    dx, dy = (x0 - x) / 2, (y0 - y) / 2
    xp, yp = c * dx + s * dy, -s * dx + c * dy
    scale = xp * xp / (rx * rx) + yp * yp / (ry * ry)
    if scale > 1:
        rx, ry = rx * math.sqrt(scale), ry * math.sqrt(scale)
    den = rx * rx * yp * yp + ry * ry * xp * xp
    k = math.sqrt(max(0, (rx * rx * ry * ry - den) / den)) * (-1 if large == sweep else 1)
    cxp, cyp = k * rx * yp / ry, -k * ry * xp / rx
    cx, cy = c * cxp - s * cyp + (x0 + x) / 2, s * cxp + c * cyp + (y0 + y) / 2
    t0 = math.atan2((yp - cyp) / ry, (xp - cxp) / rx)
    dt = math.atan2((-yp - cyp) / ry, (-xp - cxp) / rx) - t0
    if sweep and dt < 0:
        dt += 2 * math.pi
    if not sweep and dt > 0:
        dt -= 2 * math.pi
    n = max(1, math.ceil(abs(dt) / (math.pi / 2) - 1e-9))
    d = dt / n
    f = 4 / 3 * math.tan(d / 4)
    out = []

    def at(ux, uy):
        return c * rx * ux - s * ry * uy + cx, s * rx * ux + c * ry * uy + cy

    for i in range(n):
        a, b = t0 + i * d, t0 + (i + 1) * d
        out.append(at(math.cos(a) - f * math.sin(a), math.sin(a) + f * math.cos(a))
                   + at(math.cos(b) + f * math.sin(b), math.sin(b) - f * math.cos(b))
                   + at(math.cos(b), math.sin(b)))
    return out


def convert(data):
    pos, out, x, y, sx, sy, last, ctrl, cmd = 0, [], 0, 0, 0, 0, "", None, None

    def emit(name, *v):
        out.append(name + " ".join(("%.3f" % n).rstrip("0").rstrip(".") for n in v).replace("-0 ", "0 "))

    while True:
        m = re.compile(r"[\s,]*").match(data, pos)
        pos = m.end()
        if pos >= len(data):
            return "".join(out)
        if data[pos].isalpha():
            cmd = data[pos]
            pos += 1
        elif cmd in "Zz":
            raise ValueError("number after Z")
        up, rel = cmd.upper(), cmd.islower()
        v = []
        for i in range(COUNT[up]):
            m = (FLAG if up == "A" and i in (3, 4) else NUMBER).match(data, pos)
            if not m:
                raise ValueError("bad number at %d in %s" % (pos, data))
            v.append(float(m.group(1)))
            pos = m.end()
        ox, oy = (x, y) if rel else (0, 0)
        if up == "Z":
            emit("Z")
            x, y = sx, sy
        elif up == "H":
            x = ox + v[0]
            emit("L", x, y)
        elif up == "V":
            y = oy + v[0]
            emit("L", x, y)
        elif up == "A":
            ex, ey = ox + v[5], oy + v[6]
            for curve in arc(x, y, v[0], v[1], v[2], v[3] == 1, v[4] == 1, ex, ey):
                emit("C", *curve)
            x, y = ex, ey
        else:
            p = [(ox + v[i], oy + v[i + 1]) for i in range(0, len(v), 2)]
            if up in "ML":
                emit(up, *p[0])
                if up == "M":
                    sx, sy = p[0]
                    cmd = "l" if rel else "L"
            else:
                mirror = (2 * x - ctrl[0], 2 * y - ctrl[1]) if ctrl and last in ("CS" if up in "CS" else "QT") else (x, y)
                if up == "S":
                    p.insert(0, mirror)
                if up == "T":
                    p.insert(0, mirror)
                ctrl = p[-2]
                if up in "QT":
                    q, e = p
                    p = [(x + 2 / 3 * (q[0] - x), y + 2 / 3 * (q[1] - y)),
                         (e[0] + 2 / 3 * (q[0] - e[0]), e[1] + 2 / 3 * (q[1] - e[1])), e]
                emit("C", *[n for point in p for n in point])
            x, y = p[-1]
        last = up


def main():
    svg_dir, target = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2])
    lines, seen = [], set()
    for category, names in SETS.items():
        for name in names.split():
            assert name not in seen, name
            seen.add(name)
            text = (svg_dir / (name + ".svg")).read_text()
            assert 'viewBox="0 0 24 24"' in text and text.count("<path") == 1, name
            data = re.search(r'\sd="([^"]+)"', text).group(1)
            lines.append("\t".join((category, name, convert(data))))
    target.write_text(HEADER + "\n".join(lines) + "\n")
    print(len(lines), "glyphs,", target.stat().st_size, "bytes")


main()
