#!/usr/bin/env python3
"""Fast incremental builds of an ESP32 Arduino sketch.

arduino-cli runs its library detection file by file, which takes minutes with LVGL. This script uses the
same compiler, flags and libraries, but only compiles what has changed, on all CPU cores. Releases are
still built with arduino-cli (see .github/workflows).

    python fastbuild.py ../GeigerOS                     build
    python fastbuild.py ../GeigerOS --flash COM13       build and install the application
    python fastbuild.py ../GeigerOS --flash COM13 --full   ... with boot loader and partition table
    python fastbuild.py ../GeigerOS -D GMZ_FACTORY_TEST=1
"""

import argparse
import concurrent.futures
import functools
import glob
import hashlib
import os
import shutil
import subprocess
import sys
import time
from pathlib import Path

LIBRARIES = ["lvgl", "NimBLE-Arduino", "ArduinoJson"]
CORE_LIBRARIES = ["SPI", "WiFi", "Network", "Wire", "SD", "FS", "Preferences", "DNSServer", "AsyncUDP", "ESPmDNS"]
# Only used by the sketch itself, so adding one here doesn't rebuild all other libraries
SKETCH_LIBRARIES = ["EEPROM"]
EXE = ".exe" if os.name == "nt" else ""


def newest(pattern):
    found = sorted(glob.glob(str(pattern)), key=os.path.getmtime)
    if not found:
        sys.exit(f"not found: {pattern}")
    return Path(found[-1])


def arduino_folder():
    if os.name == "nt":
        return Path(os.environ["LOCALAPPDATA"]) / "Arduino15"
    mac = Path.home() / "Library/Arduino15"
    return mac if mac.exists() else Path.home() / ".arduino15"


def user_libraries():
    for folder in (Path.home() / "Documents/Arduino/libraries", Path.home() / "Arduino/libraries"):
        if folder.exists():
            return folder
    sys.exit("Arduino library folder not found")


@functools.lru_cache(maxsize=None)
def changed_at(name):
    return os.path.getmtime(name)


