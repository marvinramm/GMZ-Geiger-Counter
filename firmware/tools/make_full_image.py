#!/usr/bin/env python3
# SPDX-License-Identifier: CC-BY-NC-SA-4.0
# Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
"""Merges boot loader, partition table, boot_app0 and application into one image for address 0x0.

    python make_full_image.py --build <build folder of arduino-cli> -o GeigerOS-2.0.0-GMZ-06_full.bin
    python make_full_image.py --bootloader b.bin --partitions p.bin --boot-app0 boot_app0.bin --app app.bin -o full.bin

The image ends with the application, it isn't filled up to 16 MB. The gap between partition table and boot_app0
contains the settings (nvs), so an installation at 0x0 erases them. Flash the four parts to their own addresses to keep them.
"""

import argparse
import hashlib
import struct
import sys
from pathlib import Path

from make_package import PackageError, check_image

BOOTLOADER, PARTITIONS, OTADATA, APP = 0x1000, 0x8000, 0xE000, 0x10000


def read_partitions(table):
    """List of (type, subtype, offset, size, name). Checks the MD5 of the table."""
    found = []
    for position in range(0, len(table) - 31, 32):
        entry = table[position:position + 32]
        if entry[:2] == b"\xaa\x50":
            kind, subtype, offset, size, name = struct.unpack_from("<BBII16s", entry, 2)
            found.append((kind, subtype, offset, size, name.split(b"\0")[0].decode("ascii", "replace")))
        elif entry[:2] == b"\xeb\xeb":
            if entry[16:] != hashlib.md5(table[:position]).digest():
                raise PackageError("partition table is damaged: wrong MD5")
            break
        else:
            break
    if not found:
        raise PackageError("not a partition table")
    return found


def make_full_image(bootloader, partitions, boot_app0, app):
    try:
        flash = check_image(bootloader, application=False)
    except PackageError as e:
        raise PackageError(f"boot loader: {e}") from None
    try:
        check_image(app)
    except PackageError as e:
        raise PackageError(f"application: {e}") from None
    table = read_partitions(partitions)

    if BOOTLOADER + len(bootloader) > PARTITIONS:
        raise PackageError(f"boot loader has {len(bootloader)} bytes, it overlaps the partition table")
    if PARTITIONS + len(partitions) > 0x9000:
        raise PackageError(f"partition table has {len(partitions)} bytes, that is too much")
    if len(boot_app0) != 0x2000 or not any(p[:4] == (1, 0, OTADATA, 0x2000) for p in table):
        raise PackageError(f"boot_app0 doesn't match an otadata partition at 0x{OTADATA:X}")
    first = next((p for p in table if p[0] == 0 and p[2] == APP), None)
    if not first:
        raise PackageError(f"no application partition at 0x{APP:X}")
    if len(app) > first[3]:
        raise PackageError(f"application has {len(app)} bytes, the partition {first[4]} only {first[3]}")
    end = max(p[2] + p[3] for p in table)
    if end > flash:
        raise PackageError(f"partitions need {end >> 20} MB, but the boot loader is built for {flash >> 20} MB flash (FlashSize)")

    image = bytearray(b"\xff" * APP)
    for offset, part in ((BOOTLOADER, bootloader), (PARTITIONS, partitions), (OTADATA, boot_app0)):
        image[offset:offset + len(part)] = part
    return bytes(image) + app


def one(folder, pattern):
    found = [p for p in sorted(folder.glob(pattern))]
    if len(found) != 1:
        raise PackageError(f"{len(found)} files {pattern} in {folder}")
    return found[0]


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--build", type=Path, help="build folder of arduino-cli, instead of the four files")
    ap.add_argument("--bootloader", type=Path)
    ap.add_argument("--partitions", type=Path)
    ap.add_argument("--boot-app0", type=Path)
    ap.add_argument("--app", type=Path)
    ap.add_argument("-o", "--output", type=Path, required=True)
    a = ap.parse_args(argv)
    try:
        if a.build:
            a.bootloader = a.bootloader or one(a.build, "*.ino.bootloader.bin")
            a.partitions = a.partitions or one(a.build, "*.ino.partitions.bin")
            a.boot_app0 = a.boot_app0 or one(a.build, "boot_app0.bin")
            a.app = a.app or one(a.build, "*.ino.bin")
        parts = (a.bootloader, a.partitions, a.boot_app0, a.app)
        if None in parts:
            ap.error("--build or all four files are needed")
        image = make_full_image(*(p.read_bytes() for p in parts))
        a.output.write_bytes(image)
        print(f"{a.output.name}: {len(image):,} bytes for address 0x0")
    except (PackageError, OSError) as e:
        sys.exit(f"error: {e}")


if __name__ == "__main__":
    main()
