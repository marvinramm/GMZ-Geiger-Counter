// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/codemarv42
//
// GeigerOS - firmware for the GMZ-06 Geiger counter
//
// Licensed under CC BY-NC-SA 4.0 (see LICENSE and LICENSING.md).
// Commercial use only with the author's written permission.
//
// Build (Arduino IDE / arduino-cli, ESP32 core 2.0.x):
//   Board:            ESP32 Dev Module
//   CPU frequency:    240 MHz (WiFi/BT)
//   Flash:            4 MB, QIO, 80 MHz
//   Partition scheme: Minimal SPIFFS (1.9MB APP with OTA/190KB SPIFFS)
//   Upload speed:     921600
// Libraries: TFT_eSPI (display settings come from build_opt.h in this folder),
//            PCF8563 (https://github.com/Bill2462/PCF8563-Arduino-Library)
//
// Task split: core 1 runs this loop (measurement, UI, BLE),
// core 0 runs Task1code() for the status LED and the alarm tone.
// Pulses from the tubes are counted in interrupts (Measure.cpp).

#include "Display.h"
#include "ESP32_BLE.h"
#include "ESP32_SD.h"
#include "Functions.h"
#include "Measure.h"
#include "Settings.h"

static const unsigned long MEASURE_INTERVAL_MS = 1000;
static const unsigned long DISPLAY_INTERVAL_MS = 500;

static unsigned long LastMeasurement;
static unsigned long LastDisplayUpdate;
static unsigned long LastTouch;

void setup() {
  HardwareInit();
}

void loop() {
  // Once per second: battery, count rate, dose, alarms, high voltage, SD card
  if (millis() - LastMeasurement >= MEASURE_INTERVAL_MS) {
    LastMeasurement = millis();

    CalculateBATVoltage();
    CalculateCPM();
    CalculateDose();
    SetFullDoseLevel();
    SetDoseLevel();
    SetMaxDoseRate();
    UpdateSDStat();
    UpdateCPMPotency();

    // A custom external tube uses its own voltage setting
    if ((GeigerTubeModel == 4) && !SelectIntExtTube) {
      SetHV(CustomHVLevel);
    } else {
      SetHV(HVLevel);
    }

    SerialLog();
  }

  // Backlight timeout
  bool backlightOff = (DTimeout != DISPLAY_TIMEOUT_OFF_MS) && (millis() - LastTouch >= DTimeout);
  SetDisplayBrightness(backlightOff ? 0 : DBright);

  // Every 500 ms (or on request): clock, screen and Bluetooth values
  if ((millis() - LastDisplayUpdate >= DISPLAY_INTERVAL_MS) || ForceUpdateDisplay) {
    LastDisplayUpdate = millis();

    ReadRTC();
    UpdateDisplay();
    BLELoop();

    ForceUpdateDisplay = false;
  }

  if (DisplayPressed()) {
    LastTouch = millis();
  }

  ReadTouchScreen();
}
