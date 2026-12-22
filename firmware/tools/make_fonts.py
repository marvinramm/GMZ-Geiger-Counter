#!/usr/bin/env python3
"""Generates the LVGL fonts of GeigerOS (src/ui/Fonts.c, Fonts.h).

Text: Montserrat Medium (SIL OFL 1.1) with Latin-1, so all interface languages have their accents.
Icons: Font Awesome 5 Free (SIL OFL 1.1). Both files come with the LVGL library.

    pip install pillow fonttools
    python make_fonts.py [path to the lvgl library]
"""

import io
import sys
from pathlib import Path

from fontTools.ttLib import TTFont
from PIL import Image, ImageDraw, ImageFont

LVGL = Path(sys.argv[1]) if len(sys.argv) > 1 else Path.home() / "Documents/Arduino/libraries/lvgl"
SRC = LVGL / "scripts/generators/built_in_font"
OUT = Path(__file__).resolve().parent.parent / "GeigerOS/src/ui"

LATIN = list(range(0x20, 0x7F)) + list(range(0xA1, 0x100)) + [0x152, 0x153, 0x2013, 0x2026, 0x20AC, 0x2265, 0x3BC]
DIGITS = [ord(c) for c in " +-.,:%/<>0123456789"]
NUMBERS = sorted(set(DIGITS + [ord(c) for c in "CPMSRhmremvsµV±"]))

ICONS = {
    "RADIATION": 0xF7B9, "BLUETOOTH": 0xF294, "WIFI": 0xF1EB, "SDCARD": 0xF7C2, "BELL": 0xF0F3, "BELL_OFF": 0xF1F6,
    "VOLUME": 0xF028, "MUTE": 0xF6A9, "BULB": 0xF0EB, "LOCK": 0xF023, "UNLOCK": 0xF09C, "GEAR": 0xF013, "CHART": 0xF201,
    "GAUGE": 0xF3FD, "PERSON": 0xF183, "BRAIN": 0xF5DC, "STOPWATCH": 0xF2F2, "BACK": 0xF053, "NEXT": 0xF054, "CHECK": 0xF00C, "CLOSE": 0xF00D,
    "POWER": 0xF011, "RESTART": 0xF2F9, "MOON": 0xF186, "SUN": 0xF185, "ROTATE": 0xF2F1, "PLAY": 0xF04B, "STOP": 0xF04D,
    "TRASH": 0xF2ED, "DOWNLOAD": 0xF019, "INFO": 0xF05A, "WARNING": 0xF071, "BOLT": 0xF0E7, "CLOCK": 0xF017, "GLOBE": 0xF0AC,
    "PALETTE": 0xF53F, "BALANCE": 0xF24E, "PLUG": 0xF1E6, "PHONE": 0xF3CD, "LINK": 0xF0C1, "HAND": 0xF25A, "FILE": 0xF15C,
    "BAT_FULL": 0xF240, "BAT_3": 0xF241, "BAT_2": 0xF242, "BAT_1": 0xF243, "BAT_0": 0xF244, "HEART": 0xF21E, "PLUS": 0xF067,
    "MINUS": 0xF068, "CHIP": 0xF2DB, "SLIDERS": 0xF1DE, "LEAF": 0xF06C, "ATOM": 0xF5D2, "FLASK": 0xF0C3, "REFRESH": 0xF021,
}


