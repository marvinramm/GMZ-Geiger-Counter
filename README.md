# GMZ Geiger Counter – GeigerOS

[![License: CC BY-NC-SA 4.0](https://img.shields.io/badge/License-CC%20BY--NC--SA%204.0-lightgrey.svg)](LICENSING.md)

**Handheld Geiger–Müller counter with an ESP32, a 3.95" touch display, an internal and an external counter tube, dose calculation, SD logging and a Bluetooth app – designed, built and programmed from scratch over three hardware generations.**

<p align="center">
  <img src="docs/images/gmz06_device.jpg" alt="GMZ-06 in its housing" height="420">
  <img src="docs/images/gmz06_external_tube.jpg" alt="GMZ-06 board with an external tube on the BNC input" height="420">
</p>

The project started in 2020 as my **Jugend forscht** entry and won the **Berlin regional round 2021** together with the award for the **best interdisciplinary project**. In the following years the prototype grew into the GMZ-06 (*GMZ = Geiger-Müller-Zähler*), and **several devices were built and sold to a laboratory in Berlin-Buch**. Hardware, firmware (GeigerOS), housing and the Android app are my own work.

## Features (GMZ-06)

- **Two counter tubes at once**: internal J305 (80 mm) and any external tube on a BNC connector, with profiles for SBM-20, SBM-19/STS-6, 15 mm type B, Ludlum 44-9 and a custom tube
- **Software-controlled high voltage**, 250–450 V in five steps, set per tube profile
- Count rate (CPM) with dead-time correction, **dose rate** in µSv/h or mRem/h, total dose, maximum dose rate
- Three main views (dose rate, CPM graph, analog meter) and an adjustable averaging window (5 / 60 / 180 s)
- **Alarms** for dose rate and total dose, RGB status LED and buzzer driven by the second CPU core
- **Timed count** with logging to micro SD, real-time clock
- **Bluetooth LE** interface for the *GMZ Connect* Android app
- Firmware update and factory reset via files on the SD card, restricted mode for classrooms
- German / English user interface, Li-ion battery with USB-C charging
- Three build variants from one board: **PRO** (both tubes), **Lite** (internal tube, reduced equipment), **Lite+** (external tube only)

## How it works

```mermaid
flowchart LR
    HV["High-voltage generator<br/>TLC555 + HV transistor + 10 mH coil<br/>250–450 V"] -- "4.7 MΩ" --> T1["J305 tube<br/>(internal)"]
    HV -- "4.7 MΩ" --> T2["BNC: external tube"]
    T1 --> P1["Pulse shaper<br/>NPN transistor"]
    T2 --> P2["Pulse shaper<br/>NPN transistor"]
    P1 -- "3.3 V pulse" --> ESP["ESP32<br/>interrupt counter"]
    P2 -- "3.3 V pulse" --> ESP
    ESP -- "PWM: voltage setpoint" --> HV
    ESP --- UI["3.95-inch touch TFT"]
    ESP --- SD[("micro SD")]
    ESP --- BLE(["BLE → app"])
```

1. **High voltage.** A TLC555 switches a high-voltage transistor into a 10 mH inductor. The flyback pulses are rectified into a 1 kV capacitor and feed the tube anodes through 4.7 MΩ resistors. A PWM signal from the ESP32 adjusts the converter, so the output can be set between 250 V and 450 V and every tube runs on its plateau.
2. **Detection.** Ionising radiation that enters the tube starts a gas discharge (Townsend avalanche). For a few microseconds the tube conducts, and the current produces a short pulse on the cathode resistor.
3. **Pulse shaping.** An NPN transistor turns this pulse into a clean 0–3.3 V logic pulse. Each tube has its own input, so both can be counted at the same time.
4. **Counting.** Every falling edge triggers an interrupt. Once per second the running count goes into ring buffers, from which the firmware calculates the CPM over the selected window and corrects it for the tube dead time (`N = n / (1 − n·τ)`).
5. **Dose.** The CPM is converted with the tube's sensitivity into the ambient dose equivalent rate. For the SBM-20, the datasheet gamma sensitivity (29 cps per mR/h for Ra-226 and 22 cps per mR/h for Co-60, average 25.5) gives 1530 CPM per mR/h, or ≈ 174 CPM per µSv/h, so `H [µSv/h] = CPM × 0.00573`. The internal J305 uses 0.00564 accordingly.
6. **Two cores.** Core 1 runs measurement, display and Bluetooth. Core 0 only drives the status LED and the alarm tone, so the UI never blocks the alarm.

![Single pulse on the oscilloscope](docs/images/scope_pulse.png)

*One detected particle. Blue (50 V/div): the high voltage at the tube dips briefly while the tube conducts. Yellow (1 V/div): the pulse that reaches the shaping stage. It rises within a few microseconds and has decayed after about 100 µs.*

## Measurements: shielding experiment

For the Jugend forscht project I measured how well paper, plastic, steel and lead shield the radiation of three school sources (Ra-226, Kr-85, Cs-137) at 1–15 cm from the tube. The measurements were made with the SBM-20 prototype in December 2020. Each point is a single one-minute count, and the background was 23 CPM.

![Count rate behind different absorbers](docs/images/shielding_count_rate.png)

![Transmission at 5 cm](docs/images/shielding_transmission.png)

- **Kr-85 (β):** 1 mm of paper lets through 12 %, and 2 mm of plastic or 0.6 mm of steel stop it completely.
- **Cs-137 (γ):** paper and plastic have no measurable effect, and 3 mm of steel hardly any. Even **24 mm of lead** still let through 42 % at 5 cm.
- **Ra-226:** the counts drop strongly behind paper and plastic and reach the background behind 3 mm of steel. Because the steel wall of the SBM-20 already stops alpha particles, these counts come mainly from the beta and gamma radiation of the radium daughters, not from the alpha radiation itself.
- With a single one-minute count per point, the statistical uncertainty is about ±√N (e.g. ±15 CPM at 230 CPM). Differences of a few percent, such as 3 mm vs. 0.6 mm of steel for Cs-137, are within this noise.

All values are in [`data/shielding.csv`](data/shielding.csv), the tables and the method are in [docs/measurements.md](docs/measurements.md), and [`data/scripts/plot_shielding.py`](data/scripts/plot_shielding.py) reproduces the figures.

## Hardware generations

| | GMZ-04 (V4) – 2021 | GMZ-05 (V5) – 2022 | GMZ-06 (V6) – 2023 |
|---|---|---|---|
| Idea | Jugend forscht device | compact redesign | optimised final version |
| MCU | ESP32 module on a **swappable M.2 card** | ESP32 chip-down (ESP32-D0WDQ6, 16 MB flash, PCB antenna) | ESP32 chip-down |
| Display | 240×320 touch | **3.95" 320×480 touch** | 3.95" 320×480 touch |
| Counter tube | SBM-20 (internal) | **BNC input for external tubes** | **internal J305 + external BNC, counted in parallel** |
| High voltage | TLC555 converter, trimmer | TLC555 converter, digital potentiometer | TLC555 converter, set by PWM, 250–450 V |
| Extras | MPU-6050 gyro, RTC, SD, Wi-Fi/BT | RTC, SD, Wi-Fi config portal, USB-C | RTC, SD, **BLE + Android app**, RGB LED, 3 variants |
| Firmware | GeigerOS 0.7 – 0.9 | GeigerOS 0.95 – 1.05 | GeigerOS 1.10 – **1.5.0** |

<p align="center">
  <img src="docs/images/gmz04_render.jpg" alt="GMZ-04 render" width="32%">
  <img src="docs/images/gmz05_render_bnc.jpg" alt="GMZ-05 render" width="32%">
  <img src="docs/images/gmz06_board.jpg" alt="GMZ-06 board" width="32%">
</p>

- **GMZ-04** was the first device on a real PCB. The microcontroller sits on an M.2 card, so it can be swapped or upgraded without changing the main board. The housing is 3D-printed.
- **GMZ-05** dropped the M.2 card for a chip-down ESP32 design. That made the board much more compact and made room for a larger display and a BNC connector for external tubes.
- **GMZ-06** reworked the whole design: two tube inputs at the same time, a simpler and more robust high-voltage control, Bluetooth LE with an app, and a firmware that was restructured and extended with medical mode, timed counts and alarms.

Schematics and BOMs are in [`hardware/`](hardware/). Gerber files, housing files and firmware binaries for every generation are attached to the [releases](../../releases).

## Repository layout

```
firmware/GeigerOS/   GeigerOS 1.5.0 for the GMZ-06 (Arduino, ESP32)
hardware/GMZ-0x/     Schematics (PDF) and bills of materials (CSV)
data/                Shielding experiment: raw data and plot script
docs/                Measurement documentation and images
```

## Build and flash

**Prebuilt binaries** are attached to the [latest release](../../releases/latest):

- `GeigerOS-v1.5.0-GMZ-06-PRO_full.bin` – complete image for an empty board:
  `esptool.py --chip esp32 write_flash 0x0 GeigerOS-v1.5.0-GMZ-06-PRO_full.bin`
- `GeigerOS-v1.5.0-GMZ-06-PRO.bin` – application only: copy it to the SD card as `/firmware.bin` and restart the device, or flash it to `0x10000`.
- `Lite` and `LitePlus` builds for the other variants.

To build it yourself, open `firmware/GeigerOS/GeigerOS.ino` in the Arduino IDE with the ESP32 core 2.0.x and the libraries *TFT_eSPI* and *PCF8563*. The display configuration comes from `build_opt.h` in the sketch folder. Settings, the Bluetooth interface and the SD card files are described in [firmware/README.md](firmware/README.md).

## ⚠️ Safety and limitations

- The device generates **up to about 450 V**. The current is very small, but don't touch the high-voltage section or the tube contacts while the device is on.
- Use radioactive sources only with permission and under the applicable radiation protection rules.
- The GMZ is a **measuring and teaching device, not a calibrated dosimeter**. The dose values rely on datasheet sensitivities for gamma radiation and are not suitable for radiation protection decisions.
- The hardware files come without any warranty.

## License

The GMZ is licensed under [CC BY-NC-SA 4.0](LICENSE). This covers the firmware (GeigerOS), the hardware design files, the documentation, the images and the measurement data.

| | |
|---|---|
| ✅ Private, educational and research use | free |
| ✅ Building, modifying and sharing it for noncommercial purposes | free, with **attribution**: credit Marvin Ramm and link to this repository. Adaptations must use the same license |
| 💼 **Commercial use** (selling devices, boards or kits, use in a product) | **only with a written agreement**, e.g. a commercial license or revenue share. Contact marvin@ramm-eng.de |

Details and the exact attribution text are in [LICENSING.md](LICENSING.md).

Copyright © 2021–2026 Marvin Ramm
