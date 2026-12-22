# GeigerOS firmware

GeigerOS 2 runs on the **GMZ-06** (ESP32-D0WDQ6, 16 MB flash). It is an Arduino sketch for the ESP32 core 3.x with an LVGL interface.
Ready-made files and step-by-step instructions are in the [main README](../README.md#install-the-firmware).

| Folder | Content |
|---|---|
| `GeigerOS/` | The sketch: GeigerOS and the factory test |
| `web/` | Source of the web interface. `tools/make_web.py` packs it into the firmware |
| `tools/` | [Tools](#tools) for building |

## Source code

`GeigerOS.ino` only starts the parts. The code is in `GeigerOS/src/`:

| Folder | Content |
|---|---|
| `core/` | Pure logic without hardware access, so it can be tested on a computer: count rate and dead time (`RateMeter`), tube calibration (`Calibration`), tube data (`Tubes`), package header (`Package`). Also `Version.h` and the pin map `Pins.h` |
| `hal/` | Hardware: power, LED, buzzer and high voltage (`Board`), display and touch (`Panel`), pulse interrupts (`Pulses`), real-time clock (`Clock`), SD card (`Storage`) |
| `app/` | Measurement, alarms, timed count and calibration (`Device`), settings (`Settings`), commands (`Api`), jobs for the SD card (`Io`), updates (`Updater`), distribution on the two cores (`Tasks.h`) |
| `net/` | Bluetooth LE (`Ble`) and Wi-Fi with the web server (`Web`) |
| `ui/` | LVGL pages, theme, fonts and texts in six languages |
| `factory/` | [Factory test](#factory-test) |

In the sketch folder:

| File | Content |
|---|---|
| `partitions.csv` | Division of the 16 MB flash: two areas of 5 MB for the firmware, so an update never overwrites the running version |
| `lv_conf.h` | Configuration of LVGL |
| `build_opt.h` | Compiler options, also for the libraries |

### Two cores

| Core | Work |
|---|---|
| 1 | Display and touch (Arduino loop), clicks and alarm (short, high priority), pulse interrupts |
| 0 | Measurement once per second, SD card, commands and settings, Bluetooth, Wi-Fi, web server |

The display, the app and the web interface change the settings through the same table of keys and use the same commands. So every function
and every limit exists only once.

## Build

Arduino IDE 2 or arduino-cli with:

| | |
|---|---|
| ESP32 core | 3.3.10 |
| Libraries | lvgl 9.6.1, NimBLE-Arduino 2.3.6, ArduinoJson 7.4.2 |
| Board | *ESP32 Dev Module*, CPU 240 MHz, flash 16 MB, QIO, 80 MHz |
| Partition scheme | *Custom*. The core then uses `partitions.csv` from the sketch folder |

```bash
arduino-cli compile --fqbn esp32:esp32:esp32:PartitionScheme=custom,FlashSize=16M,FlashMode=qio,FlashFreq=80,CPUFreq=240 firmware/GeigerOS
# Factory test:
arduino-cli compile --fqbn esp32:esp32:esp32:PartitionScheme=custom,FlashSize=16M,FlashMode=qio,FlashFreq=80,CPUFreq=240 \
  --build-property "compiler.cpp.extra_flags=-DGMZ_FACTORY_TEST=1" firmware/GeigerOS
```

The version is `GEIGEROS_VERSION` in `src/core/Version.h`. Releases are built by GitHub Actions, see [docs/RELEASE.md](../docs/RELEASE.md).

## Flashing

| Case | How |
|---|---|
| Upload by USB | In the Arduino IDE or with `arduino-cli upload`. This writes only the four parts below. The settings and the touch calibration are kept, also those of GeigerOS 1.x, as long as *Erase All Flash Before Sketch Upload* is off |
| Full image | `_full.bin` at `0x0`. The gap between the parts is overwritten too, so the settings are lost |
| Update | `.gmz` package with the app, the web interface or the SD card |

| Address | Part |
|---|---|
| `0x1000` | Boot loader |
| `0x8000` | Partition table |
| `0xe000` | `boot_app0.bin`, selects the first firmware area |
| `0x10000` | GeigerOS |

The settings are at `0x9000`, at the same place as in GeigerOS 1.x.

## Tools

The Python scripts in `tools/` need Python 3.10 or newer.

| File | Purpose |
|---|---|
| `make_package.py` | Makes a `.gmz` package from the application image and adds it to `firmware.json`. Checks packages with `--verify` |
| `make_full_image.py` | Merges the four parts into one image for address `0x0`. It ends with the application and isn't filled up to 16 MB |
| `build_release.sh` | Builds GeigerOS and the factory test and makes all files of a release, like GitHub Actions does |
| `fastbuild.py` | Fast incremental builds for development, also flashes the device |
| `make_fonts.py` | Generates the fonts and icons of the display |
| `make_web.py` | Packs the web interface into the firmware |
| `screenshot.py` | Pictures and remote control of the display over USB, for tests and the documentation |
| `test_make_package.py` | Tests of the first two scripts: `python -m unittest discover -s firmware/tools` |

```bash
python firmware/tools/make_package.py GeigerOS.ino.bin -o GeigerOS-2.0.0-GMZ-06.gmz \
  --header firmware/GeigerOS/src/core/Version.h --manifest firmware.json
python firmware/tools/make_package.py --verify GeigerOS-2.0.0-GMZ-06.gmz --manifest firmware.json
python firmware/tools/make_full_image.py --build <build folder of arduino-cli> -o GeigerOS-2.0.0-GMZ-06_full.bin
```

The format of the packages is described in [docs/PROTOCOL.md](../docs/PROTOCOL.md#firmware-packages-gmz).

## Factory test

The same sketch, built with `GMZ_FACTORY_TEST=1`. It is made for checking a newly built board before the device is used.

1. Copy the GeigerOS package to an SD card as `firmware.gmz` and insert the card.
2. Flash `GMZ-06-FactoryTest-<version>_full.bin` by USB to `0x0`, as described in the [main README](../README.md#first-installation-or-change-from-geigeros-1x).
3. Calibrate the touch, set the board revision and start. Processor and flash, display controller, clock, SD card, battery voltage, Wi-Fi, Bluetooth and the internal tube are tested automatically. The test then asks for display, touch, LED, buzzer, charging circuit, high voltage, external tube and power button. Single tests can be repeated.
4. The revision and the result are stored in the device. A report is written to `/GMZ_Data/FactoryTest/` on the SD card and to the USB port (115200 baud).
5. If everything is all right, install GeigerOS from the SD card with the button at the end.

> [!NOTE]
> Don't install GeigerOS with the `_full` file after the test. It overwrites the stored revision and the result.

> [!WARNING]
> The high voltage is measured at the BNC socket and reaches about 450 V. Use a high-voltage probe with at least 1 GΩ. A normal multimeter loads the circuit and shows too little.

## Another hardware model

An update is only accepted if the model in the package is identical to `GMZ_HW_MODEL` of the running firmware. To add a new model:

1. Set `GMZ_HW_MODEL` in `src/core/Version.h` to the new name (at most 15 characters), and `GMZ_REV_MIN` / `GMZ_REV_MAX` to the board revisions this firmware works on.
2. Adapt the pin map in `src/core/Pins.h`, and the code in `src/hal/` if other parts are used.
3. If the flash size is different, adapt `partitions.csv` and the board settings.
4. Build it, and add the package to the **same** `firmware.json` with `make_package.py --manifest`. The file then has one entry per model, and the app picks the one for the connected device:

```json
{"schema":1,"version":"2.1.0","builds":[
  {"hw":"GMZ-06","revMin":0,"revMax":255,"file":"GeigerOS-2.1.0-GMZ-06.gmz","size":0,"sha256":"…"},
  {"hw":"GMZ-07","revMin":0,"revMax":255,"file":"GeigerOS-2.1.0-GMZ-07.gmz","size":0,"sha256":"…"}
]}
```

`build_release.sh` and `release-firmware.yml` build one model. They have to be extended for a second one.

## SD card

| Path | Purpose |
|---|---|
| `/firmware.gmz` | Is installed as soon as the card is inserted. Renamed to `/firmware.done` |
| `/RESET.txt` | Restores the factory settings (the file is deleted) |
| `/GMZ_Data/TimingCountLogs/TimingCountNNNNNN.txt` | One file per timed count: header (date, tube, voltage), then time in s, CPM, counts and dose rate per second, separated by tabs |
| `/GMZ_Data/FactoryTest/GMZ-<serial number>.txt` | Report of the factory test |

## Counter tubes

| Profile | Input | Dead time | Factor (µSv/h per CPM) | High voltage |
|---|---|---:|---:|---:|
| J305 80 mm | internal | 200 µs | 0.005644 | 450 V |
| SBM-20 | external | 1430 µs | 0.005732 | 400 V |
| SBM-19 / STS-6 | external | 1650 µs | 0.00177 | 400 V |
| 15 mm (type B) | external | 200 µs | 0.007746 | 450 V |
| Ludlum 44-9 | external | 200 µs | 0.0004 | 450 V |
| Custom | external | 10–5000 µs | 0.00005–0.5 | 250–450 V |

Pulses that follow the previous one within the dead time are ignored. The CPM is corrected with `N = n / (1 − n·τ)`, τ = dead time of the tube.
The factors of the external tubes can be replaced by a [calibration](../README.md#calibrate-an-external-tube).

## Names and addresses

`<sn>` is the serial number of the ESP32 core, from its factory MAC address.

| | |
|---|---|
| Bluetooth | `GMZ-<sn>`, e.g. `GMZ-9003776`, even if the user has given the device another name |
| Own Wi-Fi network | `GMZ-<sn>` |
| Web interface | `http://192.168.4.1` in the own network, otherwise `http://gmz-<sn>.local` |

All commands, settings and characteristics are in [docs/PROTOCOL.md](../docs/PROTOCOL.md).

Changes compared with earlier versions are listed in [CHANGELOG.md](../CHANGELOG.md).
