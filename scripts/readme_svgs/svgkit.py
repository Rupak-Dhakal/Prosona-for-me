"""Shared helpers for Prosona's README SVGs: palettes, font stacks, escaping and small drawing primitives."""
from __future__ import annotations

import math
from xml.sax.saxutils import escape

SERIF = "Literata, Georgia, 'Iowan Old Style', 'Palatino Linotype', Palatino, 'Times New Roman', serif"
SANS = "-apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, 'Helvetica Neue', Arial, 'Noto Sans', sans-serif"
MONO = "ui-monospace, SFMono-Regular, Menlo, Consolas, 'Liberation Mono', monospace"

# Paper, Ink, Ember. Light uses the brand Paper/Ink; dark uses the app's Night palette, so both read as Prosona.
LIGHT = dict(
    name="light", bg="#F7F3EC", card="#FFFDF9", card2="#F0EADF", line="#DDD4C6",
    ink="#1E1B18", ink2="#5C544A", ink3="#857C70",
    ember="#9A3F24", ember_t="#9A3F24", ember_c="#F6DACD", on_ember_c="#3B1306",
    moss="#4A6636", moss_c="#D5E6C3", on_moss_c="#14250A",
    hl="#F3DD9E", wave="#9A3F24", icon_fg="#F6EEDF", water="#DCE4EE", water_line="#9FB0C4",
)
DARK = dict(
    name="dark", bg="#16130F", card="#221E19", card2="#2C2721", line="#3E372F",
    ink="#ECE4D8", ink2="#C2B7A7", ink3="#8F8577",
    ember="#9A3F24", ember_t="#F0A889", ember_c="#6B2D18", on_ember_c="#FFDBCC",
    moss="#B2CE98", moss_c="#354C26", on_moss_c="#CFEAB4",
    hl="#4B3C1C", wave="#F0A889", icon_fg="#F6EEDF", water="#1F2A36", water_line="#4E6175",
)

# The launcher icon's foreground (app/src/main/res/drawable/ic_launcher_foreground.xml), 108 x 108 viewport.
ICON_PAGES = ("M52.5,58C46,53.5 38,52.5 30,54.5L30,74C38,72 46,73 52.5,77Z "
              "M55.5,58C62,53.5 70,52.5 78,54.5L78,74C70,72 62,73 55.5,77Z")
ICON_BARS = ("M42,40a1.8,1.8 0,0 1,1.8,1.8v2.4a1.8,1.8 0,0 1,-3.6,0v-2.4a1.8,1.8 0,0 1,1.8,-1.8z"
             "M48,37a1.8,1.8 0,0 1,1.8,1.8v8.4a1.8,1.8 0,0 1,-3.6,0v-8.4a1.8,1.8 0,0 1,1.8,-1.8z"
             "M54,33a1.8,1.8 0,0 1,1.8,1.8v16.4a1.8,1.8 0,0 1,-3.6,0v-16.4a1.8,1.8 0,0 1,1.8,-1.8z"
             "M60,37a1.8,1.8 0,0 1,1.8,1.8v8.4a1.8,1.8 0,0 1,-3.6,0v-8.4a1.8,1.8 0,0 1,1.8,-1.8z"
             "M66,40a1.8,1.8 0,0 1,1.8,1.8v2.4a1.8,1.8 0,0 1,-3.6,0v-2.4a1.8,1.8 0,0 1,1.8,-1.8z")


def f(v: float) -> str:
    """A compact number: no trailing zeros."""
    s = f"{v:.2f}".rstrip("0").rstrip(".")
    return "0" if s == "-0" else s


def text(x, y, s, size, fill, family=SANS, weight=None, anchor=None, spacing=None, style=None, extra="") -> str:
    attrs = [f'x="{f(x)}"', f'y="{f(y)}"', f'font-family="{family}"', f'font-size="{f(size)}"']
    if weight:
        attrs.append(f'font-weight="{weight}"')
    if anchor:
        attrs.append(f'text-anchor="{anchor}"')
    if spacing is not None:
        attrs.append(f'letter-spacing="{f(spacing)}"')
    if style:
        attrs.append(f'font-style="{style}"')
    attrs.append(f'fill="{fill}"')
    if extra:
        attrs.append(extra)
    return f"<text {' '.join(attrs)}>{s}</text>"


def esc(s: str) -> str:
    return escape(s)


def rect(x, y, w, h, rx, fill, stroke=None, sw=1, extra="") -> str:
    s = f'<rect x="{f(x)}" y="{f(y)}" width="{f(w)}" height="{f(h)}" rx="{f(rx)}" fill="{fill}"'
    if stroke:
        s += f' stroke="{stroke}" stroke-width="{f(sw)}"'
    if extra:
        s += " " + extra
    return s + "/>"


def icon(x, y, size, fg="#F6EEDF", bg="#9A3F24", radius_ratio=0.235) -> str:
    """The Speaking Book emblem: Ember rounded square, open pages under a five-bar voice wave."""
    k = size / 108
    return (f'<g transform="translate({f(x)} {f(y)})">'
            f'{rect(0, 0, size, size, size * radius_ratio, bg)}'
            f'<g transform="scale({k:.5f})" fill="{fg}"><path d="{ICON_PAGES}"/><path d="{ICON_BARS}"/></g></g>')


def star_points(cx, cy, r_out, r_in, n=5, rot=-90) -> str:
    pts = []
    for i in range(n * 2):
        r = r_out if i % 2 == 0 else r_in
        a = math.radians(rot + i * 180 / n)
        pts.append(f"{f(cx + r * math.cos(a))},{f(cy + r * math.sin(a))}")
    return " ".join(pts)


def svg(width, height, title, desc, body, defs="") -> str:
    head = (f'<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="{height}" '
            f'viewBox="0 0 {width} {height}" role="img" aria-labelledby="title desc">\n'
            f'  <title id="title">{esc(title)}</title>\n  <desc id="desc">{esc(desc)}</desc>\n')
    if defs:
        head += f"  <defs>{defs}</defs>\n"
    return head + "\n".join("  " + line for line in body) + "\n</svg>\n"
