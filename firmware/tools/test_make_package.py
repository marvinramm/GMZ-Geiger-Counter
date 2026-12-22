#!/usr/bin/env python3
# SPDX-License-Identifier: CC-BY-NC-SA-4.0
# Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
"""Tests of make_package.py and make_full_image.py.

    python -m unittest discover -s firmware/tools
"""

import contextlib
import hashlib
import io
import json
import struct
import tempfile
import unittest
from pathlib import Path

import make_full_image as full
import make_package as mp
from make_package import PackageError

VERSION_H = Path(__file__).resolve().parent.parent / "GeigerOS/src/core/Version.h"


def esp_image(size=100_000, chip=0, application=True, flash=4, with_hash=True):
    """A valid ESP32 image with two segments. flash: 4 = 16 MB."""
    first = bytearray(256)
    if application:
        struct.pack_into("<I", first, 0, mp.APP_DESCRIPTOR)
    segments = [bytes(first), bytes((i * 7) & 0xFF for i in range(size))]
    data = bytearray(struct.pack("<BBBBI", 0xE9, len(segments), 2, flash << 4 | 0xF, 0x40080000))
    data += struct.pack("<B3sHB8sB", 0xEE, b"\0" * 3, chip, 0, b"\0" * 8, with_hash)
    checksum = 0xEF
    for s in segments:
        data += struct.pack("<II", 0x3F400020, len(s)) + s
        for b in s:
            checksum ^= b
    data += bytes(15 - len(data) % 16) + bytes([checksum])
    return bytes(data + hashlib.sha256(data).digest()) if with_hash else bytes(data)


def partition_table(app_size=0x500000, end=0x1000000):
    entries = [(1, 2, 0x9000, 0x5000, b"nvs"), (1, 0, 0xE000, 0x2000, b"otadata"), (0, 0x10, 0x10000, app_size, b"app0"),
               (1, 0x82, end - 0x10000, 0x10000, b"storage")]
    data = b"".join(b"\xaa\x50" + struct.pack("<BBII16sI", *e, 0) for e in entries)
    data += b"\xeb\xeb" + b"\xff" * 14 + hashlib.md5(data).digest()
    return data.ljust(0xC00, b"\xff")


IMAGE = esp_image()
PACKAGE = mp.make_package(IMAGE, "GMZ-06", "2.0.0", 1, 9, 0, 3)


class Case(unittest.TestCase):
    def fails(self, text, function, *args, **kwargs):
        with self.assertRaises(PackageError) as e:
            function(*args, **kwargs)
        self.assertIn(text, str(e.exception))


class Header(Case):
    def test_layout(self):
        """Every field at the offset given in docs/PROTOCOL.md."""
        self.assertEqual(mp.HEADER.size, 128)
        self.assertEqual(PACKAGE[0:4], b"GMZF")
        self.assertEqual(PACKAGE[4:6], b"\x01\x00")
        self.assertEqual(PACKAGE[6:8], b"\x03\x00")
        self.assertEqual(PACKAGE[8:24], b"GMZ-06".ljust(16, b"\0"))
        self.assertEqual((PACKAGE[24], PACKAGE[25]), (1, 9))
        self.assertEqual(PACKAGE[26:28], b"\x00\x00")
        self.assertEqual(PACKAGE[28:44], b"2.0.0".ljust(16, b"\0"))
        self.assertEqual(int.from_bytes(PACKAGE[44:48], "little"), len(IMAGE))
        self.assertEqual(PACKAGE[48:80], hashlib.sha256(IMAGE).digest())
        self.assertEqual(PACKAGE[80:128], bytes(48))
        self.assertEqual(PACKAGE[128:], IMAGE)

    def test_read(self):
        h = mp.read_package(PACKAGE)
        self.assertEqual((h.min_protocol, h.model, h.rev_min, h.rev_max, h.kind, h.version, h.size), (3, "GMZ-06", 1, 9, 0, "2.0.0", len(IMAGE)))

    def test_values(self):
        make = lambda **k: mp.make_package(IMAGE, **{"model": "GMZ-06", "version": "2.0.0", **k})
        self.assertEqual(mp.read_package(make(kind=1, version="123456789012345")).version, "123456789012345")
        self.fails("model", make, model="")
        self.fails("model", make, model="A" * 16)
        self.fails("version", make, version="2.0.0 b")
        self.fails("range", make, rev_min=5, rev_max=4)
        self.fails("range", make, rev_max=256)
        self.fails("kind", make, kind=2)
        self.fails("protocol", make, min_protocol=0)

    def test_damaged(self):
        def changed(position, value):
            return PACKAGE[:position] + bytes([value]) + PACKAGE[position + 1:]
        self.fails("not a firmware package", mp.read_package, IMAGE)
        self.fails("not a firmware package", mp.read_package, PACKAGE[:100])
        self.fails("header version", mp.read_package, changed(4, 2))
        self.fails("SHA-256", mp.read_package, changed(5000, PACKAGE[5000] ^ 1))
        self.fails("the header says", mp.read_package, PACKAGE[:-1])
        self.fails("the header says", mp.read_package, PACKAGE + b"\0")
        self.fails("reserved", mp.read_package, changed(100, 1))
        self.fails("model", mp.read_package, changed(8, 0))
        self.fails("model", mp.read_package, PACKAGE[:8] + b"A" * 16 + PACKAGE[24:])


