"""
Turns art/logo.svg into the app's launcher icon: Android vector drawables for the adaptive icon's layers.

Android's vector format has no skewed transforms and no arcs drawn at an angle, both of which the logo uses, so this
flattens every transform into the paths' coordinates, turning arcs into cubic curves first (an affine transform of a
cubic curve is a cubic curve). Only what the logo uses is handled: groups, paths, translate/scale/matrix transforms,
fill and stroke colours, stroke widths, and the path commands M L H V C A Z. A stroke under a skewed or stretched
transform is drawn at one even width, the transform's average scale: Android's vectors can't draw a pen stretched one
way, as the SVG does (the rope's strands' outlines, here).

    python tools/svg_to_vector.py

Writes, in app/src/main/res/drawable/:
  ic_launcher_foreground.xml  the whole logo, filling the icon's visible 72dp square
  ic_launcher_monochrome.xml  the note alone, in one colour, for Android's themed icons
"""
import math
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SVG = ROOT / "art" / "logo.svg"
RES = ROOT / "app" / "src" / "main" / "res" / "drawable"
NS = "{http://www.w3.org/2000/svg}"

# The logo's note: the notehead glyph, the life ring, and the rope that is its stem (a group of strands).
NOTE_IDS = {"text3", "path1", "g7"}

# The life ring's white bands, drawn over the note in the logo. In the one-colour icon they're cut out of it instead.
BAND_IDS = {"path3", "path4", "path5", "path6"}

# The logo's 200-unit square fills the adaptive icon's visible 72dp of its 108dp.
ICON = 108.0
VISIBLE = 72.0


def multiply(a, b):
    """The affine matrix a * b: [b] applied first, then [a]."""
    a1, b1, c1, d1, e1, f1 = a
    a2, b2, c2, d2, e2, f2 = b
    return (
        a1 * a2 + c1 * b2,
        b1 * a2 + d1 * b2,
        a1 * c2 + c1 * d2,
        b1 * c2 + d1 * d2,
        a1 * e2 + c1 * f2 + e1,
        b1 * e2 + d1 * f2 + f1,
    )


IDENTITY = (1.0, 0.0, 0.0, 1.0, 0.0, 0.0)


def transform_of(text):
    """The matrix of an SVG transform attribute: translate, scale and matrix, as the logo uses."""
    m = IDENTITY
    for name, args in re.findall(r"(\w+)\(([^)]*)\)", text or ""):
        v = [float(x) for x in re.findall(r"[-+]?(?:\d*\.\d+|\d+\.?)(?:[eE][-+]?\d+)?", args)]
        if name == "translate":
            t = (1, 0, 0, 1, v[0], v[1] if len(v) > 1 else 0)
        elif name == "scale":
            t = (v[0], 0, 0, v[1] if len(v) > 1 else v[0], 0, 0)
        elif name == "matrix":
            t = tuple(v)
        else:
            sys.exit(f"Unhandled transform: {name}")
        m = multiply(m, t)
    return m


def apply(m, x, y):
    a, b, c, d, e, f = m
    return a * x + c * y + e, b * x + d * y + f


TOKEN = re.compile(r"[A-Za-z]|[-+]?(?:\d*\.\d+|\d+\.?)(?:[eE][-+]?\d+)?")


def segments(d):
    """The path [d] as absolute segments: ("M", p), ("L", p), ("C", p1, p2, p), ("Z",)."""
    tokens = TOKEN.findall(d)
    out = []
    i = 0
    cmd = None
    cur = (0.0, 0.0)
    start = (0.0, 0.0)

    def number():
        nonlocal i
        v = float(tokens[i])
        i += 1
        return v

    while i < len(tokens):
        if tokens[i].isalpha():
            cmd = tokens[i]
            i += 1
            if cmd in "Zz":
                out.append(("Z",))
                cur = start
                continue
        rel = cmd.islower()
        c = cmd.upper()
        ox, oy = cur if rel else (0.0, 0.0)
        if c == "M":
            cur = (ox + number(), oy + number())
            start = cur
            out.append(("M", cur))
            cmd = "l" if rel else "L"  # Further pairs are lines.
        elif c == "L":
            cur = (ox + number(), oy + number())
            out.append(("L", cur))
        elif c == "H":
            cur = ((cur[0] if rel else 0.0) + number(), cur[1])
            out.append(("L", cur))
        elif c == "V":
            cur = (cur[0], (cur[1] if rel else 0.0) + number())
            out.append(("L", cur))
        elif c == "C":
            p1 = (ox + number(), oy + number())
            p2 = (ox + number(), oy + number())
            cur = (ox + number(), oy + number())
            out.append(("C", p1, p2, cur))
        elif c == "A":
            rx, ry, rot = number(), number(), number()
            large, sweep = number() != 0, number() != 0
            end = (ox + number(), oy + number())
            out.extend(arc(cur, rx, ry, rot, large, sweep, end))
            cur = end
        else:
            sys.exit(f"Unhandled path command: {cmd}")
    return out


