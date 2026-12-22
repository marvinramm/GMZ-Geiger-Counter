#!/usr/bin/env python3
# SPDX-License-Identifier: CC-BY-NC-SA-4.0
# Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
"""Puts screenshots of the device, the app and the web interface into frames, for the README.

    python readme_images.py device measure.png needle.png ... -o ../docs/images/geigeros_views.png
    python readme_images.py phone  ../app/docs/screenshots/01-live-en-dark.png ... -o ../docs/images/app_live.png
    python readme_images.py web    desktop.png phone.png -o ../docs/images/web_live.png

Screenshots of the device come from firmware/tools/screenshot.py, those of the app from its screenshot
tests, and those of the web interface from a browser (index.html?demo). The background stays transparent,
so the pictures fit to the light and the dark design of GitHub.
"""

import argparse

from PIL import Image, ImageChops, ImageDraw

SMOOTH = 4  # corners are drawn larger and scaled down


def rounded(size, radius):
    big = Image.new("L", (size[0] * SMOOTH, size[1] * SMOOTH), 0)
    ImageDraw.Draw(big).rounded_rectangle((0, 0, big.width - 1, big.height - 1), radius * SMOOTH, fill=255)
    return big.resize(size, Image.LANCZOS)


def framed(picture, border, outer, inner, body, edge, top=0):
    """The picture with round corners in a body with an edge"""
    size = (picture.width + 2 * border, picture.height + 2 * border + top)
    out = Image.new("RGBA", size, (0, 0, 0, 0))
    out.paste(edge, (0, 0), rounded(size, outer))
    inside = (size[0] - 4, size[1] - 4)
    out.paste(body, (2, 2), rounded(inside, outer - 2))
    out.paste(picture, (border, border + top), rounded(picture.size, inner))
    return out


def device(picture, width):
    picture = picture.resize((width, picture.height * width // picture.width), Image.LANCZOS)
    return framed(picture, 14, 26, 10, (24, 24, 32), (78, 78, 98))


def phone(picture, width):
    picture = picture.resize((width, picture.height * width // picture.width), Image.LANCZOS)
    return framed(picture, 10, 44, 35, (12, 12, 16), (96, 96, 112))


def browser(picture, width):
    picture = picture.resize((width, picture.height * width // picture.width), Image.LANCZOS)
    out = framed(picture, 6, 16, 10, (34, 34, 46), (78, 78, 98), top=26)
    draw = ImageDraw.Draw(out)
    for i, color in enumerate(((255, 95, 87), (254, 188, 46), (40, 200, 64))):
        draw.ellipse((18 + 20 * i, 11, 29 + 20 * i, 22), fill=color)
    return out


def side_by_side(pictures, gap):
    out = Image.new("RGBA", (sum(p.width for p in pictures) + gap * (len(pictures) - 1), max(p.height for p in pictures)), (0, 0, 0, 0))
    x = 0
    for p in pictures:
        out.paste(p, (x, (out.height - p.height) // 2))
        x += p.width + gap
    return out


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("kind", choices=["device", "phone", "web"])
    ap.add_argument("files", nargs="+")
    ap.add_argument("-o", dest="output", required=True)
    ap.add_argument("--width", type=int, help="of one screenshot in pixels")
    a = ap.parse_args()

    pictures = [Image.open(f).convert("RGB") for f in a.files]
    if a.kind == "device":
        out = side_by_side([device(p, a.width or 320) for p in pictures], 28)
    elif a.kind == "phone":
        out = side_by_side([phone(p, a.width or 390) for p in pictures], 32)
    else:  # the desktop page, with the phone in front of its corner
        page = browser(pictures[0], a.width or 1400)
        out = page
        if len(pictures) > 1:
            small = phone(pictures[1], page.width // 5)
            out = Image.new("RGBA", (page.width + small.width // 3, page.height + 40), (0, 0, 0, 0))
            out.paste(page, (0, 0), page)
            at = (out.width - small.width, out.height - small.height)
            shadow = Image.new("RGBA", out.size, (0, 0, 0, 0))
            shadow.paste((0, 0, 0, 90), (at[0] - 8, at[1] + 8), rounded(small.size, 44))
            shadow.putalpha(ImageChops.multiply(shadow.getchannel("A"), out.getchannel("A")))  # only on the page
            out = Image.alpha_composite(out, shadow)
            out.paste(small, at, small)
    out.save(a.output, optimize=True)
    print(f"{a.output}: {out.width} x {out.height}")


if __name__ == "__main__":
    main()
