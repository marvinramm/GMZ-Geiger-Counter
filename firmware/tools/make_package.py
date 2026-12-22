#!/usr/bin/env python3
# SPDX-License-Identifier: CC-BY-NC-SA-4.0
# Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
"""Makes a firmware package (.gmz) for updates over Bluetooth, Wi-Fi and SD card.

The format is described in docs/PROTOCOL.md: a header of 128 bytes, followed by the ESP32 application image.

    python make_package.py GeigerOS.ino.bin -o GeigerOS-2.0.0-GMZ-06.gmz --header ../GeigerOS/src/core/Version.h
    python make_package.py app.bin -o app.gmz --model GMZ-06 --version 2.0.0 --rev-min 0 --rev-max 255
    python make_package.py ... --manifest firmware.json      also creates or extends firmware.json
    python make_package.py --verify GeigerOS-2.0.0-GMZ-06.gmz [--manifest firmware.json]

Model, version, revisions and protocol come from Version.h (--header), options on the command line come first.
"""

import argparse
import hashlib
import json
import re
import struct
import sys
from pathlib import Path
from typing import NamedTuple

MAGIC = b"GMZF"
HEADER_VERSION = 1
#                       magic, header version, min protocol, model, rev min, rev max, kind, version, size, SHA-256, reserved
HEADER = struct.Struct("<4s    H               H             16s    B        B        H     16s      I     32s      48s")
KINDS = {"geigeros": 0, "factory": 1}
MIN_IMAGE = 64 * 1024    # the device refuses anything smaller
MAX_IMAGE = 0x500000     # app0 and app1 in partitions.csv
MANIFEST_SCHEMA = 1

IMAGE_MAGIC = 0xE9
CHIP_ESP32 = 0x0000
CHIPS = {0x0000: "ESP32", 0x0002: "ESP32-S2", 0x0005: "ESP32-C3", 0x0009: "ESP32-S3", 0x000C: "ESP32-C2", 0x000D: "ESP32-C6",
         0x0010: "ESP32-H2", 0x0012: "ESP32-P4", 0x0017: "ESP32-C5"}
APP_DESCRIPTOR = 0xABCD5432  # only applications have it, boot loaders don't


class PackageError(Exception):
    """The input can't be used. The text is meant for the user."""


class Header(NamedTuple):
    min_protocol: int
    model: str
    rev_min: int
    rev_max: int
    kind: int
    version: str
    size: int
    sha256: bytes


