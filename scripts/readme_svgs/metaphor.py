"""The "rod, bait, catch" metaphor card (after Hemingway's The Old Man and the Sea), EN and TR, light and dark.

Written to docs/assets/ by build.py.
"""
from __future__ import annotations

from pathlib import Path

from svgkit import DARK, LIGHT, SERIF, ICON_BARS, esc, f, icon, rect, svg, text

W, H = 1200, 664
CARD_W, CARD_H, CARD_Y = 320, 416, 176
CARD_X = (60, 440, 820)
PANEL_W, PANEL_H, PANEL_DY = 280, 150, 56
WATER_Y = 106  # water surface inside a panel

COPY = {
    "en": dict(
        title="Prosona, explained in one picture",
        desc=("Three cards. The fishing rod is Prosona, the app: a calm EPUB reader with optional offline voices. "
              "The bait is your own EPUB books, plus voice packs if you want to listen. The catch is meaning: "
              "focused reading first, synced listening when you want it. Prosona bundles and sells no books and is "
              "not a screen reader."),
        eyebrow="HOW PROSONA WORKS",
        heading="Prosona is the fishing rod. You bring the bait.",
        sub=[("After Hemingway’s ", None), ("The Old Man and the Sea", "italic"),
             (": the rod is ours, the books are yours, the catch is meaning.", None)],
        cards=[
            dict(label="THE FISHING ROD", name="Prosona",
                 body=["The app: a calm EPUB reader with", "optional offline neural voices.",
                       "It brings the craft, not the books.", "Free and open source (GPL v3)."],
                 chip="No internet permission", tone="moss"),
            dict(label="THE BAIT", name="Your EPUBs + voices",
                 body=["DRM-free EPUBs you own, or free", "classics from Project Gutenberg",
                       "and Standard Ebooks; voice packs", "only if you want to listen."],
                 chip="No books bundled or sold", tone="ember"),
            dict(label="THE CATCH", name="Meaning",
                 body=["Focused reading first; synced", "listening when you want it,",
                       "following the highlight aloud.", "Immersion, meaning and joy."],
                 chip="Yours to keep, offline", tone="hl"),
        ],
        footer=("Prosona bundles and sells no books, and it is not a screen reader: "
                "it reads only the EPUB files you open in it."),
        epub="EPUB",
    ),
    "tr": dict(
        title="Tek resimde Prosona",
        desc=("Üç kart. Olta Prosona'nın kendisidir: isteğe bağlı çevrimdışı seslere sahip sakin bir EPUB okuyucu. "
              "Yem, kendi EPUB kitaplarınız ve dinlemek isterseniz ses paketleridir. Av ise anlamdır: önce odaklı "
              "okuma, istediğinizde eşzamanlı dinleme. Prosona kitap içermez, satmaz ve ekran okuyucu değildir."),
        eyebrow="PROSONA NASIL ÇALIŞIR",
        heading="Prosona oltadır. Yemi siz getirirsiniz.",
        sub=[("Hemingway’in ", None), ("Yaşlı Adam ve Deniz", "italic"),
             ("’inden ilhamla: olta bizden, kitaplar sizden, av ise anlam.", None)],
        cards=[
            dict(label="OLTA", name="Prosona",
                 body=["Uygulama: sakin bir EPUB okuyucu;", "çevrimdışı nöral sesler isteğe bağlı.",
                       "Zanaatı getirir, kitapları değil.", "Özgür ve açık kaynak (GPL v3)."],
                 chip="İnternet izni yok", tone="moss"),
            dict(label="YEM", name="EPUB’larınız + sesler",
                 body=["Sahip olduğunuz DRM’siz EPUB’lar", "ya da Project Gutenberg ve",
                       "Vikikaynak’tan ücretsiz klasikler;", "sesler yalnızca dinlemek için."],
                 chip="Kitap içermez ve satmaz", tone="ember"),
            dict(label="AV", name="Anlam",
                 body=["Önce odaklı okuma; istediğinizde", "eşzamanlı dinleme: doğal sesler",
                       "okurken vurgulanan satırı izleyin.", "Dalın, anlayın, keyfini çıkarın."],
                 chip="Tamamen sizin, çevrimdışı", tone="hl"),
        ],
        footer=("Prosona kitap içermez ve satmaz, ekran okuyucu da değildir: "
                "yalnızca sizin açtığınız EPUB dosyalarını okur."),
        epub="EPUB",
    ),
}


