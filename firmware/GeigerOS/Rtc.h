// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#ifndef RTC_H
#define RTC_H

#include <Arduino.h>

struct RtcTime {
  uint8_t second, minute, hour;  // 24 h format
  uint8_t day, month, year;      // year: 0 - 99
};

// Starts the I2C bus and puts the PCF8563 into normal clock mode. Returns false if no RTC answers.
extern bool RtcBegin();

// Reads date and time. Returns false (and leaves t unchanged) if the RTC does not answer.
extern bool RtcRead(RtcTime &t);

// Sets date and time. The weekday is not used by GeigerOS and is set to 0.
extern bool RtcWrite(const RtcTime &t);

#endif