def glyph(font, code, ascent):
    """4 bit bitmap (rows not padded, as LVGL expects), box and advance width of one character."""
    ch = chr(code)
    adv = font.getlength(ch)
    box = font.getbbox(ch, anchor="ls")
    w, h = box[2] - box[0], box[3] - box[1]
    if w <= 0 or h <= 0:
        return b"", 0, 0, 0, 0, adv
    im = Image.new("L", (w, h), 0)
    ImageDraw.Draw(im).text((-box[0], -box[1]), ch, font=font, fill=255, anchor="ls")
    crop = im.getbbox()
    if not crop:
        return b"", 0, 0, 0, 0, adv
    im = im.crop(crop)
    x, top = box[0] + crop[0], box[1] + crop[1]
    w, h = im.size
    nib = [min(15, (p + 8) // 17) for p in im.tobytes()]
    if len(nib) % 2:
        nib.append(0)
    return bytes(nib[i] << 4 | nib[i + 1] for i in range(0, len(nib), 2)), w, h, x, -(top + h), adv


def emit(name, font, codes, line=None):
    codes = sorted(set(codes))
    bitmaps, desc = bytearray(), ["  { .bitmap_index = 0, .adv_w = 0, .box_w = 0, .box_h = 0, .ofs_x = 0, .ofs_y = 0 },"]
    top = bottom = 0
    for c in codes:
        data, w, h, x, y, adv = glyph(font, c, 0)
        desc.append(f"  {{ .bitmap_index = {len(bitmaps)}, .adv_w = {round(adv * 16)}, .box_w = {w}, .box_h = {h}, .ofs_x = {x}, .ofs_y = {y} }},")
        bitmaps += data
        top, bottom = max(top, y + h), min(bottom, y)
    height = line or (top - bottom)
    base = -bottom + max(0, (height - (top - bottom)) // 2)

    # Runs of consecutive characters become ranges, everything else goes into a sparse list
    runs, i = [], 0
    while i < len(codes):
        j = i
        while j + 1 < len(codes) and codes[j + 1] == codes[j] + 1:
            j += 1
        runs.append((i, j))
        i = j + 1
    big = [r for r in runs if r[1] - r[0] >= 8]
    maps, lists, pos = [], [], 0
    def sparse(idx):
        if not idx:
            return
        first = codes[idx[0]]
        n = len(lists)
        lists.append(f"static const uint16_t {name}_list{n}[] = {{ {', '.join(hex(codes[k] - first) for k in idx)} }};")
        maps.append(f"  {{ .range_start = {first}, .range_length = {codes[idx[-1]] - first + 1}, .glyph_id_start = {idx[0] + 1}, .unicode_list = {name}_list{n}, "
                    f".glyph_id_ofs_list = NULL, .list_length = {len(idx)}, .type = LV_FONT_FMT_TXT_CMAP_SPARSE_TINY }},")
    for a, b in big + [(len(codes), len(codes))]:
        sparse(list(range(pos, a)))
        if a < len(codes):
            maps.append(f"  {{ .range_start = {codes[a]}, .range_length = {b - a + 1}, .glyph_id_start = {a + 1}, .unicode_list = NULL, "
                        f".glyph_id_ofs_list = NULL, .list_length = 0, .type = LV_FONT_FMT_TXT_CMAP_FORMAT0_TINY }},")
        pos = b + 1
    rows = "\n".join("  " + "".join(f"{v}," for v in bitmaps[k:k + 40]) for k in range(0, len(bitmaps), 40))
    nl = "\n"
    return f"""
/* {name}: {len(codes)} characters, {len(bitmaps)} bytes */
static const uint8_t {name}_bitmap[] = {{
{rows}
}};
static const lv_font_fmt_txt_glyph_dsc_t {name}_glyphs[] = {{
{nl.join(desc)}
}};
{nl.join(lists)}
static const lv_font_fmt_txt_cmap_t {name}_cmaps[] = {{
{nl.join(maps)}
}};
static const lv_font_fmt_txt_dsc_t {name}_dsc = {{
  .glyph_bitmap = {name}_bitmap, .glyph_dsc = {name}_glyphs, .cmaps = {name}_cmaps, .kern_dsc = NULL, .kern_scale = 0,
  .cmap_num = {len(maps)}, .bpp = 4, .kern_classes = 0, .bitmap_format = LV_FONT_FMT_TXT_PLAIN,
}};
const lv_font_t {name} = {{
  .get_glyph_dsc = lv_font_get_glyph_dsc_fmt_txt, .get_glyph_bitmap = lv_font_get_bitmap_fmt_txt,
  .line_height = {height}, .base_line = {base}, .subpx = LV_FONT_SUBPX_NONE,
  .underline_position = -2, .underline_thickness = 1, .dsc = &{name}_dsc,
}};
""", len(bitmaps)


def main():
    text = str(SRC / "Montserrat-Medium.ttf")
    wanted = {c for c in LATIN if c in TTFont(text).getBestCmap()}
    woff = TTFont(SRC / "FontAwesome5-Solid+Brands+Regular.woff")
    missing = [n for n, c in ICONS.items() if c not in woff.getBestCmap()]
    if missing:
        sys.exit(f"icons not in the font: {missing}")
    woff.flavor = None
    buf = io.BytesIO()
    woff.save(buf)

    parts = []
    for name, size, codes, line in (("font_small", 14, wanted, 18), ("font_text", 17, wanted, 22), ("font_title", 22, wanted, 28),
                                    ("font_number", 32, NUMBERS, None), ("font_huge", 60, DIGITS, None)):
        parts.append((name, *emit(name, ImageFont.truetype(text, size), codes, line)))
    for name, size in (("icons_16", 16), ("icons_24", 24), ("icons_48", 48)):
        parts.append((name, *emit(name, ImageFont.truetype(io.BytesIO(buf.getvalue()), size), ICONS.values())))

    note = ("/* Generated by firmware/tools/make_fonts.py, do not edit.\n"
            " * Montserrat: Copyright The Montserrat Project Authors, SIL Open Font License 1.1\n"
            " * Icons: Font Awesome 5 Free, Copyright Fonticons, Inc., SIL Open Font License 1.1 */\n")
    OUT.mkdir(parents=True, exist_ok=True)
    (OUT / "Fonts.c").write_text(note + '\n#include "Fonts.h"\n' + "".join(p[1] for p in parts), encoding="utf-8")
    head = note + "\n#pragma once\n\n#include <lvgl.h>\n\n#ifdef __cplusplus\nextern \"C\" {\n#endif\n"
    head += "".join(f"extern const lv_font_t {p[0]};\n" for p in parts) + "#ifdef __cplusplus\n}\n#endif\n\n"
    for n, c in ICONS.items():
        head += f'#define ICON_{n} "' + "".join(f"\\x{b:02X}" for b in chr(c).encode()) + '"\n'
    (OUT / "Fonts.h").write_text(head, encoding="utf-8")
    print(", ".join(f"{p[0]} {p[2]} B" for p in parts))


main()
