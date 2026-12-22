// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Clock.h - PCF8563 real-time clock (I2C) and system time. All times are local time.

#pragma once

#include <Arduino.h>
#include <time.h>

namespace rtc {

bool begin();                 // starts the clock and sets the system time from it
bool present();
bool valid();                 // false until the time has been set
bool set(time_t local);
bool readChip(time_t &local); // directly from the clock chip, for the factory test
tm now();

// Replacements for mktime() and strftime(): those of the C library occupy 4.5 KB of the scarce IRAM.
time_t toTime(const tm &t);
tm toTm(time_t t);
String format(const tm &t, const char *format);  // %d %m %y %Y %H %M %S %I %p


}  // namespace rtc