def water(t, pid) -> list[str]:
    """Water band and a gentle wave line along the panel's lower edge, clipped to the panel."""
    wave = f"M0,{WATER_Y}"
    for _ in range(7):
        wave += f" q10,-5 20,0 q10,5 20,0"
    return [f'<g clip-path="url(#{pid})">',
            rect(0, WATER_Y, PANEL_W, PANEL_H - WATER_Y, 0, t["water"]),
            f'<path d="{wave}" fill="none" stroke="{t["water_line"]}" stroke-width="1.5"/>',
            f'<path d="M30,{WATER_Y + 18} h26 M150,{WATER_Y + 26} h34 M210,{WATER_Y + 14} h22" '
            f'stroke="{t["water_line"]}" stroke-width="1.2" stroke-linecap="round" opacity="0.7"/>',
            "</g>"]


def draw_rod(t) -> list[str]:
    out = [icon(14, 14, 36)]
    # Rod: a bending blank from the grip to the tip.
    out.append(f'<path d="M58,128 Q140,70 236,26" fill="none" stroke="{t["ink"]}" stroke-width="3.5" '
               f'stroke-linecap="round"/>')
    out.append(f'<path d="M40,139 L78,116" stroke="{t["ember"]}" stroke-width="9" stroke-linecap="round"/>')
    # Reel.
    out.append(f'<circle cx="88" cy="114" r="9" fill="{t["card"]}" stroke="{t["ink"]}" stroke-width="2.5"/>')
    out.append(f'<circle cx="88" cy="114" r="2.5" fill="{t["ink"]}"/>')
    # Line from the tip, a bobber at the surface and a hook below it.
    out.append(f'<path d="M236,26 Q241,66 238,{WATER_Y - 4}" fill="none" stroke="{t["ink2"]}" stroke-width="1.4"/>')
    out.append(f'<circle cx="238" cy="{WATER_Y - 2}" r="5" fill="{t["ember"]}" stroke="{t["card"]}" stroke-width="1.5"/>')
    out.append(f'<path d="M238,{WATER_Y + 3} V{WATER_Y + 26} q0,9 -7,9 q-6,0 -6,-6" fill="none" '
               f'stroke="{t["ink2"]}" stroke-width="1.6" stroke-linecap="round"/>')
    return out


def draw_bait(t, epub) -> list[str]:
    out = []
    shank = 140
    # Line down to the hook, which dips into the water.
    out.append(f'<path d="M{shank},0 V{WATER_Y + 12} q0,12 -10,12 q-9,0 -9,-9" fill="none" '
               f'stroke="{t["ink2"]}" stroke-width="1.6" stroke-linecap="round"/>')
    # The book (an EPUB) on the left, tied to the shank.
    out.append(f'<path d="M126,38 H{shank}" stroke="{t["ink2"]}" stroke-width="1.4"/>')
    out.append(rect(66, 28, 60, 74, 5, t["ember"]))
    out.append(rect(66, 28, 9, 74, 3, "#7A311B"))
    out.append(f'<path d="M84,44 h32 M84,52 h26" stroke="#F6EEDF" stroke-width="2" stroke-linecap="round" opacity="0.7"/>')
    out.append(text(100, 84, epub, 12, "#F6EEDF", weight="800", anchor="middle", spacing=1))
    # The voice pack on the right: a box with the emblem's five-bar voice wave.
    out.append(f'<path d="M{shank},50 H156" stroke="{t["ink2"]}" stroke-width="1.4"/>')
    out.append(rect(156, 40, 62, 58, 8, t["moss_c"], t["moss"], 1.5))
    k = 0.9
    out.append(f'<g transform="translate({f(187 - 54 * k)} {f(69 - 42 * k)}) scale({k})" fill="{t["on_moss_c"]}">'
               f'<path d="{ICON_BARS}"/></g>')
    return out


def draw_catch(t) -> list[str]:
    out = []
    # A leaping fish whose scales are lines of text, one of them highlighted, voicing a sentence.
    body = "M200,62 C182,30 112,28 80,56 L50,34 L58,62 L50,90 L80,68 C112,96 182,94 200,62 Z"
    out.append(f'<path d="{body}" fill="{t["card"]}" stroke="{t["ink"]}" stroke-width="2.5" stroke-linejoin="round"/>')
    out.append(rect(96, 46, 72, 10, 3, t["hl"]))
    out.append(f'<path d="M100,51 h64 M96,62 h80 M102,73 h58" stroke="{t["ink2"]}" stroke-width="2.4" '
               f'stroke-linecap="round"/>')
    out.append(f'<circle cx="184" cy="56" r="3.2" fill="{t["ink"]}"/>')
    # Sound arcs from the fish's mouth.
    for i, r in enumerate((10, 18, 26)):
        out.append(f'<path d="M{f(208 + r * 0.5)},{f(62 - r * 0.8)} a{r},{r} 0 0 1 0,{f(r * 1.6)}" fill="none" '
                   f'stroke="{t["ember_t"]}" stroke-width="2.2" stroke-linecap="round" opacity="{f(1 - i * 0.25)}"/>')
    # Ripple and droplets where the fish left the water.
    out.append(f'<ellipse cx="128" cy="{WATER_Y + 2}" rx="36" ry="4" fill="none" stroke="{t["water_line"]}" '
               f'stroke-width="1.5"/>')
    for cx, cy, r in ((98, 92, 2.4), (106, 84, 1.8), (160, 94, 2.4), (170, 86, 1.8)):
        out.append(f'<circle cx="{cx}" cy="{cy}" r="{r}" fill="{t["water_line"]}"/>')
    return out


