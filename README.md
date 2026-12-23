# GMZ Geiger Counter – GeigerOS

[![License: CC BY-NC-SA 4.0](https://img.shields.io/badge/License-CC%20BY--NC--SA%204.0-lightgrey.svg)](LICENSING.md)

**Handheld Geiger–Müller counter with an ESP32, a 3.95" touch display, an internal and an external counter tube, dose calculation, SD logging, an Android app and a web interface – designed, built and programmed from scratch over three hardware generations.**

<p align="center">
  <img src="docs/images/gmz06_device.jpg" alt="GMZ-06 in its housing" height="420">
  <img src="docs/images/gmz06_external_tube.jpg" alt="GMZ-06 board with an external tube on the BNC input" height="420">
</p>

<p align="center"><sub>Photos of the real device; the GeigerOS 2 screens were inserted afterwards from screenshots.</sub></p>

The project started in 2020 as my **Jugend forscht** entry and won the **Berlin regional round 2021** together with the award for the **best interdisciplinary project**. In the following years the prototype grew into the GMZ-06 (*GMZ = Geiger-Müller-Zähler*), and **several devices were built and sold to a laboratory in Berlin-Buch**. Hardware, firmware (GeigerOS), housing and the Android app are my own work.

## Features (GMZ-06)

- **Two counter tubes at once**: internal J305 (80 mm) and any external tube on a BNC connector, with profiles for SBM-20, SBM-19/STS-6, 15 mm type B, Ludlum 44-9 and a custom tube
- **Software-controlled high voltage**, 250–450 V in five steps, set per tube profile
- Count rate (CPM) with dead-time correction and statistical uncertainty, **dose rate** in µSv/h or mRem/h, total dose, maximum dose rate
- **Touch interface** made with LVGL: four main views (ring, needle, CPM, dosimeter), history of the last 60 minutes, eight accent colours, display can be turned by 180°
- Averaging window automatic or fixed (5 / 60 / 180 s)
- **Tube calibration**: determines the factor of an external tube by comparison with the internal one
- **Alarms** for dose rate and total dose, RGB status LED and buzzer
- **Timed count** from 1 to 995 minutes with logging to micro SD, real-time clock
- **Bluetooth LE** for the Android app [*GMZ Connect*](#gmz-connect-android-app)
- **Wi-Fi** with a [web interface](#web-interface) for every browser, in the device's own network or in yours
- **Updates** with the app, the web interface or the SD card. The device checks that a package is made for its hardware before it erases anything
- User interface in English, German, French, Spanish, Italian and Dutch, Li-ion battery with USB-C charging

**GeigerOS on the device** (here in German)

![GeigerOS on the device: needle, CPM, dosimeter, settings and first setup](docs/images/device.png)

**The app GMZ Connect**

![GMZ Connect: dose rate, CPM, dosimeter and firmware update](docs/images/app.png)

**The web interface**

![Web interface of the device](docs/images/web.png)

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
    ESP --- BLE(["Bluetooth LE → app"])
    ESP --- WIFI(["Wi-Fi → browser"])
```

1. **High voltage.** A TLC555 switches a high-voltage transistor into a 10 mH inductor. The flyback pulses are rectified into a 1 kV capacitor and feed the tube anodes through 4.7 MΩ resistors. A PWM signal from the ESP32 adjusts the converter, so the output can be set between 250 V and 450 V and every tube runs on its plateau.
2. **Detection.** Ionising radiation that enters the tube starts a gas discharge (Townsend avalanche). For a few microseconds the tube conducts, and the current produces a short pulse on the cathode resistor.
3. **Pulse shaping.** An NPN transistor turns this pulse into a clean 0–3.3 V logic pulse. Each tube has its own input, so both can be counted at the same time.
4. **Counting.** Every falling edge triggers an interrupt. Once per second the running count goes into ring buffers, from which the firmware calculates the CPM over the selected window and corrects it for the tube dead time (`N = n / (1 − n·τ)`).
5. **Dose.** The CPM is converted with the tube's sensitivity into the ambient dose equivalent rate. For the SBM-20, the datasheet gamma sensitivity (29 cps per mR/h for Ra-226 and 22 cps per mR/h for Co-60, average 25.5) gives 1530 CPM per mR/h, or ≈ 174 CPM per µSv/h, so `H [µSv/h] = CPM × 0.00573`. The internal J305 uses 0.00564 accordingly.
6. **Two cores.** Core 1 runs the display and touch, the pulse interrupts, and the clicks and alarm tones. Core 0 does the measurement, the SD card, the commands from the app and the browser, Bluetooth and Wi-Fi. So the display stays smooth while an app is connected, and a slow SD card doesn't delay the measurement.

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
| MCU | ESP32 module on a **swappable M.2 card** | ESP32 chip-down (ESP32-D0WDQ6, 16 MB flash, PCB antenna) | ESP32 chip-down (ESP32-D0WDQ6, 16 MB flash) |
| Display | 240×320 touch | **3.95" 320×480 touch** | 3.95" 320×480 touch |
| Counter tube | SBM-20 (internal) | **BNC input for external tubes** | **internal J305 + external BNC, counted in parallel** |
| High voltage | TLC555 converter, trimmer | TLC555 converter, digital potentiometer | TLC555 converter, set by PWM, 250–450 V |
| Extras | MPU-6050 gyro, RTC, SD, Wi-Fi/BT | RTC, SD, Wi-Fi config portal, USB-C | RTC, SD, **BLE + Android app**, Wi-Fi + web interface, RGB LED |
| Firmware | GeigerOS 0.7 – 0.9 | GeigerOS 0.95 – 1.05 | GeigerOS 1.10 – **2.0** |

<p align="center">
  <img src="docs/images/gmz04_render.jpg" alt="GMZ-04 render" width="32%">
  <img src="docs/images/gmz05_render_bnc.jpg" alt="GMZ-05 render" width="32%">
  <img src="docs/images/gmz06_board.jpg" alt="GMZ-06 board" width="32%">
</p>

- **GMZ-04** was the first device on a real PCB. The microcontroller sits on an M.2 card, so it can be swapped or upgraded without changing the main board. The housing is 3D-printed.
- **GMZ-05** dropped the M.2 card for a chip-down ESP32 design. That made the board much more compact and made room for a larger display and a BNC connector for external tubes.
- **GMZ-06** reworked the whole design: two tube inputs at the same time, a simpler and more robust high-voltage control, Bluetooth LE with an app, and a firmware that was restructured and extended with medical mode, timed counts and alarms. GeigerOS 2.0 is a new firmware for the same hardware, with a new interface, app and web interface.

Schematics and BOMs are in [`hardware/`](hardware/). Gerber and housing files are attached to the [releases](../../releases).

## GMZ Connect (Android app)

<img src="app/docs/logo.svg" alt="GMZ Connect logo" width="96" align="right">

The app shows the live values of the device, changes its settings, runs timed counts and tube calibrations, reads the logs on the SD card and installs firmware updates. It works directly over Bluetooth LE, without an account or a server.

1. Download the newest `GMZ-Connect-<version>.apk` from the [app releases](../../releases?q=app-v&expanded=true) on a phone with Android 10 or newer and open it. Allow the installation from this source when Android asks.
2. Switch the device on. It appears in the app as `GMZ-<serial number>`, e.g. `GMZ-9003776`. The serial number is the one of the ESP32 core and never changes.
3. Connect and enter the **6-digit code** that the device shows. This is only needed once per phone.

The app needs GeigerOS 2. Its source code is in [`app/`](app/), and the Bluetooth protocol is described in [docs/PROTOCOL.md](docs/PROTOCOL.md).

## Web interface

The same functions are available in a browser, without an app:

1. Switch on Wi-Fi on the device or in the app. Either the device opens its **own network** `GMZ-<serial number>`, or it joins **your network**.
2. Open `http://192.168.4.1` in the device's own network. In your network, use the address on the display or `http://gmz-<serial number>.local`.
3. Enter the **6-digit PIN** that the device shows.

The page comes from the device itself and needs no internet connection. Bluetooth pauses while Wi-Fi is on, so switch off Wi-Fi again to use the app.

## Calibrate an external tube

The factors of the external tubes come from data sheets, and single tubes differ from them. GeigerOS can measure the factor by comparing the external tube with the internal J305:

```
factor_ext = factor_int × CPM_int / CPM_ext
```

Both count rates are corrected for the dead time of their tube. The factor is stored for the selected tube and can be reset to the data sheet value at any time.

**The formula is only right if both tubes are in the same radiation field.** Place them side by side, parallel and at the same distance from the source, and don't move anything during the measurement. Close to a small source the dose rate changes strongly with every centimetre, so a larger distance gives a better result.

Set the time (1 to 240 minutes per tube) so that both tubes collect enough counts. At least 400 per tube are required. If the tubes need different voltages, they are measured in turns, and the calibration takes twice as long.

| Counts per tube | Statistical uncertainty of the factor (2 σ) |
|---:|---:|
| 400 | ±14 % |
| 1,000 | ±9 % |
| 10,000 | ±3 % |

Limits of the method:

- **It is a comparison, not an official calibration.** The result can't be better than the factor of the internal tube, which comes from a data sheet itself.
- **Energy dependence.** Every type of tube reacts differently to the energy of the radiation. The factor is right for the radiation it was measured with, e.g. Cs-137, and can be clearly off for others.
- **Type of radiation.** Tubes with a thin window also count alpha and soft beta radiation, which doesn't reach the inside of the J305. Use a gamma source, and shield beta radiation from both tubes.

## Repository layout

```
firmware/GeigerOS/   GeigerOS 2 for the GMZ-06 (Arduino, ESP32) and the factory test
firmware/web/        Web interface
firmware/tools/      Tools for building firmware packages, fonts and the web interface
app/                 GMZ Connect, the Android app (Kotlin)
hardware/GMZ-0x/     Schematics (PDF) and bills of materials (CSV)
data/                Shielding experiment: raw data and plot script
docs/                Protocol, releases, measurement documentation and images
tools/               Script for the signing key of the app
```

## Install the firmware

The compiled firmware for the GMZ-06 is attached to the [latest release](../../releases/latest):

| File | Use it for |
|---|---|
| `GeigerOS-<version>-GMZ-06.gmz` | [**Update**](#update-geigeros-2), if GeigerOS 2 is already on the device |
| `GeigerOS-<version>-GMZ-06_full.bin` | [**First installation**](#first-installation-or-change-from-geigeros-1x) by USB, also for the change from GeigerOS 1.x |
| `GMZ-06-FactoryTest-<version>_full.bin` | [Hardware test](#factory-test) of a newly built board |

> [!IMPORTANT]
> GeigerOS 2 needs **16 MB of flash**. The [bill of materials](hardware/GMZ-06/GMZ-06_rev2_bom.csv) contains a 16 MB chip (IC5, W25Q128), but the schematic also allows a 4 MB chip (W25Q32). A device with 4 MB stays on [GeigerOS 1.5.1](../../releases/tag/v1.5.1).

### Update GeigerOS 2

The settings, the calibrations and the paired phones are kept. Charge the battery or connect the USB cable first.

| | |
|---|---|
| **App** | Connect the device. The app finds the newest version for its hardware, downloads it and transfers it over Bluetooth |
| **Web interface** | Log in, choose the `.gmz` file and start the update |
| **SD card** | Rename the `.gmz` file to exactly `firmware.gmz`, copy it to the top level of a FAT32-formatted card, not into a folder, and insert the card. Windows may hide the file extension, so make sure it is not called `firmware.gmz.gmz` |

The device checks the model and the board revision before it erases anything, and the checksum before it uses the new version. Then it restarts. On the SD card the file is called `firmware.done` afterwards, so it isn't installed again. If the new version doesn't start properly, the device returns to the previous one by itself.

### First installation or change from GeigerOS 1.x

GeigerOS 2 divides the flash differently than 1.x. That's why **every device needs one installation by USB**. After that, all updates work with the app, the web interface and the SD card.

This needs no software, only **Chrome** or **Edge** on a computer. Firefox and Safari don't work.

> [!WARNING]
> The `_full` file overwrites the settings. The device asks for the touch calibration again on the first start. If you want to keep the settings of GeigerOS 1.x, build the firmware yourself and [flash only its parts](firmware/README.md#flashing).

1. Download `GeigerOS-<version>-GMZ-06_full.bin`.
2. Connect the device directly to the computer with a USB **data** cable and switch it on. Avoid USB hubs, they can interrupt the connection.
3. Open Espressif's online flasher: **<https://espressif.github.io/esptool-js/>**
4. Under *Program*, keep the baud rate at 921600 and click **Connect**. Choose *CP210x USB to UART Bridge* in the list. The page then shows the chip as ESP32.
5. Change **Flash Address** to `0x0` and select the downloaded file. Leave the other options as they are.
6. Click **Program** and wait until the console reports that it is finished.
7. Click **Disconnect** and switch the device off and on again. On the first start it asks you to touch the corners of the display for the calibration.

| Problem | Solution |
|---|---|
| The device isn't in the list | Try another cable and USB port. If that doesn't help, install the [CP210x driver](https://www.silabs.com/developer-tools/usb-to-uart-bridge-vcp-drivers) |
| *Connect* fails or the port is busy | Close other programs that use the port, e.g. the Arduino serial monitor |
| The transfer stops | Connect the device without a hub and choose 115200 baud |
| The screen stays dark after flashing | Check that the address was `0x0` and that you used the `_full` file |
| The device restarts again and again after flashing | Flash the `_full` file again. If it stays that way, the board may have a 4 MB flash chip: install [GeigerOS 1.5.1](../../releases/tag/v1.5.1) |
| `firmware.gmz` on the SD card is ignored | Check the name and that the file is not in a folder. GeigerOS 1.x doesn't know this format, it needs the installation by USB |
| The update is refused because of the model or revision | The package is for other hardware. Download the file for your device |
| The old version runs again after an update | The new version didn't start properly. Try it again, and open an issue if it happens a second time |

### Factory test

The factory test is a separate firmware for newly built boards. It checks the parts of the hardware one after the other, and stores the board revision and the result in the device. How it works is described in [firmware/README.md](firmware/README.md#factory-test).

## Build it yourself

The firmware is an Arduino sketch in `firmware/GeigerOS/`. It is built with the ESP32 core 3.x and the libraries *LVGL*, *NimBLE-Arduino* and *ArduinoJson*. Board settings, structure and tools are described in [firmware/README.md](firmware/README.md).

The app is a Gradle project in `app/`. Open this folder in Android Studio, or run `./gradlew :mobile:assembleDebug` in it. How releases are made is described in [docs/RELEASE.md](docs/RELEASE.md), and the changes are listed in the [changelog](CHANGELOG.md).

## ⚠️ Safety and limitations

- The device generates **up to about 450 V**. The current is very small, but don't touch the high-voltage section or the tube contacts while the device is on.
- Use radioactive sources only with permission and under the applicable radiation protection rules.
- The GMZ is a **measuring and teaching device, not a calibrated dosimeter**. The dose values rely on datasheet sensitivities for gamma radiation, also after a tube calibration, and are not suitable for radiation protection decisions.
- The hardware files come without any warranty.

## License

The GMZ is licensed under [CC BY-NC-SA 4.0](LICENSE). This covers the firmware (GeigerOS), the app (GMZ Connect), the hardware design files, the documentation, the images and the measurement data.

| | |
|---|---|
| ✅ Private, educational and research use | free |
| ✅ Building, modifying and sharing it for noncommercial purposes | free, with **attribution**: credit Marvin Ramm and link to this repository. Adaptations must use the same license |
| 💼 **Commercial use** (selling devices, boards or kits, use in a product) | **only with a written agreement**, e.g. a commercial license or revenue share. Contact marvin@ramm-eng.de |

Details and the exact attribution text are in [LICENSING.md](LICENSING.md).

Copyright © 2021–2026 Marvin Ramm
