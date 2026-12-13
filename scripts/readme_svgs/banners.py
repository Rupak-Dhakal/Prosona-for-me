"""Hero banners (EN, TR; light, dark) and the language-switcher pills. Written to docs/assets/ by build.py."""
from __future__ import annotations

import math
from pathlib import Path

from svgkit import DARK, LIGHT, SANS, SERIF, esc, f, icon, rect, star_points, svg, text

BANNER_COPY = {
    "en": dict(
        file="banner",
        title="Prosona",
        eyebrow="CALM EPUB READER · OPTIONAL OFFLINE NEURAL VOICES",
        subtitle="Reading first, for English and Turkish books",
        tagline=["Read at your own pace.", "Add natural offline voices whenever you want.", "Zero internet."],
        desc=("The Prosona emblem, an open book under a five-bar voice wave, beside the wordmark Prosona. Above it: "
              "calm EPUB reader, optional offline neural voices. Below it: reading first, for English and Turkish "
              "books. A page with its spoken sentence highlighted and sound arcs sits on the right. Tagline: Read "
              "at your own pace. Add natural offline voices whenever you want. Zero internet."),
    ),
    "tr": dict(
        file="banner-tr",
        title="Prosona",
        eyebrow="SAKİN EPUB OKUYUCU · İSTEĞE BAĞLI ÇEVRİMDIŞI SESLER",
        subtitle="Önce okuma: Türkçe ve İngilizce kitaplar için",
        tagline=["Kendi ritminizde okuyun.", "Dilediğinizde doğal, çevrimdışı sesler ekleyin.", "İnternet gerekmez."],
        desc=("Prosona amblemi, beş çubuklu bir ses dalgasının altında açık bir kitap, yanında Prosona yazısı. "
              "Üstünde: sakin EPUB okuyucu, isteğe bağlı çevrimdışı sesler. Altında: önce okuma, Türkçe ve İngilizce "
              "kitaplar için. Sağda okunan cümlesi vurgulanmış bir sayfa ve ses halkaları. Slogan: Kendi ritminizde "
              "okuyun. Dilediğinizde doğal, çevrimdışı sesler ekleyin. İnternet gerekmez."),
    ),
}


def waveform(cx0, cx1, cy, t, max_h=11, step=12) -> list[str]:
    """A faint, symmetric waveform: the sound-wave motif under the wordmark."""
    out = []
    n = int((cx1 - cx0) / step)
    for i in range(n + 1):
        x = cx0 + i * step
        u = i / n
        env = math.sin(math.pi * u) ** 1.6
        h = 2 + max_h * env * (0.55 + 0.45 * abs(math.sin(i * 1.7) * math.cos(i * 0.6)))
        out.append(rect(x - 1.5, cy - h, 3, 2 * h, 1.5, t["wave"]))
    return [f'<g opacity="{0.22 if t is LIGHT else 0.30}">'] + out + ["</g>"]


def page_card(t) -> list[str]:
    """A page: lines of text, the spoken sentence highlighted, a thin listening bar, and sound arcs to its right."""
    x, y, w, h = 904, 62, 212, 196
    out = [rect(x + 0.5, y + 0.5, w, h, 18, t["card"], t["line"])]
    rows = [(150, None), (164, "hl"), (110, "hl"), (158, None), (132, None), (146, None)]
    yy = y + 34
    for width, mark in rows:
        if mark:
            out.append(rect(x + 18, yy - 9, width + 12, 22, 5, t["hl"]))
            out.append(rect(x + 24, yy - 2, width, 8, 4, t["ink2"]))
        else:
            out.append(rect(x + 24, yy - 2, width, 8, 4, t["line"]))
        yy += 24
    # The compact listening bar: progress and a play button.
    out.append(rect(x + 24, y + h - 30, 120, 3, 1.5, t["line"]))
    out.append(rect(x + 24, y + h - 30, 50, 3, 1.5, t["ember_t"]))
    out.append(f'<circle cx="{f(x + w - 36)}" cy="{f(y + h - 28)}" r="13" fill="{t["ember"]}"/>')
    px, py = x + w - 40, y + h - 35
    out.append(f'<path d="M{f(px)} {f(py)} l11 7 -11 7z" fill="#FFFFFF"/>')
    # Sound arcs leaving the page.
    for i, r in enumerate((14, 26, 38)):
        cx, cy = x + w + 6, y + 82
        a = math.radians(38)
        x0, y0 = cx + r * math.cos(-a), cy + r * math.sin(-a)
        x1, y1 = cx + r * math.cos(a), cy + r * math.sin(a)
        op = (1.0, 0.7, 0.4)[i]
        out.append(f'<path d="M{f(x0)} {f(y0)} A{r} {r} 0 0 1 {f(x1)} {f(y1)}" fill="none" stroke="{t["ember_t"]}" '
                   f'stroke-width="3" stroke-linecap="round" opacity="{op}"/>')
    return out


