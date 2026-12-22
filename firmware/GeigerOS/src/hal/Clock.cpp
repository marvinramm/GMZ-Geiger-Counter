// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "Clock.h"

#include <Wire.h>
#include <sys/time.h>

#include "../core/Pins.h"

namespace rtc {

// Register map from the NXP data sheet, section "Register organization"
static constexpr uint8_t ADDRESS = 0x51;
static constexpr uint8_t REG_CONTROL_1 = 0x00;
static constexpr uint8_t REG_SECONDS = 0x02;
static constexpr uint8_t REG_CLKOUT = 0x0D;
static constexpr uint8_t STOP = 0x20;
static constexpr time_t YEAR_2024 = 1704067200;

static bool online;

static uint8_t bcd(uint8_t v) {
  return (v / 10) << 4 | v % 10;
}

static uint8_t dec(uint8_t v) {
  return (v >> 4) * 10 + (v & 0x0F);
}

static bool write(uint8_t reg, const uint8_t *data, size_t length) {
  Wire.beginTransmission(ADDRESS);
  Wire.write(reg);
  Wire.write(data, length);
  return Wire.endTransmission() == 0;
}

static void setSystem(time_t t) {
  timeval tv = { t, 0 };
  settimeofday(&tv, nullptr);
}

bool begin() {
  Wire.begin(pin::I2C_SDA, pin::I2C_SCL, 400000);
  const uint8_t zero[2] = { 0, 0 };  // clock running, alarms and clock output off (saves current)
  online = write(REG_CONTROL_1, zero, 2) && write(REG_CLKOUT, zero, 2);
  time_t t;
  if (online && readChip(t)) setSystem(t);
  return online;
}

bool present() {
  return online;
}

bool valid() {
  return time(nullptr) > YEAR_2024;
}

bool readChip(time_t &local) {
  uint8_t r[7];
  Wire.beginTransmission(ADDRESS);
  Wire.write(REG_SECONDS);
  if (Wire.endTransmission(false) != 0) return false;
  if (Wire.requestFrom(ADDRESS, (uint8_t)7) != 7) return false;
  for (uint8_t &v : r) v = Wire.read();

  // The unused upper bits are undefined. Bit 7 of the seconds is only set after a power loss.
  tm t = {};
  t.tm_sec = dec(r[0] & 0x7F);
  t.tm_min = dec(r[1] & 0x7F);
  t.tm_hour = dec(r[2] & 0x3F);
  t.tm_mday = dec(r[3] & 0x3F);
  t.tm_mon = dec(r[5] & 0x1F) - 1;
  t.tm_year = dec(r[6]) + 100;
  if (t.tm_sec > 59 || t.tm_min > 59 || t.tm_hour > 23 || t.tm_mday < 1 || t.tm_mday > 31 || t.tm_mon < 0 || t.tm_mon > 11) return false;
  local = toTime(t);
  return local > YEAR_2024;
}

bool set(time_t local) {
  if (local < YEAR_2024) return false;
  setSystem(local);
  if (!online) return false;

  tm t;
  gmtime_r(&local, &t);
  const uint8_t raw[7] = { bcd(t.tm_sec), bcd(t.tm_min), bcd(t.tm_hour), bcd(t.tm_mday), (uint8_t)t.tm_wday, bcd(t.tm_mon + 1), bcd(t.tm_year - 100) };
  const uint8_t stop = STOP, run = 0;
  bool ok = write(REG_CONTROL_1, &stop, 1) && write(REG_SECONDS, raw, 7);
  return write(REG_CONTROL_1, &run, 1) && ok;  // always restart the clock
}

tm now() {
  return toTm(time(nullptr));
}

time_t toTime(const tm &t) {
  // Days since 1970 of a date in the Gregorian calendar. The year starts in March here.
  int y = t.tm_year + 1900 - (t.tm_mon < 2);
  int m = (t.tm_mon + 10) % 12;
  int64_t days = 365LL * y + y / 4 - y / 100 + y / 400 + (153 * m + 2) / 5 + t.tm_mday - 1 - 719468;
  return days * 86400 + t.tm_hour * 3600 + t.tm_min * 60 + t.tm_sec;
}

tm toTm(time_t t) {
  tm r;
  gmtime_r(&t, &r);
  return r;
}

String format(const tm &t, const char *format) {
  String s;
  for (const char *p = format; *p; p++) {
    if (*p != '%' || !p[1]) {
      s += *p;
      continue;
    }
    int v = 0;
    switch (*++p) {
      case 'd': v = t.tm_mday; break;
      case 'm': v = t.tm_mon + 1; break;
      case 'y': v = t.tm_year % 100; break;
      case 'Y': s += t.tm_year + 1900; continue;
      case 'H': v = t.tm_hour; break;
      case 'I': v = (t.tm_hour + 11) % 12 + 1; break;
      case 'M': v = t.tm_min; break;
      case 'S': v = t.tm_sec; break;
      case 'p': s += t.tm_hour < 12 ? "AM" : "PM"; continue;
    }
    if (v < 10) s += '0';
    s += v;
  }
  return s;
}

}  // namespace rtc
