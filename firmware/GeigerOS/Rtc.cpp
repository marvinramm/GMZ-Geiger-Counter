// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Rtc.cpp - minimal driver for the PCF8563 real-time clock, written from the NXP data sheet
// (register map: section "Register organization"). Only the functions GeigerOS needs.

#include <Arduino.h>
#include <Wire.h>

#include "Pins.h"
#include "Rtc.h"

static const uint8_t REG_CONTROL_1 = 0x00;  // Followed by control/status 2 (0x01)
static const uint8_t REG_SECONDS = 0x02;    // Followed by minutes, hours, days, weekdays, months, years
static const uint8_t REG_CLKOUT = 0x0D;     // Followed by timer control (0x0E)

static const uint8_t CONTROL_1_STOP = 0x20;  // Stops the clock while the time is being set

static uint8_t ToBcd(uint8_t value) {
  return ((value / 10) << 4) | (value % 10);
}

static uint8_t FromBcd(uint8_t value) {
  return (value >> 4) * 10 + (value & 0x0F);
}

static bool WriteRegisters(uint8_t reg, const uint8_t *data, size_t length) {
  Wire.beginTransmission(RTC_ADDRESS);
  Wire.write(reg);
  Wire.write(data, length);
  return Wire.endTransmission() == 0;
}

bool RtcBegin() {
  Wire.begin();

  const uint8_t control[] = { 0x00, 0x00 };  // Clock running, alarm and timer interrupts off
  const uint8_t outputs[] = { 0x00, 0x00 };  // CLKOUT and timer off (saves current)
  return WriteRegisters(REG_CONTROL_1, control, sizeof(control))
         && WriteRegisters(REG_CLKOUT, outputs, sizeof(outputs));
}

bool RtcRead(RtcTime &t) {
  uint8_t raw[7];

  Wire.beginTransmission(RTC_ADDRESS);
  Wire.write(REG_SECONDS);
  if (Wire.endTransmission(false) != 0) {
    return false;
  }
  // All seven registers in one transfer: the RTC latches them, so the time can't roll over in between
  if (Wire.requestFrom((uint8_t)RTC_ADDRESS, (uint8_t)sizeof(raw)) != sizeof(raw)) {
    return false;
  }
  for (uint8_t &value : raw) {
    value = Wire.read();
  }

  // The unused upper bits are undefined and have to be masked (bit 7 of the seconds: low voltage flag)
  t.second = FromBcd(raw[0] & 0x7F);
  t.minute = FromBcd(raw[1] & 0x7F);
  t.hour = FromBcd(raw[2] & 0x3F);
  t.day = FromBcd(raw[3] & 0x3F);
  t.month = FromBcd(raw[5] & 0x1F);
  t.year = FromBcd(raw[6]);
  return true;
}

bool RtcWrite(const RtcTime &t) {
  const uint8_t stop = CONTROL_1_STOP;
  const uint8_t run = 0x00;
  const uint8_t raw[7] = {
    ToBcd(t.second), ToBcd(t.minute), ToBcd(t.hour), ToBcd(t.day),
    0, ToBcd(t.month), ToBcd(t.year)
  };

  if (!WriteRegisters(REG_CONTROL_1, &stop, 1)) {
    return false;
  }
  const bool written = WriteRegisters(REG_SECONDS, raw, sizeof(raw));
  return WriteRegisters(REG_CONTROL_1, &run, 1) && written;  // Restart the clock in any case
}