def banner(lang: str, t: dict) -> str:
    c = BANNER_COPY[lang]
    W, H = 1200, 400
    body = [rect(0.5, 0.5, W - 1, H - 1, 28, t["bg"], t["line"])]
    body += waveform(84, 1116, 300, t)
    body.append(icon(84, 74, 168))
    body.append(text(292, 92, esc(c["eyebrow"]), 13, t["ember_t"], weight="700", spacing=2))
    body.append(text(284, 206, esc(c["title"]), 112, t["ink"], family=SERIF, weight="600", spacing=-1.5))
    body.append(text(292, 248, esc(c["subtitle"]), 20, t["ink2"]))
    body += page_card(t)
    a, b, z = (esc(s) for s in c["tagline"])
    dot = f'<tspan fill="{t["ember_t"]}" font-weight="700">  ·  </tspan>'
    body.append(text(600, 360, f'{a}{dot}{b}{dot}<tspan fill="{t["ember_t"]}" font-weight="600">{z}</tspan>', 22,
                     t["ink"], anchor="middle", extra='xml:space="preserve"'))
    return svg(W, H, c["title"], c["desc"], body)


# ---------------------------------------------------------------------------------------------------------- pills
PILL_H = 52


def flag_tr(x, y, w=30, h=20) -> str:
    """Türk bayrağı, drawn as vectors (emoji flags are letters on some systems)."""
    k = h / 20
    cid = "clip-tr"
    return (f'<clipPath id="{cid}"><rect x="{f(x)}" y="{f(y)}" width="{f(w)}" height="{f(h)}" rx="3"/></clipPath>'
            f'<g clip-path="url(#{cid})"><rect x="{f(x)}" y="{f(y)}" width="{f(w)}" height="{f(h)}" fill="#E30A17"/>'
            f'<circle cx="{f(x + 10.5 * k)}" cy="{f(y + 10 * k)}" r="{f(5 * k)}" fill="#FFFFFF"/>'
            f'<circle cx="{f(x + 11.75 * k)}" cy="{f(y + 10 * k)}" r="{f(4 * k)}" fill="#E30A17"/>'
            f'<polygon points="{star_points(x + 16.6 * k, y + 10 * k, 2.6 * k, 1.05 * k, rot=180)}" fill="#FFFFFF"/></g>'
            f'<rect x="{f(x + 0.25)}" y="{f(y + 0.25)}" width="{f(w - 0.5)}" height="{f(h - 0.5)}" rx="3" '
            f'fill="none" stroke="#000000" stroke-opacity="0.18" stroke-width="0.5"/>')


