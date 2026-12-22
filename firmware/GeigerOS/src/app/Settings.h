// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Settings.h - all persistent settings. The display, the app and the web interface change them
// through the same table of keys, so limits are only defined here.

#pragma once

#include <Arduino.h>
#include <ArduinoJson.h>

#include "../core/Tubes.h"
#include "../hal/Panel.h"

struct Settings {
  // General
  uint8_t language = 0;     // see Lang.h
  uint8_t unit = 0;         // 0 Sievert, 1 Rem
  bool time12 = false;
  uint8_t averaging = 0;    // see Averaging

  // Tubes
  uint8_t input = 0;        // see Input
  uint8_t tube = 0;         // external model
  uint16_t customDead = 500;
  uint16_t customVolts = 450;
  float customFactor = 0.04f;
  float calibrated[TUBE_COUNT] = {};  // factor from the tube calibration, 0 = data sheet value

  // Sound, light, alarms
  bool sound = true;
  bool led = true;
  uint16_t alarmRate = 30;  // uSv/h
  uint16_t alarmDose = 35;  // uSv

  // Display
  uint8_t brightness = 90;  // %
  uint8_t timeout = 10;     // minutes, 0 = never
  uint8_t accent = 0;
  bool flipped = false;
  uint8_t view = 0;         // ring, needle, CPM, dosimeter
  bool powerSave = false;

  // Connections
  bool ble = true;
  uint8_t wifi = 0;         // 0 off, 1 access point, 2 client
  String ssid, wifiPass;    // of the user's network
  String apPass;            // of the access point, random for every device
  String name;

  // Device
  bool setupDone = false;
  panel::TouchCalibration touch = {};
  uint8_t revision = 0;     // written by the factory test
  bool factoryTested = false;

  // Conversion factor and working point of the tube
  float factor(uint8_t forInput) const;
  uint16_t deadTime(uint8_t forInput) const;
  uint16_t volts(uint8_t forInput) const;
};

namespace settings {

void begin();  // loads, and takes over the settings of GeigerOS 1.x at the first start
Settings get();
uint32_t version();  // increases with every change

// Changes one setting by its key. False if the key doesn't exist or the value isn't allowed.
bool set(const char *key, JsonVariantConst value);
void toJson(JsonObject out);

// For changes that have no key. Saved like all others.
void update(void (*change)(Settings &, void *), void *arg);
template<typename F> void edit(F change) {
  update([](Settings &s, void *f) { (*(F *)f)(s); }, &change);
}

void saveIfNeeded(bool now = false);  // called by the I/O task; writes 2 s after the last change
void factoryReset(bool keepTouch);

}  // namespace settings
