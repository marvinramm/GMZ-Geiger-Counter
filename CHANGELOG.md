# Changelog

## GeigerOS 1.5.1 – GMZ-06

License cleanup. The measurement method is unchanged; a change to the display is noted below.

- The library PCF8563 (GPL-3.0) is replaced by an own driver for the clock chip (`Rtc.cpp`). The GPL does not fit the noncommercial
  license of GeigerOS, so please do not redistribute the binaries of 1.5.0 and earlier.
- The CPM graph is redrawn by new code. It replaces a function by another author that had no license.
- The analog meter names its author (Bodmer) and license (FreeBSD).
- New file `THIRD-PARTY-NOTICES.md` with the licenses of the libraries in the compiled firmware.

## GeigerOS 1.5.0 – GMZ-06, public release

Cleanup of GeigerOS 1.4.3, the last version that was delivered with the GMZ-06. The user interface and the
measurement method are unchanged.

**Code**
- All comments in English, SPDX license headers, consistent formatting, commented-out code removed.
- Tube parameters (dead time, conversion factor, high voltage) in one table instead of five copies of the
  same code; the same for the tissue weighting factors, EEPROM addresses, BLE characteristics and log texts.
- Display configuration moved into the sketch (`build_opt.h`), so the stock TFT_eSPI library can be used.
- Variant (`TYPE`) can be set from the build command; release binaries for PRO, Lite and Lite+.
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
| 1.10 – 1.4.3 | GMZ-06 | Two tube inputs, BLE and GMZ Connect app, timed count, restricted mode, variants |
| 0.95 – 1.05 | GMZ-05 | 3.95" display, external tube profiles, Wi-Fi configuration portal |
| 0.7 – 0.9 | GMZ-04 | First GeigerOS on the M.2 hardware (Jugend forscht 2021) |
