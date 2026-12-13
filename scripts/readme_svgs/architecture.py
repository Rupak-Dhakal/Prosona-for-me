"""Prosona's architecture at a glance, light and dark: files in, on-device pipeline, storage, zero network.

Written to docs/assets/ by build.py.
"""
from __future__ import annotations

from pathlib import Path

from svgkit import DARK, LIGHT, MONO, SANS, SERIF, esc, f, rect, svg, text

W, H = 1200, 824
SB_X, SB_Y, SB_R, SB_B = 250, 172, 1160, 750      # sandbox boundary
A_X, A_W = 274, 262                                # :core
B_X, B_W = 580, 282                                # TTS
C_X, C_W = 906, 230                                # playback
ROW_Y, ROW_H = 204, 320
ST_Y, ST_H = 570, 74                               # storage row
BK_Y, BK_H = 668, 58                               # backup row
LC_X, LC_W = 40, 174                               # your files column


def arrow(x1, y, x2, t, both=False, color=None) -> list[str]:
    c = color or t["ink2"]
    out = [f'<path d="M{f(x1 + (7 if both else 0))},{f(y)} H{f(x2 - 7)}" stroke="{c}" stroke-width="2"/>',
           f'<path d="M{f(x2 - 9)},{f(y - 5)} L{f(x2)},{f(y)} L{f(x2 - 9)},{f(y + 5)} Z" fill="{c}"/>']
    if both:
        out.append(f'<path d="M{f(x1 + 9)},{f(y - 5)} L{f(x1)},{f(y)} L{f(x1 + 9)},{f(y + 5)} Z" fill="{c}"/>')
    return out


def card(x, y, w, h, t, fill=None, stroke=None) -> str:
    return rect(x, y, w, h, 14, fill or t["card"], stroke or t["line"], 1)


def head(x, y, title, tag, t, mono=False) -> list[str]:
    return [text(x, y, esc(title), 16, t["ink"], family=MONO if mono else SANS, weight="700"),
            text(x, y + 20, esc(tag), 12, t["ink3"])]


def row(x, y, name, desc, t, mono=True) -> list[str]:
    return [text(x, y, esc(name), 13.5, t["ink"], family=MONO if mono else SANS, weight="600"),
            text(x, y + 17, esc(desc), 12, t["ink3"])]


def cloud(cx, cy, t) -> list[str]:
    d = (f"M{cx - 46},{cy + 18} a18,18 0 0 1 4,-35 a24,24 0 0 1 44,-10 a20,20 0 0 1 36,12 "
         f"a17,17 0 0 1 8,33 Z")
    return [f'<path d="{d}" fill="{t["card"]}" stroke="{t["ink3"]}" stroke-width="1.5" stroke-dasharray="4 3"/>',
            text(cx + 2, cy + 6, "Internet", 13, t["ink3"], weight="600", anchor="middle")]


def blocked(cx, cy, t) -> list[str]:
    return [f'<circle cx="{cx}" cy="{cy}" r="11" fill="{t["bg"]}" stroke="{t["ember_t"]}" stroke-width="2"/>',
            f'<path d="M{cx - 4.5},{cy - 4.5} l9,9 M{cx + 4.5},{cy - 4.5} l-9,9" stroke="{t["ember_t"]}" '
            f'stroke-width="2.2" stroke-linecap="round"/>']


def perm_chips(y, t) -> list[str]:
    perms = ["FOREGROUND_SERVICE", "FOREGROUND_SERVICE_MEDIA_PLAYBACK", "WAKE_LOCK", "POST_NOTIFICATIONS"]
    label = "PERMISSIONS"
    widths = [len(p) * 7.25 + 20 for p in perms]
    no_net_w = len("INTERNET") * 7.25 + 44
    label_w = 104
    gap = 8
    total = label_w + sum(widths) + no_net_w + gap * len(perms)
    x = (W - total) / 2
    out = [text(x, y + 18, label, 11, t["ink3"], weight="700", spacing=1.4)]
    x += label_w
    for p, w in zip(perms, widths):
        out.append(rect(x, y, w, 28, 8, t["card"], t["line"]))
        out.append(text(x + w / 2, y + 18.5, p, 12, t["ink2"], family=MONO, anchor="middle"))
        x += w + gap
    out.append(rect(x, y, no_net_w, 28, 8, t["ember_c"], t["ember_t"]))
    out.append(f'<path d="M{f(x + 12)},{f(y + 9)} l10,10 M{f(x + 22)},{f(y + 9)} l-10,10" stroke="{t["on_ember_c"]}" '
               f'stroke-width="2" stroke-linecap="round"/>')
    tx = x + 32 + (no_net_w - 40) / 2
    out.append(text(tx, y + 18.5, "INTERNET", 12, t["on_ember_c"], family=MONO, anchor="middle", weight="700",
                    extra='text-decoration="line-through"'))
    return out