def needs_build(obj):
    dep = obj.with_suffix(".d")
    if not obj.exists() or not dep.exists():
        return True
    built = obj.stat().st_mtime
    text = dep.read_text(errors="replace").replace("\\\n", " ").replace("\\ ", "\0")
    for name in text.split(": ", 1)[-1].split():
        try:
            if changed_at(name.replace("\0", " ")) > built:
                return True
        except OSError:
            return True
    return False


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("sketch", type=Path)
    ap.add_argument("--build", type=Path, help="build folder (default: <sketch>/build/fast)")
    ap.add_argument("--flash", metavar="PORT")
    ap.add_argument("--full", action="store_true")
    ap.add_argument("--baud", default="921600")
    ap.add_argument("-D", dest="defines", action="append", default=[])
    ap.add_argument("--libs", default=",".join(LIBRARIES))
    ap.add_argument("-j", type=int, default=max(1, (os.cpu_count() or 2) - 1))
    ap.add_argument("--check", action="store_true", help="only look for errors in the sketch, build nothing")
    a = ap.parse_args()

    start = time.time()
    sketch = a.sketch.resolve()
    name = sketch.name
    pkg = arduino_folder() / "packages/esp32"
    platform = newest(pkg / "hardware/esp32/3.*")
    sdk = pkg / "tools/esp32-libs" / platform.name
    gcc = newest(pkg / "tools/esp-x32/*") / "bin"
    build = (a.build or sketch / "build/fast").resolve()
    build.mkdir(parents=True, exist_ok=True)
    (build / "file_opts").write_text("")
    shutil.copy(sketch / "build_opt.h", build / "build_opt.h")

    core = platform / "cores/esp32"
    variant = platform / "variants/esp32"
    includes, lib_sources = [core, variant], []
    for lib in CORE_LIBRARIES:
        src = platform / "libraries" / lib / "src"
        includes.append(src)
        lib_sources += [p for p in src.rglob("*") if p.suffix in (".c", ".cpp")]
    for lib in filter(None, a.libs.split(",")):
        root = user_libraries() / lib
        src = root / "src" if (root / "src").exists() else root
        includes.append(src)
        if src == root:
            lib_sources += [p for p in root.glob("*") if p.suffix in (".c", ".cpp")]
        else:
            lib_sources += [p for p in src.rglob("*") if p.suffix in (".c", ".cpp", ".S")]
    sketch_includes = [platform / "libraries" / lib / "src" for lib in SKETCH_LIBRARIES]
    for src in sketch_includes:
        lib_sources += [p for p in src.rglob("*") if p.suffix in (".c", ".cpp")]
    core_sources = [p for p in core.rglob("*") if p.suffix in (".c", ".cpp", ".S")]
    core_sources += [p for p in variant.glob("*.c*")]
    own = [p for p in sketch.rglob("*") if p.suffix in (".c", ".cpp", ".ino") and "build" not in p.relative_to(sketch).parts]

    common = [
        "-MMD", "-c", "-Os", "-DF_CPU=240000000L", "-DARDUINO=10607", "-DARDUINO_ESP32_DEV", "-DARDUINO_ARCH_ESP32",
        '-DARDUINO_BOARD="ESP32_DEV"', '-DARDUINO_VARIANT="esp32"', '-DARDUINO_HOST_OS="fastbuild"', '-DARDUINO_FQBN="esp32"',
        "-DESP32=ESP32", "-DCORE_DEBUG_LEVEL=0", "-DARDUINO_RUNNING_CORE=1", "-DARDUINO_EVENT_RUNNING_CORE=1",
        "-DARDUINO_USB_CDC_ON_BOOT=0", f"@{sdk.as_posix()}/flags/defines", f"-I{sketch.as_posix()}",
        "-iprefix", f"{sdk.as_posix()}/include/", f"@{sdk.as_posix()}/flags/includes", f"-I{sdk.as_posix()}/qio_qspi/include",
        *[f"-I{p.as_posix()}" for p in includes], f"@{build.as_posix()}/build_opt.h",
    ]
    # Library objects depend on the options, so every set of options has its own folder
    stamp = hashlib.sha1(("\n".join(common) + (sketch / "build_opt.h").read_text()).encode()).hexdigest()[:8]
    own_stamp = hashlib.sha1(" ".join(sorted(a.defines)).encode()).hexdigest()[:4]

    jobs, objects, archive = [], [], []

    def add(source, group, base, extra):
        rel = source.relative_to(base).as_posix().replace("/", "~")
        obj = build / f"{group}" / f"{rel}.o"
        obj.parent.mkdir(parents=True, exist_ok=True)
        cpp = source.suffix in (".cpp", ".ino")
        flags = "S_flags" if source.suffix == ".S" else "cpp_flags" if cpp else "c_flags"
        cmd = [str(gcc / f"xtensa-esp32-elf-{'g++' if cpp else 'gcc'}{EXE}"), f"@{sdk.as_posix()}/flags/{flags}", *common, *extra]
        if source.suffix == ".S":
            cmd += ["-x", "assembler-with-cpp"]
        if source.suffix == ".ino":
            cmd += ["-x", "c++", "-include", "Arduino.h"]
        cmd += [source.as_posix(), "-o", obj.as_posix()]
        if needs_build(obj):
            jobs.append((source, obj, cmd))
        return obj

    for s in own:
        objects.append(add(s, f"own-{own_stamp}", sketch, ["-Wall", "-Wextra", "-Wno-missing-field-initializers", "-Wno-unused-parameter", "-Wno-deprecated-declarations", "-Wno-volatile", "-Werror=return-type", *[f"-I{p.as_posix()}" for p in sketch_includes], *[f"-D{d}" for d in a.defines]]))
    for s in lib_sources:
        base = user_libraries() if str(s).startswith(str(user_libraries())) else platform
        archive.append(add(s, f"lib-{stamp}", base, ["-w"]))
    core_objects = [add(s, f"core-{stamp}", platform, ["-w"]) for s in core_sources]

    if a.check:
        def check(s):
            cpp = s.suffix != ".c"
            extra = ["-x", "c++", "-include", "Arduino.h"] if s.suffix == ".ino" else []
            r = subprocess.run([str(gcc / f"xtensa-esp32-elf-{'g++' if cpp else 'gcc'}{EXE}"), f"@{sdk.as_posix()}/flags/{'cpp_flags' if cpp else 'c_flags'}",
                                *(o for o in common if o != "-MMD"), "-Wall", "-Wextra", "-Wno-missing-field-initializers", "-Wno-unused-parameter", "-Wno-deprecated-declarations", "-Wno-volatile",
                                *[f"-I{p.as_posix()}" for p in sketch_includes], *[f"-D{d}" for d in a.defines], "-fsyntax-only", *extra, s.as_posix()],
                               capture_output=True, text=True, errors="replace", cwd=build)
            return r.returncode, r.stderr.strip()
        with concurrent.futures.ThreadPoolExecutor(a.j) as pool:
            results = list(pool.map(check, own))
        print("\n".join(text[:4000] for _, text in results if text))
        sys.exit(any(code for code, _ in results))

    failed = 0
    if jobs:
        print(f"compiling {len(jobs)} of {len(objects) + len(archive) + len(core_objects)} files", flush=True)
        with concurrent.futures.ThreadPoolExecutor(a.j) as pool:
            def run(job):
                source, obj, cmd = job
                r = subprocess.run(cmd, capture_output=True, text=True, errors="replace")
                if r.returncode and obj.exists():
                    obj.unlink()
                return source, r
            for source, r in pool.map(run, jobs):
                if r.stderr.strip():
                    print(r.stderr.strip()[:6000])
                failed += r.returncode != 0
    if failed:
        sys.exit(f"{failed} file(s) failed")

    elf, out = build / f"{name}.elf", build / f"{name}.bin"
    libs_a = build / f"libs-{stamp}.a"
    all_lib = archive + core_objects
    if not libs_a.exists() or any(o.stat().st_mtime > libs_a.stat().st_mtime for o in all_lib):
        libs_a.unlink(missing_ok=True)
        rsp = build / "ar.rsp"
        rsp.write_text("\n".join(f'"{o.as_posix()}"' for o in all_lib))
        subprocess.run([str(gcc / f"xtensa-esp32-elf-gcc-ar{EXE}"), "cr", libs_a.as_posix(), f"@{rsp.as_posix()}"], check=True)
    if not elf.exists() or any(o.stat().st_mtime > elf.stat().st_mtime for o in objects + [libs_a]):
        S = sdk.as_posix()
        rsp = build / "link.rsp"
        rsp.write_text("\n".join(f'"{o.as_posix()}"' for o in objects))
        r = subprocess.run([
            str(gcc / f"xtensa-esp32-elf-g++{EXE}"), f"-Wl,--Map={build.as_posix()}/{name}.map", f"-L{S}/lib", f"-L{S}/ld", f"-L{S}/qio_qspi",
            "-Wl,--wrap=esp_panic_handler", "-Wl,--wrap=esp_bt_mem_release", "-Wl,--wrap=esp_bt_controller_mem_release",
            f"@{S}/flags/ld_flags", f"@{S}/flags/ld_scripts", "-Wl,--start-group", f"@{rsp.as_posix()}", libs_a.as_posix(),
            f"@{S}/flags/ld_libs", "-Wl,--end-group", "-Wl,-EL", "-o", elf.as_posix()], capture_output=True, text=True, errors="replace")
        if r.returncode:
            elf.unlink(missing_ok=True)
            sys.exit(r.stderr[-6000:])

    esptool = newest(pkg / f"tools/esptool_py/*/esptool{EXE}")
    mode = ["--flash-mode", "dio", "--flash-freq", "80m", "--flash-size", "16MB"]
    def tool(*args):
        r = subprocess.run([str(esptool), "--chip", "esp32", *map(str, args)], capture_output=True, text=True, errors="replace")
        if r.returncode:
            sys.exit((r.stdout + r.stderr)[-2000:])
        return r.stdout
    tool("elf2image", *mode, "--elf-sha256-offset", "0xb0", "-o", out, elf)
    boot, parts = build / "bootloader.bin", build / "partitions.bin"
    tool("elf2image", *mode, "-o", boot, sdk / "bin/bootloader_qio_80m.elf")
    gen = platform / "tools" / f"gen_esp32part{'.exe' if os.name == 'nt' else '.py'}"
    subprocess.run(([] if os.name == "nt" else [sys.executable]) + [str(gen), "-q", str(sketch / "partitions.csv"), str(parts)], check=True)

    sizes = subprocess.run([str(gcc / f"xtensa-esp32-elf-size{EXE}"), "-A", str(elf)], capture_output=True, text=True).stdout
    sect = {l.split()[0]: int(l.split()[1]) for l in sizes.splitlines() if len(l.split()) == 3 and l.split()[1].isdigit()}
    print(f"{out.name}: {out.stat().st_size:,} bytes, static RAM {sect.get('.dram0.data', 0) + sect.get('.dram0.bss', 0):,} bytes, {time.time() - start:.0f} s")

    if a.flash:
        images = ["0x10000", out]
        if a.full:
            images = ["0x1000", boot, "0x8000", parts, "0xe000", platform / "tools/partitions/boot_app0.bin"] + images
        text = tool("--port", a.flash, "--baud", a.baud, "write-flash", *images)
        print(f"flashed to {a.flash}, {text.count('Hash of data verified')} image(s) verified")


if __name__ == "__main__":
    main()
