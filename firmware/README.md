# GeigerOS firmware

GeigerOS 1.5.1 runs on the **GMZ-06** (ESP32-D0WDQ6, 4 MB flash). It is an Arduino sketch for the ESP32 core 3.x.

## Source files

| File | Content |
|---|---|
| `GeigerOS.ino` | Main loop: measurement every second, display and Bluetooth every 500 ms, backlight timeout |
| `Measure.cpp` | Pulse interrupts, CPM ring buffers, dead-time correction, dose calculation, battery |
| `Rtc.cpp` | Driver for the PCF8563 real-time clock (I²C) |
| `Functions.cpp` | Hardware init, high voltage, alarm levels, LED/alarm task on core 0, buzzer, EEPROM settings, serial log |
| `Display.cpp` | User interface: pages, touch handling, graph, analog meter, settings (German / English) |
| `ESP32_SD.cpp` | SD card, timed-count logging, firmware update and factory reset via SD |
| `ESP32_BLE.cpp` | Bluetooth LE service for the GMZ Connect app |
| `Settings.h` | Build configuration (variant, logging, defaults) |
| `Pins.h` | GMZ-06 pin map |
| `build_opt.h` | TFT_eSPI display configuration (compiler flags, applied to the library as well) |
| `Bitmap.cpp` | Icons; `CustomLogoSmall1/2` are placeholders for an optional boot logo |

## Build

Arduino IDE 2 or arduino-cli with:

- **ESP32 core 3.x** (built with 3.3.10; the 2.0.x core has a different LEDC API and no longer works)
- Library: **TFT_eSPI** ≥ 2.5 (Bodmer)
- Board *ESP32 Dev Module*, CPU 240 MHz, flash 4 MB QIO 80 MHz,
  partition scheme **Minimal SPIFFS (1.9MB APP with OTA/190KB SPIFFS)**

```bash
arduino-cli compile --fqbn espressif:esp32:esp32:PartitionScheme=min_spiffs firmware/GeigerOS
# Lite / Lite+ variant:
arduino-cli compile --fqbn espressif:esp32:esp32:PartitionScheme=min_spiffs \
  --build-property "compiler.cpp.extra_flags=-DTYPE=1" firmware/GeigerOS
```

The display settings are not taken from the library's `User_Setup.h` but from `build_opt.h`, which the ESP32
core passes to every compiled file. If you change a display pin in `Pins.h`, change it there too.

## Configuration (`Settings.h`)

| Setting | Meaning |
|---|---|
| `TYPE` | 0 – PRO (internal + external tube), 1 – Lite (internal tube only, without RTC, SD card and USB-serial converter), 2 – Lite+ (external tube only) |
| `BITMAP_MODE` | 0 – no logo, 1/2 – one or two custom logos (240 × 50 px) on the boot screen |
| `LOG` | 0 – off, 1 – status messages, 2 – full measurement log every second (115200 baud) |
| `RESTRICTED_MODE` | 1 – locks touch calibration, date/time, update and factory reset until `/ADMIN.txt` is on the SD card |
| `STD_LANGUAGE`, `STD_TIME_FORMAT`, `STD_ACCENT_COLOR` | Factory defaults |

## Flashing

The ready-made firmware for the PRO variant and step-by-step instructions are in the [main README](../README.md#install-the-firmware).
If you build it yourself:

| Case | How |
|---|---|
| Empty board | Upload the sketch by USB, in the Arduino IDE or with `arduino-cli upload` |
| Update | Export the compiled binary, copy `GeigerOS.ino.bin` to the SD card as `/firmware.bin` and restart, or flash it to `0x10000` |

On the first start (or after a factory reset) the device asks for the touch calibration.

## SD card

| Path | Purpose |
|---|---|
| `/firmware.bin` | Installed at boot, then renamed to `/firmware.bak` |
| `/RESET.txt` | Restores the factory settings at boot (the file is deleted) |
| `/ADMIN.txt` | Unlocks the settings when `RESTRICTED_MODE` is 1 |
| `/GMZ_Data/TimingCountLogs/TimingCountNNNNNN.txt` | One file per timed count: header (date, tube, voltage), then `time [s] ⇥ CPM ⇥ counts ⇥ dose` per second, then a summary |

The dose column is written with a decimal comma so the files open directly in a German spreadsheet.

## Counter tubes

| Profile | Input | Dead time | Factor (µSv/h per CPM) | High voltage |
|---|---|---:|---:|---:|
| J305 80 mm | internal | – | 0.005644 | 450 V |
| SBM-20 | external | 1430 µs | 0.005732 | 400 V |
| SBM-19 / STS-6 | external | 1650 µs | 0.00177 | 400 V |
| 15 mm (type B) | external | 30 µs | 0.007746 | 450 V |
| Ludlum 44-9 | external | 30 µs | 0.0004 | 450 V |
| Custom | external | 500 µs | 1.2 / background CPM | selectable 250–450 V |

Pulses on the external input that follow the previous one within the dead time are ignored. The CPM is
additionally corrected with `N = n / (1 − n·τ)`, τ = 200 µs.

## Bluetooth LE

The device advertises as `GMZ-06_<serial number>` with the service `4fafc201-1fb5-459e-8fcc-c5c9c331914b`.
All characteristics are *notify* and send UTF-8 strings every 500 ms while a client is connected.

| Characteristic | Value | Example |
|---|---|---|
| `beb5483e-36e1-4688-b7f5-ea07361b26a8` | CPM | `26` |
| `e3223119-9445-4e96-a4a1-85358c4046a2` | Running count of the selected tube | `301` |
| `f33ed397-47ca-426a-9fd7-17cfbf5a90b5` | Battery | `87%` |
| `ee5c91a8-2e8e-477e-88c9-d28e7806e46c` | Tube voltage | `450V` |
| `bf02b4c6-b886-4a13-beff-aaa9d5e119e2` | Dose level 0 – 4 | `0` |
| `90abe9e7-91f2-4782-9ba9-b248804cb290` | Dose rate | `0.1467 uSv/h` |
| `f9d0f50d-f558-4472-9151-e8f053ae2f38` | Selected tube (1 – internal, 0 – external) | `1` |
| `f08aa913-8e8f-494a-ac3c-c586b6b719f0` | Total dose | `0.02831 uSv` |
| `79b5e4af-5d56-4311-8e16-96708c8649e1` | Maximum dose rate | `0.16 uSv/h` |
| `71d5574a-b20c-4904-a0f2-135d2d39504f` | Firmware version | `1.5.1` |

Changes compared with earlier versions are listed in [CHANGELOG.md](../CHANGELOG.md).
