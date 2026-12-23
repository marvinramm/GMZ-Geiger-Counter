# Changelog

GeigerOS and the app GMZ Connect have their own versions. Sections of the firmware are called `[2.0.0]`, those of the app `[app 1.0.0]`.
The release workflows use the section of their version as release notes, see [docs/RELEASE.md](docs/RELEASE.md).

## [2.0.1] - 2026-12-23

### Fixed
- The device no longer crashes when a browser opens the web interface. Wi-Fi and Bluetooth together left too little memory for the display.
- The CPM chart of the web interface no longer has gaps when the phone pauses its Wi-Fi for a moment. The page gets the missing seconds from the device, also after it is opened again.

### Changed
- Bluetooth pauses while Wi-Fi is on and returns by itself afterwards. An app that is already connected stays connected until a browser opens the web interface.
- After an update the device checks the checksum of what is stored in the flash, not only of the received data.

### Factory test
- The test "Display controller" is removed. It failed on working devices, because the display can't be read back on this board. The tester still judges the display by eye. Don't use the factory test of 2.0.0.
- The display returns to full brightness after the test of the backlight.
- The count of the internal tube starts again if the power button was tested before it was finished. Before, the factory test never ended then.

## [2.0.0] - 2026-12-23

A new firmware for the GMZ-06. **It needs 16 MB of flash and one installation by USB**, because the flash is divided differently than in GeigerOS 1.x. After that, updates work with the app, the web interface and the SD card. See [Install the firmware](README.md#install-the-firmware).

### Added
- New touch interface based on LVGL, with four main views (ring, needle, CPM, dosimeter), a history of the last 60 minutes and eight accent colours.
- French, Spanish, Italian and Dutch in addition to English and German.
- Wi-Fi with a web interface, in the device's own network or in the user's network. Browsers log in with a PIN shown on the display.
- Updates with the app over Bluetooth, with the web interface and with the SD card. All three use the same `.gmz` package. The device checks the hardware model, the board revision and the checksum, and returns to the previous version if the new one doesn't start properly.
- Calibration of an external tube by comparison with the internal one.
- Automatic averaging window, and the statistical uncertainty of the count rate.
- Separate factory test firmware for newly built boards. It stores the board revision in the device.
- Animated boot screen, a guided first setup in nine steps and an own name for the device.
- Smooth scrolling with the scroll function of the display controller.
- The device counts the charging cycles of the battery, from this version on.

### Changed
- The charging symbol stays calm when the battery is almost full.
- Bluetooth: new protocol with commands, settings, logs and updates, see [docs/PROTOCOL.md](docs/PROTOCOL.md). A phone is paired with a 6-digit code. Apps for GeigerOS 1.x don't work with it.
- The device is called `GMZ-<serial number>` for Bluetooth and Wi-Fi.
- Work is divided between both cores: display, touch, clicks and pulse interrupts on core 1, measurement, SD card, commands, Bluetooth and Wi-Fi on core 0.
- The update file on the SD card is called `firmware.gmz` instead of `firmware.bin`.
- The dead time in the correction of the CPM is the one of the selected tube, before it was 200 µs for all tubes.
- Libraries: LVGL, NimBLE-Arduino and ArduinoJson instead of TFT_eSPI and the BLE library of the ESP32 core.

### Removed
- Restricted mode (`ADMIN.txt`) and the placeholders for boot logos.

## [app 1.0.0] - 2026-12-23

First version of GMZ Connect for GeigerOS 2, for Android 10 and newer.

- Live values, settings, timed counts, tube calibration and the logs on the SD card over Bluetooth LE.
- Firmware updates that are offered only if they fit the hardware of the connected device.
- English, German, French, Spanish, Italian and Dutch.

## GeigerOS 1.5.1 – GMZ-06

License cleanup and ESP32 core 3.x. The measurement method is unchanged; a change to the display is noted below.

- The library PCF8563 (GPL-3.0) is replaced by an own driver for the clock chip (`Rtc.cpp`). The GPL does not fit the noncommercial
  license of GeigerOS, so please do not redistribute the binaries of 1.5.0 and earlier.
- The CPM graph is redrawn by new code. It replaces a function by another author that had no license.
- The analog meter names its author (Bodmer) and license (FreeBSD).
- The firmware is now built with the ESP32 Arduino core 3.x (3.3.10). Backlight and buzzer use its new LEDC functions, and the SD card shares the SPI object of the display. The 2.0.x core no longer works.
- Ready-made firmware, with instructions for SD card and USB in the README.
- Fix: the update by SD card no longer ends in an endless restart loop when a `firmware.bak` from an earlier update is on the card. The file is now renamed before the update instead of after it.
- Fix: a removed SD card is unmounted, so a card inserted later is read correctly.
- New file `THIRD-PARTY-NOTICES.md` with the licenses of the libraries in the compiled firmware.

## GeigerOS 1.5.0 – GMZ-06, public release

Cleanup of GeigerOS 1.4.3, the last version that was delivered with the GMZ-06. The user interface and the
measurement method are unchanged.

**Code**
- All comments in English, SPDX license headers, consistent formatting, commented-out code removed.
- Tube parameters (dead time, conversion factor, high voltage) in one table instead of five copies of the
  same code; the same for the tissue weighting factors, EEPROM addresses, BLE characteristics and log texts.
- Display configuration moved into the sketch (`build_opt.h`), so the stock TFT_eSPI library can be used.
- The equipment of the board (`TYPE`) can be set from the build command; ready-made binaries in the release.
- Customer logos removed from the firmware; `CustomLogoSmall1/2` are neutral placeholders now.

**Fixes**
- Pulse interrupts are placed in IRAM, counters shared with the interrupts are `volatile`.
- External tube dead time is checked overflow-safe (pulses could be dropped around the `micros()` overflow every
  71 minutes).
- Battery voltage: the calibration table was only interpolated on its lowest segment; it is now interpolated on
  the correct segment. *The displayed battery level is up to ~0.08 V higher in the middle of the range – please
  check it against a multimeter on a real device.*
- Maximum dose rate is compared in a common unit, so a reading in mSv/h is no longer overwritten by a larger
  number in µSv/h.
- SD card: file handles of existence checks were not closed, `printf` was called with `String` objects.
- Firmware update from SD checks whether the update could be started.
- Touch calibration: the confirmation loop read uninitialised coordinates when the display was not touched.
- Bluetooth: total dose in Rem mode sent the dose level instead of the dose, and values ≥ 1000 µSv were labelled
  mSv without being converted. Every characteristic now has its own notification descriptor.
- EEPROM validation of the time format and dose unit could never fail (comparison of a `bool` with 1).

## Earlier versions

| Version | Hardware | Notes |
|---|---|---|
| 1.10 – 1.4.3 | GMZ-06 | Two tube inputs, BLE and GMZ Connect app, timed count, restricted mode |
| 0.95 – 1.05 | GMZ-05 | 3.95" display, external tube profiles, Wi-Fi configuration portal |
| 0.7 – 0.9 | GMZ-04 | First GeigerOS on the M.2 hardware (Jugend forscht 2021) |