def build(t: dict) -> str:
    b = [rect(0.5, 0.5, W - 1, H - 1, 24, t["bg"], t["line"])]
    # Header.
    b.append(text(48, 58, "UNDER THE HOOD", 13, t["ember_t"], weight="700", spacing=2))
    b.append(text(48, 98, "From an EPUB file to a spoken, highlighted page", 32, t["ink"], family=SERIF, weight="600"))
    b.append(text(48, 130, "Every step runs on the phone. The app declares no INTERNET permission, so nothing can "
                  "leave the device.", 16, t["ink2"]))
    # The internet stays outside: a dashed cloud, a cut line, the boundary.
    b.extend(cloud(1082, 78, t))
    b.append(f'<path d="M1084,98 V{SB_Y}" stroke="{t["ink3"]}" stroke-width="1.5" stroke-dasharray="4 4"/>')
    b.extend(blocked(1084, 136, t))

    # Sandbox boundary and its label.
    b.append(rect(SB_X, SB_Y, SB_R - SB_X, SB_B - SB_Y, 20, "none", t["ember_t"], 1.5,
                  'stroke-dasharray="7 5"'))
    lab = "APP.PROSONA · PRIVATE APP SANDBOX · NO INTERNET PERMISSION"
    lw = len(lab) * 8.1 + 24
    b.append(rect(SB_X + 22, SB_Y - 13, lw, 26, 13, t["bg"], t["ember_t"], 1.2))
    b.append(text(SB_X + 22 + lw / 2, SB_Y + 4.5, lab, 11.5, t["ember_t"], weight="700", anchor="middle", spacing=1.2))

    # Your files, outside the sandbox.
    b.append(text(LC_X, ROW_Y + 22, "YOUR FILES", 12, t["ink3"], weight="700", spacing=1.6))
    b.append(text(LC_X, ROW_Y + 42, "picked with Android’s", 12, t["ink3"]))
    b.append(text(LC_X, ROW_Y + 58, "system file picker (SAF)", 12, t["ink3"]))
    files = [
        (ROW_Y + 100, 84, "EPUB books", ["DRM-free files", "that you open"]),
        (ST_Y, ST_H, "Voices, fonts", [".tar.bz2 · TTF / OTF", "imported once"]),
        (BK_Y, BK_H, "Backups", [".prosona.json · .zip"]),
    ]
    for y, h, name, lines in files:
        b.append(card(LC_X, y, LC_W, h, t))
        b.append(text(LC_X + 14, y + 24, esc(name), 14, t["ink"], weight="700"))
        for i, line in enumerate(lines):
            b.append(text(LC_X + 14, y + 42 + i * 16, esc(line), 12, t["ink3"]))
    b.extend(arrow(LC_X + LC_W + 2, ROW_Y + 142, A_X - 2, t))
    b.extend(arrow(LC_X + LC_W + 2, ST_Y + ST_H / 2, A_X - 2, t))
    b.extend(arrow(LC_X + LC_W + 2, BK_Y + BK_H / 2, A_X - 2, t, both=True))

    # Column A: :core.
    b.append(card(A_X, ROW_Y, A_W, ROW_H, t))
    b.extend(head(A_X + 16, ROW_Y + 30, ":core", "pure Kotlin/JVM · no android.* code", t, mono=True))
    core = [("XhtmlBlockExtractor", "EPUB XHTML → text blocks"),
            ("TextCleaner", "tidy text, offsets kept"),
            ("Segmenter", "sentences with exact offsets"),
            ("SpeechNormalizer", "abbreviations, numerals → speech"),
            ("PronunciationReplacer", "your dictionary rules"),
            ("BookCastAnalyzer", "who speaks, in plays and prose")]
    for i, (n, d) in enumerate(core):
        b.extend(row(A_X + 16, ROW_Y + 76 + i * 40, n, d, t))

    b.extend(arrow(A_X + A_W + 2, ROW_Y + ROW_H / 2, B_X - 2, t, color=t["ember_t"]))

    # Column B: offline neural TTS.
    b.append(card(B_X, ROW_Y, B_W, ROW_H, t))
    b.extend(head(B_X + 16, ROW_Y + 30, "Offline neural TTS", "sherpa-onnx on ONNX Runtime, on device", t))
    ix, iw = B_X + 16, B_W - 32
    y = ROW_Y + 62
    b.append(rect(ix, y, iw, 40, 9, t["card2"]))
    b.append(text(ix + 12, y + 17, "EngineManager", 13.5, t["ink"], family=MONO, weight="600"))
    b.append(text(ix + 12, y + 32, "one synth thread, one engine loaded", 11.5, t["ink3"]))
    y += 50
    b.append(rect(ix, y, iw, 72, 9, t["ember_c"]))
    b.append(text(ix + 12, y + 19, "QUALITY", 11, t["on_ember_c"], weight="800", spacing=1.4))
    b.append(text(ix + 12, y + 39, "Supertonic 3 · 44.1 kHz", 14, t["on_ember_c"], weight="700"))
    b.append(text(ix + 12, y + 57, "10 voices (EN, TR) · voice cast", 12, t["on_ember_c"]))
    y += 82
    b.append(rect(ix, y, iw, 72, 9, t["moss_c"]))
    b.append(text(ix + 12, y + 19, "ECO", 11, t["on_moss_c"], weight="800", spacing=1.4))
    b.append(text(ix + 12, y + 39, "Piper (VITS) · 22.05 kHz", 14, t["on_moss_c"], weight="700"))
    b.append(text(ix + 12, y + 57, "one voice per language", 12, t["on_moss_c"]))
    y += 82
    b.append(rect(ix, y, iw, 40, 9, t["card2"]))
    b.append(text(ix + 12, y + 17, "ResourceGovernor", 13.5, t["ink"], family=MONO, weight="600"))
    b.append(text(ix + 12, y + 32, "buffer pacing · steps 5→4→3, no reload", 11.5, t["ink3"]))

    b.extend(arrow(B_X + B_W + 2, ROW_Y + ROW_H / 2, C_X - 2, t, color=t["ember_t"]))
    b.append(text((B_X + B_W + C_X) / 2, ROW_Y + ROW_H / 2 - 10, "PCM", 10.5, t["ink3"], family=MONO,
                  anchor="middle", weight="600"))

    # Column C: playback and reading.
    b.append(card(C_X, ROW_Y, C_W, ROW_H, t))
    b.extend(head(C_X + 16, ROW_Y + 30, "Playback & reading", "one actor, synced to what you hear", t))
    play = [("PlaybackEngine", "→ AudioTrack · skip, speed", True),
            ("Synced highlight", "follows the audible position", False),
            ("Media session", "Bluetooth, lock screen, headset", False),
            ("Sleep timer", "minutes or end of chapter", False),
            ("Reader", "pages or scroll · 5 themes", False)]
    for i, (n, d, mono) in enumerate(play):
        b.extend(row(C_X + 16, ROW_Y + 76 + i * 46, n, d, t, mono=mono))

    # Storage row.
    b.append(text(A_X, ST_Y - 12, "ON-DEVICE STORAGE", 11, t["ink3"], weight="700", spacing=1.4))
    store = [(A_X, A_W, "filesDir", ["books, covers, voice models,", "custom fonts"]),
             (B_X, 150, "DataStore", ["settings and", "preferences"]),
             (B_X + 166, C_X + C_W - (B_X + 166), "Room v5",
              ["library, shelves, positions, bookmarks, quotes,", "pronunciation rules, voice casts, sessions"])]
    for x, w, n, lines in store:
        b.append(card(x, ST_Y, w, ST_H, t, fill=t["card2"]))
        b.append(text(x + 16, ST_Y + 24, n, 14, t["ink"], family=MONO, weight="700"))
        for i, line in enumerate(lines):
            b.append(text(x + 16, ST_Y + 44 + i * 16, esc(line), 12, t["ink3"]))

    # Backup row.
    b.append(card(A_X, BK_Y, C_X + C_W - A_X, BK_H, t, fill=t["card2"]))
    b.append(text(A_X + 16, BK_Y + 24, esc("Backup & restore"), 14, t["ink"], weight="700"))
    b.append(text(A_X + 16, BK_Y + 43, "A .prosona.json with your library data, or a .prosona.zip with the EPUBs too. "
                  "Dinle’s .dinle.* files still restore. Merges, never wipes.", 12, t["ink3"]))

    b.extend(perm_chips(H - 58, t))
    return svg(W, H, "Prosona architecture",
               "Your EPUBs, voice packs, fonts and backups come in through Android's file picker. Inside the app "
               "sandbox, the :core text pipeline (XhtmlBlockExtractor, TextCleaner, Segmenter, SpeechNormalizer, "
               "PronunciationReplacer, BookCastAnalyzer) feeds an offline neural TTS stage (EngineManager with "
               "Supertonic 3 Quality and Piper Eco, paced by ResourceGovernor), which feeds playback "
               "(PlaybackEngine to AudioTrack, synced highlight, media session, sleep timer). Data lives in "
               "filesDir, DataStore and Room v5. The internet is outside the boundary: the app has no INTERNET "
               "permission.", b)


def write_all(out: Path) -> list[Path]:
    """Writes architecture-light.svg and architecture-dark.svg into [out]."""
    paths = []
    for t in (LIGHT, DARK):
        path = out / f"architecture-{t['name']}.svg"
        path.write_text(build(t), encoding="utf-8")
        paths.append(path)
    return paths
