#!/usr/bin/env python3
"""Pictures and remote control of the display over USB (see src/ui/Remote.h).

    python screenshot.py COM13 measure.png                       one picture
    python screenshot.py COM13 "tap 96 450" history.png stat     commands and pictures in this order

Every argument that ends with .png takes a picture, a number waits this many seconds, everything else
is sent to the device. Needs pyserial and Pillow.
"""

import struct
import sys
import time

import serial
from PIL import Image

WIDTH, HEIGHT = 320, 480


def picture(port, name):
    port.reset_input_buffer()
    port.write(b"shot\n")
    image = Image.new("RGB", (WIDTH, HEIGHT))
    pixels = image.load()
    data = b""
    deadline = time.time() + 40
    while b"SHOT END" not in data[-40:]:
        chunk = port.read(4096)
        data += chunk
        if time.time() > deadline:
            sys.exit(f"no picture, {len(data)} bytes received")
    pos = data.index(b"AREA")
    while data[pos:pos + 4] == b"AREA":
        x, y, w, h = struct.unpack_from("<4h", data, pos + 4)
        pos += 12
        done = 0
        while done < w * h:
            run, color = data[pos], data[pos + 1] | data[pos + 2] << 8
            pos += 3
            rgb = ((color >> 11) * 255 // 31, (color >> 5 & 63) * 255 // 63, (color & 31) * 255 // 31)
            for i in range(done, done + run):
                pixels[x + i % w, y + i // w] = rgb
            done += run
    image.save(name)
    print(name)


def main():
    if len(sys.argv) < 3:
        sys.exit(__doc__)
    port = serial.Serial()
    port.port, port.baudrate, port.timeout = sys.argv[1], 115200, 0.3
    port.dtr = port.rts = False  # don't reset the device
    port.open()
    time.sleep(0.2)
    for arg in sys.argv[2:]:
        if arg.endswith(".png"):
            picture(port, arg)
        elif arg.replace(".", "", 1).isdigit():
            end = time.time() + float(arg)
            while time.time() < end:
                text = port.read(4096).decode("utf-8", "replace")
                if text.strip():
                    print(text.strip())
        else:
            port.reset_input_buffer()
            port.write(arg.encode() + b"\n")
            time.sleep(0.6)
            print(arg, "->", port.read(8192).decode("utf-8", "replace").strip())


if __name__ == "__main__":
    main()
