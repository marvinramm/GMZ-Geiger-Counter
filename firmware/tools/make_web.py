#!/usr/bin/env python3
"""Turns the web interface (firmware/web/index.html) into a C++ header for the firmware.

    python make_web.py            writes GeigerOS/src/net/WebPage.h
    python make_web.py --check    only reports the size, fails if the header is out of date

The page is made smaller (comments, indentation, spaces next to punctuation, the simulated device
for ?demo), protected with a Content-Security-Policy that only allows its own script, and compressed
with gzip. The same input always gives the same output. Only needs the Python standard library.
"""

import argparse
import base64
import hashlib
import re
import sys
import zlib
from pathlib import Path

FIRMWARE = Path(__file__).resolve().parent.parent
SOURCE = FIRMWARE / "web" / "index.html"
TARGET = FIRMWARE / "GeigerOS" / "src" / "net" / "WebPage.h"
WARN_SIZE = 48 * 1024

# A slash after one of these starts a regular expression, otherwise it is a division
BEFORE_REGEX = set("(,=:[!&|?{};+-*%<>~^")
WORD = re.compile(r"[\w$\u0080-\uffff]")


def js_tokens(code):
    """Yields (kind, text): 'code' for single characters, 'text' for strings, templates and regular expressions.

    Comments are left out. A template with ${...} is kept as one piece, also the code in it.
    """
    i, n = 0, len(code)
    last = ""  # last character that isn't white space
    while i < n:
        c = code[i]
        if code.startswith("//", i):
            i = code.find("\n", i)
            if i < 0:
                return
            continue
        if code.startswith("/*", i):
            i = code.index("*/", i) + 2
            continue
        start = i
        if c in "'\"":
            i += 1
            while code[i] != c:
                if code[i] == "\n":
                    raise ValueError("string without end: " + code[start:i])
                i += 2 if code[i] == "\\" else 1
            i += 1
        elif c == "`":
            i = template_end(code, i)
        elif c == "/" and (last == "" or last in BEFORE_REGEX):
            i += 1
            in_class = False
            while code[i] != "/" or in_class:
                if code[i] == "\n":
                    raise ValueError("regular expression without end: " + code[start:i])
                in_class = code[i] == "[" or (in_class and code[i] != "]")
                i += 2 if code[i] == "\\" else 1
            i += 1
            while i < n and code[i].isalpha():
                i += 1
        else:
            i += 1
            yield "code", c
            if not c.isspace():
                last = c
            continue
        yield "text", code[start:i]
        last = "x"


def template_end(code, i):
    i += 1
    while code[i] != "`":
        if code[i] == "\\":
            i += 2
        elif code.startswith("${", i):
            depth, i = 1, i + 2
            while depth:
                if code[i] == "`":
                    i = template_end(code, i)
                    continue
                if code[i] in "'\"":
                    quote, i = code[i], i + 1
                    while code[i] != quote:
                        i += 2 if code[i] == "\\" else 1
                depth += {"{": 1, "}": -1}.get(code[i], 0)
                i += 1
        else:
            i += 1
    return i + 1


def shrink_js(code):
    out = []  # pieces; white space is only added when the next piece is known
    space = ""
    for kind, text in js_tokens(code):
        if kind == "code" and text.isspace():
            space = "\n" if "\n" in (space, text) else " "
            continue
        before, after = out[-1][-1] if out else "", text[0]
        if space == "\n":
            # A line break may end a statement. It is only left out where that can't be the case
            if before and before not in "{([,;:?&|=" and after not in ")],;:?.&|=":
                out.append("\n")
        elif space:
            words = WORD.match(before or " ") and WORD.match(after)
            if words or (before + after) in ("++", "--", "+-", "-+", "//", "/*"):
                out.append(" ")
        out.append(text)
        space = ""
    return "".join(out)


def shrink_css(code):
    code = re.sub(r"/\*.*?\*/", "", code, flags=re.S)
    parts = re.split(r"(\"[^\"\n]*\")", code)  # quoted texts stay as they are
    for i in range(0, len(parts), 2):
        s = re.sub(r"\s+", " ", parts[i])
        parts[i] = re.sub(r"\s*([{};,])\s*", r"\1", s).replace(";}", "}")
    return "".join(parts).strip()