def arc(p0, rx, ry, rotation, large, sweep, p1):
    """An SVG elliptical arc as cubic curves, each at most a quarter turn (SVG spec, appendix B.2.4)."""
    if p0 == p1:
        return []
    if rx == 0 or ry == 0:
        return [("L", p1)]
    rx, ry = abs(rx), abs(ry)
    phi = math.radians(rotation)
    cos, sin = math.cos(phi), math.sin(phi)
    dx, dy = (p0[0] - p1[0]) / 2, (p0[1] - p1[1]) / 2
    x1 = cos * dx + sin * dy
    y1 = -sin * dx + cos * dy
    scale = (x1 * x1) / (rx * rx) + (y1 * y1) / (ry * ry)
    if scale > 1:
        rx, ry = rx * math.sqrt(scale), ry * math.sqrt(scale)
    num = rx * rx * ry * ry - rx * rx * y1 * y1 - ry * ry * x1 * x1
    den = rx * rx * y1 * y1 + ry * ry * x1 * x1
    k = math.sqrt(max(0.0, num / den))
    if large == sweep:
        k = -k
    cx1, cy1 = k * rx * y1 / ry, -k * ry * x1 / rx
    cx = cos * cx1 - sin * cy1 + (p0[0] + p1[0]) / 2
    cy = sin * cx1 + cos * cy1 + (p0[1] + p1[1]) / 2

    def angle(ux, uy, vx, vy):
        a = math.atan2(ux * vy - uy * vx, ux * vx + uy * vy)
        return a

    theta = angle(1, 0, (x1 - cx1) / rx, (y1 - cy1) / ry)
    delta = angle((x1 - cx1) / rx, (y1 - cy1) / ry, (-x1 - cx1) / rx, (-y1 - cy1) / ry)
    if not sweep and delta > 0:
        delta -= 2 * math.pi
    elif sweep and delta < 0:
        delta += 2 * math.pi
    parts = max(1, math.ceil(abs(delta) / (math.pi / 2)))
    step = delta / parts
    t = 4 / 3 * math.tan(step / 4)

    def point(a):
        x, y = rx * math.cos(a), ry * math.sin(a)
        return cos * x - sin * y + cx, sin * x + cos * y + cy

    def tangent(a):
        x, y = -rx * math.sin(a), ry * math.cos(a)
        return cos * x - sin * y, sin * x + cos * y

    out = []
    a = theta
    for n in range(parts):
        b = a + step
        pa, pb = point(a), point(b)
        ta, tb = tangent(a), tangent(b)
        c1 = (pa[0] + t * ta[0], pa[1] + t * ta[1])
        c2 = (pb[0] - t * tb[0], pb[1] - t * tb[1])
        end = p1 if n == parts - 1 else pb
        out.append(("C", c1, c2, end))
        a = b
    return out


def property_of(element, name, inherited):
    """[element]'s presentation property [name] (fill, stroke, stroke-width), from its style or attribute, else
    [inherited]."""
    style = element.get("style", "")
    m = re.search(rf"(?:^|;)\s*{name}:([^;]+)", style)
    return m.group(1).strip() if m else (element.get(name) or inherited)


class Shape:
    """A path to draw: its [ids] (its own and its groups'), its [fill] and [stroke] colours (or None), its stroke's
    [width] in the logo's units, and its absolute segments [segs]."""

    def __init__(self, ids, fill, stroke, width, segs):
        self.ids, self.fill, self.stroke, self.width, self.segs = ids, fill, stroke, width, segs


def scale_of(m):
    """How much [m] scales lengths, on average: the square root of its area's scale."""
    a, b, c, d, _, _ = m
    return math.sqrt(abs(a * d - b * c))


def shapes(element, matrix, paint, ids, out):
    """Every path under [element], in drawing order, as [Shape]s; [paint] is the (fill, stroke, stroke-width)
    inherited."""
    matrix = multiply(matrix, transform_of(element.get("transform")))
    paint = tuple(property_of(element, n, p) for n, p in zip(("fill", "stroke", "stroke-width"), paint))
    ids = ids | {element.get("id")}
    if element.tag == NS + "path":
        fill, stroke, width = (None if p in (None, "none") else p for p in paint)
        if fill or stroke:
            drawn = float(width or 1) * scale_of(matrix)
            out.append(Shape(ids, fill, stroke, drawn, placed(segments(element.get("d")), matrix)))
    for child in element:
        if child.tag in (NS + "g", NS + "path"):
            shapes(child, matrix, paint, ids, out)
    return out


def number(v):
    s = f"{v:.3f}".rstrip("0").rstrip(".")
    return "0" if s in ("-0", "") else s


def placed(segs, m):
    """[segs] with every point moved by the matrix [m]."""
    return [s if s[0] == "Z" else (s[0], *(apply(m, *p) for p in s[1:])) for s in segs]


