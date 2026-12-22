// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "Settings.h"

#include <EEPROM.h>
#include <Preferences.h>

#include "../hal/Board.h"

float Settings::factor(uint8_t forInput) const {
  if (forInput == 0) return internalTube().factor;
  if (calibrated[tube] > 0) return calibrated[tube];
  return tube == TUBE_CUSTOM ? customFactor : externalTube(tube).factor;
}

uint16_t Settings::deadTime(uint8_t forInput) const {
  if (forInput == 0) return internalTube().deadTimeUs;
  return tube == TUBE_CUSTOM ? customDead : externalTube(tube).deadTimeUs;
}

uint16_t Settings::volts(uint8_t forInput) const {
  if (forInput == 0) return internalTube().volts;
  return tube == TUBE_CUSTOM ? customVolts : externalTube(tube).volts;
}

namespace settings {

static Settings current;
static SemaphoreHandle_t mutex;
static volatile uint32_t changes = 1;
static uint32_t savedVersion = 1;
static volatile uint32_t changedAt;

struct Lock {
  Lock() { xSemaphoreTake(mutex, portMAX_DELAY); }
  ~Lock() { xSemaphoreGive(mutex); }
};

enum class Type : uint8_t { Bool, U8, U16, Float, Text };

struct Key {
  const char *name;  // at most 15 characters, also used in the flash
  Type type;
  size_t offset;
  float min, max;    // for texts: length
};

#define FIELD(name, type, member, min, max) { name, type, offsetof(Settings, member), min, max }
#pragma GCC diagnostic push
#pragma GCC diagnostic ignored "-Winvalid-offsetof"
static const Key KEYS[] = {
  FIELD("lang", Type::U8, language, 0, 5),
  FIELD("unit", Type::U8, unit, 0, 1),
  FIELD("time12", Type::Bool, time12, 0, 1),
  FIELD("avg", Type::U8, averaging, 0, 3),
  FIELD("input", Type::U8, input, 0, 1),
  FIELD("tube", Type::U8, tube, 0, TUBE_COUNT - 1),
  FIELD("cDead", Type::U16, customDead, 10, 5000),
  FIELD("cVolts", Type::U16, customVolts, 250, 450),
  FIELD("cFactor", Type::Float, customFactor, 0.00005f, 0.5f),
  FIELD("sound", Type::Bool, sound, 0, 1),
  FIELD("led", Type::Bool, led, 0, 1),
  FIELD("alarmRate", Type::U16, alarmRate, 1, 1000),
  FIELD("alarmDose", Type::U16, alarmDose, 1, 10000),
  FIELD("bright", Type::U8, brightness, 5, 100),
  FIELD("timeout", Type::U8, timeout, 0, 60),
  FIELD("accent", Type::U8, accent, 0, 7),
  FIELD("flip", Type::Bool, flipped, 0, 1),
  FIELD("view", Type::U8, view, 0, 3),
  FIELD("save", Type::Bool, powerSave, 0, 1),
  FIELD("ble", Type::Bool, ble, 0, 1),
  FIELD("name", Type::Text, name, 1, 20),
};
#pragma GCC diagnostic pop

static void *fieldOf(Settings &s, const Key &k) {
  return (uint8_t *)&s + k.offset;
}

static bool assign(Settings &s, const Key &k, JsonVariantConst v) {
  void *f = fieldOf(s, k);
  if (k.type == Type::Text) {
    if (!v.is<const char *>()) return false;
    String text = v.as<String>();
    text.trim();
    if (text.length() < k.min || text.length() > k.max) return false;
    for (char c : text) {
      if ((uint8_t)c < 0x20 || c == '"' || c == '\\') return false;
    }
    *(String *)f = text;
    return true;
  }
  if (k.type == Type::Bool) {
    if (!v.is<bool>()) return false;
    *(bool *)f = v.as<bool>();
    return true;
  }
  if (!v.is<float>()) return false;
  float n = v.as<float>();
  if (!(n >= k.min && n <= k.max)) return false;  // also rejects NaN
  if (k.type == Type::U8) *(uint8_t *)f = n;
  if (k.type == Type::U16) *(uint16_t *)f = n;
  if (k.type == Type::Float) *(float *)f = n;
  return true;
}

static void changed() {
  changedAt = millis();
  changes = changes + 1;
}

static String randomPassword() {
  static const char SET[] = "abcdefghjkmnpqrstuvwxyz23456789";  // without characters that look alike
  String p;
  for (int i = 0; i < 10; i++) p += SET[esp_random() % (sizeof(SET) - 1)];
  return p;
}


// --- Flash -------------------------------------------------------------------

static bool load(Settings &s) {
  Preferences p;
  if (!p.begin("gmz", true)) return false;
  for (const Key &k : KEYS) {
    if (!p.isKey(k.name)) continue;
    void *f = fieldOf(s, k);
    JsonDocument d;
    switch (k.type) {
      case Type::Bool: d.set(p.getBool(k.name)); break;
      case Type::U8: d.set(p.getUChar(k.name)); break;
      case Type::U16: d.set(p.getUShort(k.name)); break;
      case Type::Float: d.set(p.getFloat(k.name)); break;
      case Type::Text: *(String *)f = p.getString(k.name); continue;
    }
    assign(s, k, d.as<JsonVariantConst>());  // the limits also protect against damaged values
  }
  p.getBytes("calib", s.calibrated, sizeof(s.calibrated));
  for (float &c : s.calibrated) {
    if (!(c > 0 && c < 1)) c = 0;
  }
  p.getBytes("touch", &s.touch, sizeof(s.touch));
  s.wifi = min<uint8_t>(p.getUChar("wifi"), 2);
  s.ssid = p.getString("ssid");
  s.wifiPass = p.getString("pass");
  s.apPass = p.getString("apPass");
  s.setupDone = p.getBool("setup");
  s.revision = p.getUChar("rev");
  s.factoryTested = p.getBool("tested");
  p.end();
  return true;
}

static void store(Settings &s) {
  Preferences p;
  if (!p.begin("gmz", false)) return;
  // Preferences doesn't write a value that is already stored, so the flash isn't worn out
  for (const Key &k : KEYS) {
    void *f = fieldOf(s, k);
    switch (k.type) {
      case Type::Bool: p.putBool(k.name, *(bool *)f); break;
      case Type::U8: p.putUChar(k.name, *(uint8_t *)f); break;
      case Type::U16: p.putUShort(k.name, *(uint16_t *)f); break;
      case Type::Float: p.putFloat(k.name, *(float *)f); break;
      case Type::Text: p.putString(k.name, *(String *)f); break;
    }
  }
  p.putBytes("calib", s.calibrated, sizeof(s.calibrated));
  p.putBytes("touch", &s.touch, sizeof(s.touch));
  p.putUChar("wifi", s.wifi);
  p.putString("ssid", s.ssid);
  p.putString("pass", s.wifiPass);
  p.putString("apPass", s.apPass);
  p.putBool("setup", s.setupDone);
  p.putUChar("rev", s.revision);
  p.putBool("tested", s.factoryTested);
  p.end();
}

// GeigerOS 1.x stored 24 bytes in the emulated EEPROM, 16 bit values with the high byte first
static void importVersion1(Settings &s) {
  if (!EEPROM.begin(24)) return;
  auto pair = [](int a) -> uint16_t { return EEPROM.read(a) << 8 | EEPROM.read(a + 1); };
  panel::TouchCalibration touch;
  for (int i = 0; i < 5; i++) touch.v[i] = pair(2 * i);
  if (touch.valid() && EEPROM.read(10) <= 1) {
    s.touch = touch;
    s.language = EEPROM.read(10) == 0 ? 1 : 0;  // 1.x: 0 German, 1 English
    s.time12 = EEPROM.read(11) == 1;
    uint8_t minutes = EEPROM.read(12);
    s.timeout = minutes > 60 ? 0 : minutes;
    if (EEPROM.read(13) < TUBE_COUNT) s.tube = EEPROM.read(13);
    s.unit = EEPROM.read(14) == 1;
    if (EEPROM.read(15) < HV_STEPS) s.customVolts = HV_VOLTS[EEPROM.read(15)];
    s.alarmDose = constrain(EEPROM.read(16), 1, 90);
    s.alarmRate = constrain(EEPROM.read(17), 1, 90);
    uint16_t background = pair(18);
    if (background > 0 && background < 1000) s.customFactor = constrain(1.2f / background, 0.00005f, 0.5f);
    Serial.println("Settings of GeigerOS 1.x taken over");
  }
  EEPROM.end();
}

// --- Public ------------------------------------------------------------------

void begin() {
  mutex = xSemaphoreCreateMutex();
  if (!load(current)) importVersion1(current);
  if (current.name.isEmpty()) current.name = board::deviceName();
  if (current.apPass.length() < 8) current.apPass = randomPassword();
  store(current);
}

Settings get() {
  Lock lock;
  return current;
}

uint32_t version() {
  return changes;
}

bool set(const char *key, JsonVariantConst value) {
  Lock lock;
  for (const Key &k : KEYS) {
    if (strcmp(k.name, key)) continue;
    if (!assign(current, k, value)) return false;
    changed();
    return true;
  }
  // The factor of the selected external tube: a number or null for the data sheet value
  if (!strcmp(key, "factor")) {
    float f = value.isNull() ? 0 : value.as<float>();
    if (!(f == 0 || (f >= 0.00005f && f <= 0.5f))) return false;
    current.calibrated[current.tube] = f;
    changed();
    return true;
  }
  return false;
}

void toJson(JsonObject out) {
  Lock lock;
  for (const Key &k : KEYS) {
    void *f = fieldOf(current, k);
    switch (k.type) {
      case Type::Bool: out[k.name] = *(bool *)f; break;
      case Type::U8: out[k.name] = *(uint8_t *)f; break;
      case Type::U16: out[k.name] = *(uint16_t *)f; break;
      case Type::Float: out[k.name] = *(float *)f; break;
      case Type::Text: out[k.name] = *(String *)f; break;
    }
  }
  out["factor"] = current.factor(1);
  out["calibrated"] = current.calibrated[current.tube] > 0;
  out["wifi"] = current.wifi;
  out["ssid"] = current.ssid;
}

void update(void (*change)(Settings &, void *), void *arg) {
  Lock lock;
  change(current, arg);
  changed();
}

void saveIfNeeded(bool now) {
  uint32_t v = changes;
  if (v == savedVersion || (!now && millis() - changedAt < 2000)) return;
  Settings copy = get();
  store(copy);
  savedVersion = v;
}

void factoryReset(bool keepTouch) {
  Lock lock;
  Settings fresh;
  if (keepTouch) fresh.touch = current.touch;
  fresh.revision = current.revision;
  fresh.factoryTested = current.factoryTested;
  fresh.name = board::deviceName();
  fresh.apPass = randomPassword();
  current = fresh;
  changed();
}

}  // namespace settings