def by_language(js):
    """Turns the table of texts, so that texts of the same language are next to each other."""
    start = js.index("`", js.index("const TEXT=")) + 1
    end = js.index("`", start)
    rows = [line.split("|") for line in js[start:end].strip().split("\n")]
    wrong = [r[0] for r in rows if len(r) != 7 or not all(r)]
    if wrong or len({r[0] for r in rows}) != len(rows):
        raise ValueError(f"texts incomplete or twice: {wrong}")
    return js[:start] + "\n".join("|".join(column) for column in zip(*rows)) + js[end:]


def shrink(html):
    html = re.sub(r"[ \t]*// <demo>.*?// </demo>[^\n]*\n", "", html, flags=re.S)
    style = re.search(r"<style>(.*?)</style>", html, re.S)
    script = re.search(r"<script>(.*?)</script>", html, re.S)
    css, js = shrink_css(style[1]), by_language(shrink_js(script[1]).strip())

    def markup(s):
        s = re.sub(r"<!--.*?-->", "", s, flags=re.S)
        return re.sub(r">\s+<", "><", s).strip()

    page = markup(html[:style.start()]) + "<style>" + css + "</style>" + markup(html[style.end():script.start()])
    page += "<script>" + js + "</script>" + markup(html[script.end():])
    # Even if a text from outside ever got into the page as HTML, it couldn't run
    digest = base64.b64encode(hashlib.sha256(js.encode()).digest()).decode()
    page, count = re.subn(r"script-src 'unsafe-inline'", f"script-src 'sha256-{digest}'", page)
    if count != 1:
        raise ValueError("Content-Security-Policy not found")
    return page


def compress(page):
    """gzip. Styles, icons, program and each language get their own code tables, which saves some bytes."""
    table = page.index("`", page.index("const TEXT=")) + 1
    end = page.index("`", table)
    cuts = [page.index("<style>"), page.index("</style>"), page.index("<script>"), table]
    cuts += [i + 1 for i in range(table, end) if page[i] == "\n"] + [end]
    packer = zlib.compressobj(9, zlib.DEFLATED, 31, 9)
    data = b""
    for start, stop in zip([0] + cuts, cuts + [len(page)]):
        data += packer.compress(page[start:stop].encode()) + packer.flush(zlib.Z_PARTIAL_FLUSH)
    data += packer.flush()
    # The header without time and operating system, so the output is the same everywhere
    return data[:4] + b"\0\0\0\0\2\xff" + data[10:]


def build(source=SOURCE):
    """The compressed page and its ETag."""
    page = shrink(source.read_text(encoding="utf-8"))
    data = compress(page)
    if zlib.decompress(data, 31).decode() != page:
        raise ValueError("compression failed")
    return data, hashlib.sha256(page.encode()).hexdigest()[:16], len(page)


def header(data, etag):
    rows = "\n".join("  " + "".join(f"{b}," for b in data[i:i + 32]) for i in range(0, len(data), 32))
    return f"""// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Web interface, compressed with gzip. Generated by tools/make_web.py from web/index.html, do not edit.

#pragma once

#include <stddef.h>
#include <stdint.h>

static const char WEB_PAGE_ETAG[] = "\\"{etag}\\"";
static const size_t WEB_PAGE_SIZE = {len(data)};
static const uint8_t WEB_PAGE[] = {{
{rows}
}};
"""


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--check", action="store_true", help="don't write, fail if the header is out of date")
    args = parser.parse_args()

    data, etag, size = build()
    text = header(data, etag)
    print(f"{SOURCE.stat().st_size} bytes, smaller {size}, gzip {len(data)} ({len(data) / 1024:.1f} KB), ETag {etag}")
    if len(data) > WARN_SIZE:
        print(f"warning: larger than {WARN_SIZE // 1024} KB", file=sys.stderr)
    if args.check:
        if not TARGET.exists() or TARGET.read_text(encoding="utf-8") != text:
            sys.exit(f"{TARGET.name} is out of date, run make_web.py")
        return
    TARGET.parent.mkdir(parents=True, exist_ok=True)
    TARGET.write_text(text, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    main()