def data(segs):
    """Path data for [segs]."""
    parts = []
    for s in segs:
        if s[0] == "Z":
            parts.append("Z")
        else:
            parts.append(s[0] + " ".join(",".join(number(c) for c in p) for p in s[1:]))
    return " ".join(parts)


def subpaths(segs):
    """[segs] split at each move."""
    out = []
    for s in segs:
        if s[0] == "M":
            out.append([])
        out[-1].append(s)
    return out


def area(sub):
    """The signed area of a subpath, by its points: its sign says which way round it goes."""
    points = [s[-1] for s in sub if s[0] != "Z"]
    return sum(x0 * y1 - x1 * y0 for (x0, y0), (x1, y1) in zip(points, points[1:] + points[:1])) / 2


def reversed_subpath(sub):
    """The subpath [sub] the other way round."""
    start = sub[0][1]
    ends = [start] + [s[-1] for s in sub[1:] if s[0] != "Z"]
    drawn = [s for s in sub[1:] if s[0] != "Z"]
    out = [("M", ends[-1])]
    for i in range(len(drawn) - 1, -1, -1):
        s, to = drawn[i], ends[i]
        out.append(("C", s[2], s[1], to) if s[0] == "C" else ("L", to))
    out.append(("Z",))
    return out


def holes(bands, outer_sign):
    """[bands] as subpaths all going the opposite way to [outer_sign], so inside a shape going that way they're holes."""
    out = []
    for segs in bands:
        for sub in subpaths(segs):
            out.extend(reversed_subpath(sub) if (area(sub) > 0) == (outer_sign > 0) else sub)
    return out


def colour(fill):
    """An Android colour from an SVG fill: #rrggbb as #FFrrggbb."""
    if not re.fullmatch(r"#[0-9a-fA-F]{6}", fill):
        sys.exit(f"Unhandled fill: {fill}")
    return "#FF" + fill[1:].upper()


def path_xml(fill, stroke, width, d):
    """A vector drawable's path: filled with [fill] and outlined with [stroke] [width] wide, each if not None."""
    attrs = []
    if fill:
        attrs.append(f'android:fillColor="{fill}"')
    if stroke:
        attrs += [f'android:strokeColor="{stroke}"', f'android:strokeWidth="{number(width)}"']
    attrs.append(f'android:pathData="{d}"')
    return "        <path\n" + "\n".join("            " + a for a in attrs) + " />"


def drawable(paths, comment, clip="M0,0 L200,0 L200,200 L0,200 Z"):
    inset = (ICON - VISIBLE) / 2
    scale = VISIBLE / 200.0
    body = "\n".join(path_xml(*p) for p in paths)
    return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- {comment} Made from art/logo.svg by tools/svg_to_vector.py: edit the SVG and run it again. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <group
        android:translateX="{number(inset)}"
        android:translateY="{number(inset)}"
        android:scaleX="{number(scale)}"
        android:scaleY="{number(scale)}">
        <!-- The logo's square: its waves reach a little past it. -->
        <clip-path android:pathData="{clip}" />
{body}
    </group>
</vector>
"""


def main():
    root = ET.parse(SVG).getroot()
    all_shapes = shapes(root, IDENTITY, (None, None, None), set(), [])
    found = set().union(*(s.ids for s in all_shapes))
    if not (NOTE_IDS | BAND_IDS) <= found:
        missing = ", ".join(sorted((NOTE_IDS | BAND_IDS) - found))
        sys.exit(f"The note's paths ({missing}) aren't in the logo: update NOTE_IDS and BAND_IDS.")
    RES.mkdir(parents=True, exist_ok=True)

    def paint(c):
        return c and colour(c)

    full = [(paint(s.fill), paint(s.stroke), s.width, data(s.segs)) for s in all_shapes]
    black = "#FF000000"
    note = [
        (s.fill and black, s.stroke and black, s.width, data(s.segs)) for s in all_shapes if s.ids & NOTE_IDS
    ]
    # The square, with the ring's bands cut out of it: the note is drawn only outside them.
    square = [("M", (0.0, 0.0)), ("L", (200.0, 0.0)), ("L", (200.0, 200.0)), ("L", (0.0, 200.0)), ("Z",)]
    bands = [s.segs for s in all_shapes if s.ids & BAND_IDS]
    cut = data(square + holes(bands, area(square)))
    (RES / "ic_launcher_foreground.xml").write_text(
        drawable(full, "The launcher icon's foreground: the whole logo."), encoding="utf-8", newline="\n"
    )
    (RES / "ic_launcher_monochrome.xml").write_text(
        drawable(note, "The launcher icon for themed icons: the note alone, in one colour, which Android tints.", cut),
        encoding="utf-8",
        newline="\n",
    )
    print(f"{len(full)} paths in the foreground, {len(note)} in the monochrome icon.")


if __name__ == "__main__":
    main()