def check_image(data, application=True):
    """Checks an ESP32 image completely: chip, segments, checksum and SHA-256. Returns the flash size in bytes."""
    if len(data) < 24 or data[0] != IMAGE_MAGIC:
        hint = ". It starts with empty flash, is it a full or merged image?" if data[:16] == b"\xff" * 16 else ""
        raise PackageError(f"not an ESP32 image (first byte is not 0xE9){hint}")
    segments, chip = data[1], struct.unpack_from("<H", data, 12)[0]
    if chip != CHIP_ESP32:
        raise PackageError(f"image is for {CHIPS.get(chip, f'chip id 0x{chip:04X}')}, not for ESP32")
    if not 1 <= segments <= 16:
        raise PackageError(f"image is damaged: {segments} segments")

    position, checksum = 24, 0xEF
    for i in range(segments):
        if position + 8 > len(data):
            raise PackageError("image is incomplete")
        length = struct.unpack_from("<I", data, position + 4)[0]
        position += 8
        if position + length > len(data):
            raise PackageError("image is incomplete")
        for byte in data[position:position + length]:
            checksum ^= byte
        position += length
    end = (position // 16 + 1) * 16  # the checksum is the last byte of a block of 16
    has_hash = data[23] == 1
    if len(data) != end + (32 if has_hash else 0):
        raise PackageError("image is incomplete" if len(data) < end + (32 if has_hash else 0) else "there is unknown data after the image")
    if data[end - 1] != checksum:
        raise PackageError("image is damaged: wrong checksum")
    if has_hash and hashlib.sha256(data[:end]).digest() != data[end:]:
        raise PackageError("image is damaged: wrong SHA-256")
    if application and struct.unpack_from("<I", data, 32)[0] != APP_DESCRIPTOR:
        raise PackageError("image is not an application (a boot loader?)")
    return 1 << (20 + (data[3] >> 4))


def _text(name, value):
    raw = value.encode("ascii", "replace")
    if not re.fullmatch(r"[A-Za-z0-9._+-]{1,15}", value):
        raise PackageError(f"{name} '{value}' needs 1 to 15 characters: letters, digits and . _ + -")
    return raw


def make_package(image, model, version, rev_min=0, rev_max=255, kind=0, min_protocol=1):
    check_image(image)
    if not MIN_IMAGE <= len(image) <= MAX_IMAGE:
        raise PackageError(f"image has {len(image)} bytes, allowed are {MIN_IMAGE} to {MAX_IMAGE}")
    if not 0 <= rev_min <= rev_max <= 255:
        raise PackageError(f"revisions {rev_min} to {rev_max} are not a range within 0 to 255")
    if kind not in KINDS.values():
        raise PackageError(f"unknown kind {kind}")
    if not 1 <= min_protocol <= 0xFFFF:
        raise PackageError(f"protocol version {min_protocol} is not allowed")
    return HEADER.pack(MAGIC, HEADER_VERSION, min_protocol, _text("model", model), rev_min, rev_max, kind, _text("version", version),
                       len(image), hashlib.sha256(image).digest(), bytes(48)) + image


def _field(name, raw):
    text, end, rest = raw.partition(b"\0")
    if not text or not end or rest.strip(b"\0"):
        raise PackageError(f"header is damaged: {name}")
    return text.decode("ascii", "replace")


def read_package(data):
    """Checks a package like the device does, and the image in it. Returns the header."""
    if len(data) < HEADER.size or data[:4] != MAGIC:
        raise PackageError("not a firmware package")
    _, header_version, min_protocol, model, rev_min, rev_max, kind, version, size, digest, reserved = HEADER.unpack_from(data)
    if header_version != HEADER_VERSION:
        raise PackageError(f"unknown header version {header_version}")
    if any(reserved):
        raise PackageError("reserved bytes of the header are not zero")
    if rev_min > rev_max:
        raise PackageError(f"header is damaged: revisions {rev_min} to {rev_max}")
    if kind not in KINDS.values():
        raise PackageError(f"unknown kind {kind}")
    header = Header(min_protocol, _field("model", model), rev_min, rev_max, kind, _field("version", version), size, digest)
    image = data[HEADER.size:]
    if len(image) != size:
        raise PackageError(f"image has {len(image)} bytes, the header says {size}")
    if not MIN_IMAGE <= size <= MAX_IMAGE:
        raise PackageError(f"image has {size} bytes, allowed are {MIN_IMAGE} to {MAX_IMAGE}")
    if hashlib.sha256(image).digest() != digest:
        raise PackageError("wrong SHA-256, the file is damaged")
    check_image(image)
    return header


def read_version_h(path):
    """Values from src/core/Version.h."""
    text = Path(path).read_text(encoding="utf-8")
    def define(name, pattern):
        found = re.search(rf"^\s*#define\s+{name}\s+{pattern}", text, re.MULTILINE)
        if not found:
            raise PackageError(f"{name} not found in {path}")
        return found.group(1)
    return {
        "version": define("GEIGEROS_VERSION", r'"([^"]*)"'),
        "model": define("GMZ_HW_MODEL", r'"([^"]*)"'),
        "rev_min": int(define("GMZ_REV_MIN", r"(\d+)")),
        "rev_max": int(define("GMZ_REV_MAX", r"(\d+)")),
        "min_protocol": int(define("GMZ_PROTOCOL", r"(\d+)")),
    }


def _load_manifest(path):
    try:
        manifest = json.loads(path.read_text(encoding="utf-8"))
        if manifest["schema"] != MANIFEST_SCHEMA:
            raise PackageError(f"{path.name}: unknown schema {manifest['schema']}")
        if not isinstance(manifest["version"], str) or not isinstance(manifest["builds"], list):
            raise KeyError
        return manifest
    except (ValueError, KeyError, TypeError):
        raise PackageError(f"{path.name} is not a valid firmware.json") from None


def _entry(name, data, header):
    return {"hw": header.model, "revMin": header.rev_min, "revMax": header.rev_max, "file": name,
            "size": len(data), "sha256": hashlib.sha256(data).hexdigest()}


def update_manifest(path, package):
    """Adds a package to firmware.json, or replaces the build for the same hardware. size and sha256 are those of the whole file."""
    path, package = Path(path), Path(package)
    data = package.read_bytes()
    header = read_package(data)
    if header.kind != KINDS["geigeros"]:
        raise PackageError("firmware.json lists only GeigerOS, not the factory test")
    manifest = _load_manifest(path) if path.exists() else {"schema": MANIFEST_SCHEMA, "version": header.version, "builds": []}
    if manifest["version"] != header.version:
        raise PackageError(f"{path.name} is for version {manifest['version']}, the package for {header.version}")
    entry = _entry(package.name, data, header)
    builds = [b for b in manifest["builds"] if (b["hw"], b["revMin"], b["revMax"]) != (entry["hw"], entry["revMin"], entry["revMax"])]
    for b in builds:
        if b["hw"] == entry["hw"] and b["revMin"] <= entry["revMax"] and entry["revMin"] <= b["revMax"]:
            raise PackageError(f"{path.name} already has {b['file']} for an overlapping revision range of {b['hw']}")
    manifest["builds"] = sorted(builds + [entry], key=lambda b: (b["hw"], b["revMin"]))
    lines = ",\n".join("  " + json.dumps(b, separators=(",", ":")) for b in manifest["builds"])
    path.write_text(f'{{"schema":{MANIFEST_SCHEMA},"version":{json.dumps(manifest["version"])},"builds":[\n{lines}\n]}}\n',
                    encoding="utf-8", newline="\n")


def verify_manifest(path):
    """Checks firmware.json against the packages next to it. Returns the number of builds."""
    path = Path(path)
    if not path.exists():
        raise PackageError(f"{path.name} doesn't exist")
    manifest = _load_manifest(path)
    if not manifest["builds"]:
        raise PackageError(f"{path.name} has no builds")
    for b in manifest["builds"]:
        file = path.parent / b["file"]
        if not file.exists():
            raise PackageError(f"{path.name}: {b['file']} doesn't exist")
        data = file.read_bytes()
        header = read_package(data)
        if b != _entry(file.name, data, header) or header.version != manifest["version"]:
            raise PackageError(f"{path.name}: the entry for {b['file']} doesn't match the file")
    return len(manifest["builds"])


def describe(name, header):
    kind = "GeigerOS" if header.kind == 0 else "factory test"
    return (f"{name}: {kind} {header.version} for {header.model} rev. {header.rev_min}-{header.rev_max}, "
            f"protocol {header.min_protocol} or newer, {header.size:,} bytes, SHA-256 {header.sha256.hex()}")


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("input", type=Path, nargs="+", help="application image, or with --verify packages")
    ap.add_argument("-o", "--output", type=Path, help="package to write")
    ap.add_argument("--verify", action="store_true", help="only check existing packages")
    ap.add_argument("--header", type=Path, metavar="VERSION_H", help="read the values from src/core/Version.h")
    ap.add_argument("--model", help="hardware model, e.g. GMZ-06")
    ap.add_argument("--version", help="version, e.g. 2.0.0")
    ap.add_argument("--rev-min", type=int, help="lowest compatible board revision (default 0)")
    ap.add_argument("--rev-max", type=int, help="highest compatible board revision (default 255)")
    ap.add_argument("--kind", choices=KINDS, default="geigeros")
    ap.add_argument("--min-protocol", type=int, help="lowest protocol version of the app (default 1)")
    ap.add_argument("--manifest", type=Path, help="firmware.json to create or extend, with --verify to check")
    a = ap.parse_args(argv)

    try:
        if a.verify:
            for file in a.input:
                print(describe(file.name, read_package(file.read_bytes())))
            if a.manifest:
                print(f"{a.manifest.name}: {verify_manifest(a.manifest)} build(s), all match")
            return
        if len(a.input) != 1 or not a.output:
            ap.error("one image and --output are needed")
        values = {"rev_min": 0, "rev_max": 255, "min_protocol": 1}
        if a.header:
            values.update(read_version_h(a.header))
        for key in ("model", "version", "rev_min", "rev_max", "min_protocol"):
            if getattr(a, key) is not None:
                values[key] = getattr(a, key)
        if "model" not in values or "version" not in values:
            ap.error("--model and --version, or --header, are needed")
        a.output.write_bytes(make_package(a.input[0].read_bytes(), kind=KINDS[a.kind], **values))
        print(describe(a.output.name, read_package(a.output.read_bytes())))
        if a.manifest:
            update_manifest(a.manifest, a.output)
            print(f"{a.manifest.name}: {len(_load_manifest(a.manifest)['builds'])} build(s)")
    except (PackageError, OSError) as e:
        sys.exit(f"error: {e}")


if __name__ == "__main__":
    main()