def chip(cx, y, label, tone, t) -> str:
    fill, ink = {"moss": (t["moss_c"], t["on_moss_c"]), "ember": (t["ember_c"], t["on_ember_c"]),
                 "hl": (t["hl"], t["ink"])}[tone]
    w = 26 + len(label) * 7.6
    return (rect(cx - w / 2, y, w, 28, 14, fill)
            + text(cx, y + 18.5, esc(label), 13, ink, weight="700", anchor="middle"))


def operator(cx, cy, kind, t) -> list[str]:
    out = [f'<circle cx="{cx}" cy="{cy}" r="21" fill="{t["bg"]}" stroke="{t["ember_t"]}" stroke-width="2"/>']
    if kind == "plus":
        out.append(f'<path d="M{cx - 8},{cy} h16 M{cx},{cy - 8} v16" stroke="{t["ember_t"]}" stroke-width="3" '
                   f'stroke-linecap="round"/>')
    else:
        out.append(f'<path d="M{cx - 9},{cy} h17 M{cx + 2},{cy - 7} l7,7 l-7,7" fill="none" stroke="{t["ember_t"]}" '
                   f'stroke-width="3" stroke-linecap="round" stroke-linejoin="round"/>')
    return out


def build(lang: str, t: dict) -> str:
    c = COPY[lang]
    defs = "".join(f'<clipPath id="panel{i}"><rect width="{PANEL_W}" height="{PANEL_H}" rx="12"/></clipPath>'
                   for i in range(3))
    body = [rect(0.5, 0.5, W - 1, H - 1, 24, t["bg"], t["line"])]
    body.append(text(W / 2, 58, esc(c["eyebrow"]), 13, t["ember_t"], weight="700", anchor="middle", spacing=2))
    body.append(text(W / 2, 102, esc(c["heading"]), 34, t["ink"], family=SERIF, weight="600", anchor="middle"))
    italic = ' font-style="italic"'
    spans = "".join(f"<tspan{italic if st else ''}>{esc(s)}</tspan>" for s, st in c["sub"])
    body.append(text(W / 2, 138, spans, 17, t["ink2"], anchor="middle"))

    for i, (x, card) in enumerate(zip(CARD_X, c["cards"])):
        cx = x + CARD_W / 2
        stroke = t["ember_t"] if i == 2 else t["line"]
        body.append(rect(x, CARD_Y, CARD_W, CARD_H, 18, t["card"], stroke, 1.5 if i == 2 else 1))
        body.append(text(cx, CARD_Y + 38, esc(card["label"]), 12, t["ember_t"], weight="700", anchor="middle",
                         spacing=1.8))
        px, py = x + 20, CARD_Y + PANEL_DY
        body.append(f'<g transform="translate({px} {py})">')
        body.append(rect(0, 0, PANEL_W, PANEL_H, 12, t["card2"]))
        body.extend(water(t, f"panel{i}"))
        body.extend([draw_rod(t), draw_bait(t, c["epub"]), draw_catch(t)][i])
        body.append("</g>")
        body.append(text(cx, CARD_Y + 250, esc(card["name"]), 26, t["ink"], family=SERIF, weight="600",
                         anchor="middle"))
        for j, line in enumerate(card["body"]):
            body.append(text(cx, CARD_Y + 284 + j * 22, esc(line), 15, t["ink2"], anchor="middle"))
        body.append(chip(cx, CARD_Y + CARD_H - 44, card["chip"], card["tone"], t))

    oy = CARD_Y + PANEL_DY + PANEL_H / 2
    body.extend(operator((CARD_X[0] + CARD_W + CARD_X[1]) // 2, oy, "plus", t))
    body.extend(operator((CARD_X[1] + CARD_W + CARD_X[2]) // 2, oy, "arrow", t))
    body.append(text(W / 2, CARD_Y + CARD_H + 40, esc(c["footer"]), 15, t["ink3"], anchor="middle"))
    return svg(W, H, c["title"], c["desc"], body, defs)


def write_all(out: Path) -> list[Path]:
    """Writes metaphor-{light,dark}.svg and metaphor-tr-{light,dark}.svg into [out]."""
    paths = []
    for lang, prefix in (("en", "metaphor"), ("tr", "metaphor-tr")):
        for t in (LIGHT, DARK):
            path = out / f"{prefix}-{t['name']}.svg"
            path.write_text(build(lang, t), encoding="utf-8")
            paths.append(path)
    return paths