def flag_uk(x, y, w=30, h=20) -> str:
    """The Union Flag, simplified for a 30 x 20 pill icon."""
    cid = "clip-uk"
    x1, y1 = x + w, y + h
    cx, cy = x + w / 2, y + h / 2
    return (f'<clipPath id="{cid}"><rect x="{f(x)}" y="{f(y)}" width="{f(w)}" height="{f(h)}" rx="3"/></clipPath>'
            f'<g clip-path="url(#{cid})"><rect x="{f(x)}" y="{f(y)}" width="{f(w)}" height="{f(h)}" fill="#012169"/>'
            f'<path d="M{f(x)} {f(y)} L{f(x1)} {f(y1)} M{f(x1)} {f(y)} L{f(x)} {f(y1)}" stroke="#FFFFFF" stroke-width="4"/>'
            f'<path d="M{f(x)} {f(y)} L{f(x1)} {f(y1)} M{f(x1)} {f(y)} L{f(x)} {f(y1)}" stroke="#C8102E" stroke-width="1.4"/>'
            f'<path d="M{f(cx)} {f(y)} V{f(y1)} M{f(x)} {f(cy)} H{f(x1)}" stroke="#FFFFFF" stroke-width="6.5"/>'
            f'<path d="M{f(cx)} {f(y)} V{f(y1)} M{f(x)} {f(cy)} H{f(x1)}" stroke="#C8102E" stroke-width="3.6"/></g>'
            f'<rect x="{f(x + 0.25)}" y="{f(y + 0.25)}" width="{f(w - 0.5)}" height="{f(h - 0.5)}" rx="3" '
            f'fill="none" stroke="#000000" stroke-opacity="0.18" stroke-width="0.5"/>')


def pill_action(label: str, flag, width: int, title: str, desc: str) -> str:
    """The prominent Ember pill that switches language: flag, label, arrow."""
    h = PILL_H
    body = [rect(1, 1, width - 2, h - 2, (h - 2) / 2, "#9A3F24", "#C4664A", 1.5)]
    body.append(flag(22, (h - 20) / 2))
    body.append(text(64, h / 2 + 7, esc(label), 19, "#FFFFFF", weight="800", spacing=1.6))
    ax, ay = width - 40, h / 2
    body.append(f'<path d="M{f(ax)} {f(ay)} h18 M{f(ax + 11)} {f(ay - 7)} l7 7 -7 7" fill="none" stroke="#FFFFFF" '
                f'stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"/>')
    return svg(width, h, title, desc, body)


def pill_current(label: str, flag, width: int, t: dict, title: str, desc: str) -> str:
    """The quiet pill for the language you are reading: a check, the flag, the name."""
    h = PILL_H
    fill, stroke, ink = (("#EAE3D7", "#D3C9B9", "#5C544A") if t is LIGHT else ("#221E19", "#4A4238", "#C2B7A7"))
    body = [rect(1, 1, width - 2, h - 2, (h - 2) / 2, fill, stroke, 1.5)]
    cy = h / 2
    body.append(f'<path d="M20 {f(cy)} l5 5 9 -10" fill="none" stroke="{ink}" stroke-width="2.4" '
                f'stroke-linecap="round" stroke-linejoin="round"/>')
    body.append(flag(44, (h - 20) / 2))
    body.append(text(86, h / 2 + 7, esc(label), 19, ink, weight="700", spacing=1.6))
    return svg(width, h, title, desc, body)


def write_all(out: Path) -> list[Path]:
    """Writes the four banners and six switcher pills into [out]."""
    files: dict[str, str] = {}
    for lang in ("en", "tr"):
        for t in (LIGHT, DARK):
            files[f"{BANNER_COPY[lang]['file']}-{t['name']}.svg"] = banner(lang, t)
    files["lang-read-tr.svg"] = pill_action(
        "TÜRKÇE OKU", flag_tr, 300, "Türkçe oku", "Read this page in Turkish: a Turkish flag and TÜRKÇE OKU, with an arrow.")
    files["lang-read-en.svg"] = pill_action(
        "READ IN ENGLISH", flag_uk, 356, "Read in English",
        "Bu sayfayı İngilizce okuyun: İngiliz bayrağı ve READ IN ENGLISH, bir okla.")
    for t in (LIGHT, DARK):
        files[f"lang-current-en-{t['name']}.svg"] = pill_current(
            "ENGLISH", flag_uk, 210, t, "English (current)", "You are reading the English page.")
        files[f"lang-current-tr-{t['name']}.svg"] = pill_current(
            "TÜRKÇE", flag_tr, 204, t, "Türkçe (şu anki)", "Türkçe sayfayı okuyorsunuz.")
    paths = []
    for name, content in files.items():
        path = out / name
        path.write_text(content, encoding="utf-8")
        paths.append(path)
    return paths