class Image(Case):
    def test_valid(self):
        self.assertEqual(mp.check_image(IMAGE), 16 << 20)
        self.assertEqual(mp.check_image(esp_image(flash=2, with_hash=False)), 4 << 20)

    def test_wrong(self):
        self.fails("not an ESP32 image", mp.check_image, b"MZ" + bytes(100))
        self.fails("not an ESP32 image", mp.check_image, b"")
        self.fails("full or merged", mp.check_image, b"\xff" * 0x1000 + IMAGE)
        self.fails("ESP32-S3", mp.check_image, esp_image(chip=9))
        self.fails("chip id 0x0077", mp.check_image, esp_image(chip=0x77))
        self.fails("boot loader", mp.check_image, esp_image(application=False))
        self.fails("incomplete", mp.check_image, IMAGE[:5000])
        self.fails("incomplete", mp.check_image, IMAGE[:-32])
        self.fails("unknown data", mp.check_image, IMAGE + b"\0")
        self.fails("checksum", mp.check_image, IMAGE[:5000] + bytes([IMAGE[5000] ^ 1]) + IMAGE[5001:])
        self.fails("SHA-256", mp.check_image, IMAGE[:-1] + bytes([IMAGE[-1] ^ 1]))

    def test_size(self):
        self.fails("allowed", mp.make_package, esp_image(1000), "GMZ-06", "2.0.0")
        self.fails("allowed", mp.make_package, esp_image(mp.MAX_IMAGE), "GMZ-06", "2.0.0")


