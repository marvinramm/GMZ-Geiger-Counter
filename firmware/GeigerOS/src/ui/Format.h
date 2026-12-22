// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Format.h - turns values into text, in the unit and language of the user.

#pragma once

#include <Arduino.h>

struct Value {
  char number[12];
  const char *unit;
};

namespace format {

void configure(uint8_t unit, uint8_t language);  // unit: 0 Sievert, 1 Rem
Value rate(float microSievertPerHour);
Value dose(float microSievert);
String withUnit(const Value &v);
String number(float v, int digits);  // with the decimal sign of the language
String count(uint32_t v);            // with thousands separators
String duration(uint32_t seconds);   // 1:23:45

}  // namespace format