class Files(Case):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.dir = Path(folder.name)

    def file(self, name, data):
        (self.dir / name).write_bytes(data)
        return self.dir / name

    def run_tool(self, main, *args):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            main([str(a) for a in args])
        return out.getvalue()

    def test_manifest(self):
        manifest = self.dir / "firmware.json"
        first = self.file("a.gmz", PACKAGE)
        mp.update_manifest(manifest, first)
        self.assertEqual(json.loads(manifest.read_text()), {"schema": 1, "version": "2.0.0", "builds": [
            {"hw": "GMZ-06", "revMin": 1, "revMax": 9, "file": "a.gmz", "size": len(PACKAGE), "sha256": hashlib.sha256(PACKAGE).hexdigest()}]})
        # Another model is added, the same one replaced
        mp.update_manifest(manifest, self.file("b.gmz", mp.make_package(IMAGE, "GMZ-07", "2.0.0")))
        mp.update_manifest(manifest, self.file("c.gmz", PACKAGE))
        self.assertEqual([b["file"] for b in json.loads(manifest.read_text())["builds"]], ["c.gmz", "b.gmz"])
        self.assertEqual(mp.verify_manifest(manifest), 2)

        self.fails("overlapping", mp.update_manifest, manifest, self.file("d.gmz", mp.make_package(IMAGE, "GMZ-06", "2.0.0", 9, 20)))
        self.fails("is for version", mp.update_manifest, manifest, self.file("e.gmz", mp.make_package(IMAGE, "GMZ-06", "2.0.1", 1, 9)))
        self.fails("factory test", mp.update_manifest, manifest, self.file("f.gmz", mp.make_package(IMAGE, "GMZ-06", "2.0.0", kind=1)))
        self.assertEqual(mp.verify_manifest(manifest), 2)

    def test_manifest_damaged(self):
        manifest = self.dir / "firmware.json"
        self.fails("doesn't exist", mp.verify_manifest, manifest)
        package = self.file("a.gmz", PACKAGE)
        mp.update_manifest(manifest, package)
        package.write_bytes(mp.make_package(IMAGE, "GMZ-06", "2.0.0", 1, 9, 0, 4))
        self.fails("doesn't match", mp.verify_manifest, manifest)
        package.unlink()
        self.fails("doesn't exist", mp.verify_manifest, manifest)
        for text in ("", "[]", "{}", '{"schema":1,"version":"2.0.0"}'):
            manifest.write_text(text)
            self.fails("not a valid", mp.verify_manifest, manifest)
        manifest.write_text('{"schema":2,"version":"2.0.0","builds":[]}')
        self.fails("unknown schema", mp.verify_manifest, manifest)

    def test_command_line(self):
        app, out, manifest = self.file("app.bin", IMAGE), self.dir / "x.gmz", self.dir / "firmware.json"
        header = self.file("Version.h", b'#pragma once\n#define GEIGEROS_VERSION "2.1.0"\n#define GMZ_HW_MODEL     "GMZ-06"\n'
                                        b"#define GMZ_PROTOCOL     2\n#define GMZ_REV_MIN      0  // unknown\n#define GMZ_REV_MAX      255\n")
        self.run_tool(mp.main, app, "-o", out, "--header", header, "--rev-min", 2, "--manifest", manifest)
        h = mp.read_package(out.read_bytes())
        self.assertEqual((h.model, h.version, h.rev_min, h.rev_max, h.min_protocol, h.kind), ("GMZ-06", "2.1.0", 2, 255, 2, 0))
        self.assertIn("all match", self.run_tool(mp.main, "--verify", out, "--manifest", manifest))
        self.run_tool(mp.main, app, "-o", out, "--model", "GMZ-07", "--version", "3.0.0", "--kind", "factory")
        self.assertEqual(mp.read_package(out.read_bytes()).kind, 1)
        with self.assertRaises(SystemExit) as e:
            self.run_tool(mp.main, "--verify", app)
        self.assertIn("not a firmware package", str(e.exception))

    def test_full_command_line(self):
        self.file("X.ino.bootloader.bin", esp_image(1000, application=False))
        self.file("X.ino.partitions.bin", partition_table())
        self.file("boot_app0.bin", bytes(0x2000))
        self.file("X.ino.bin", IMAGE)
        self.file("X.ino.merged.bin", b"\xff")
        self.run_tool(full.main, "--build", self.dir, "-o", self.dir / "full.bin")
        self.assertEqual((self.dir / "full.bin").read_bytes()[0x10000:], IMAGE)

    @unittest.skipUnless(VERSION_H.exists(), "firmware/GeigerOS/src/core/Version.h doesn't exist")
    def test_version_h_of_the_repository(self):
        values = mp.read_version_h(VERSION_H)
        self.assertRegex(values["version"], r"^\d+\.\d+\.\d+$")
        mp.make_package(IMAGE, **values)


class FullImage(Case):
    BOOT = esp_image(1000, application=False)
    OTA = bytes(range(256)) * 32

    def make(self, **change):
        parts = {"bootloader": self.BOOT, "partitions": partition_table(), "boot_app0": self.OTA, "app": IMAGE, **change}
        return full.make_full_image(**parts)

    def test_layout(self):
        image = self.make()
        self.assertEqual(len(image), 0x10000 + len(IMAGE))
        self.assertEqual(image[:0x1000], b"\xff" * 0x1000)
        self.assertEqual(image[0x1000:0x1000 + len(self.BOOT)], self.BOOT)
        self.assertEqual(image[0x8000:0x8C00], partition_table())
        self.assertEqual(image[0x9000:0xE000], b"\xff" * 0x5000)
        self.assertEqual(image[0xE000:0x10000], self.OTA)
        self.assertEqual(image[0x10000:], IMAGE)

    def test_wrong(self):
        self.fails("boot loader: not an ESP32", self.make, bootloader=b"\0" * 100)
        self.fails("overlaps", self.make, bootloader=esp_image(0x7000, application=False))
        self.fails("application: image is not", self.make, app=self.BOOT)
        self.fails("only", self.make, partitions=partition_table(app_size=0x10000))
        self.fails("built for 4 MB", self.make, bootloader=esp_image(1000, application=False, flash=2))
        self.fails("otadata", self.make, boot_app0=b"\0" * 100)
        self.fails("not a partition table", self.make, partitions=bytes(0xC00))
        table = bytearray(partition_table())
        table[8] ^= 1
        self.fails("MD5", self.make, partitions=bytes(table))


if __name__ == "__main__":
    unittest.main()
