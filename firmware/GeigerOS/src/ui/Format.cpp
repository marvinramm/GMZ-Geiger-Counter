// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "Format.h"

namespace format {

static uint8_t unitSystem;
static char decimalSign = '.';

void configure(uint8_t unit, uint8_t language) {
  unitSystem = unit;
  decimalSign = language == 0 ? '.' : ',';
}

static void print(char *to, size_t size, float v) {
  int digits = v < 1 ? 3 : v < 10 ? 2 : v < 100 ? 1 : 0;
  snprintf(to, size, "%.*f", digits, v);
  if (char *dot = strchr(to, '.')) *dot = decimalSign;
}

static Value scaled(float v, const char *const units[], int count) {
  Value r;
  int i = 0;
  while (i < count - 1 && v >= 999.5f) {
    v /= 1000;
    i++;
  }
  print(r.number, sizeof(r.number), v);
  r.unit = units[i];
  return r;
}

Value rate(float v) {
  static const char *const SIEVERT[] = { "µSv/h", "mSv/h", "Sv/h" };
  static const char *const REM[] = { "mRem/h", "Rem/h" };
  return unitSystem == 0 ? scaled(v, SIEVERT, 3) : scaled(v * 0.1f, REM, 2);
}

Value dose(float v) {
  static const char *const SIEVERT[] = { "µSv", "mSv", "Sv" };
  static const char *const REM[] = { "mRem", "Rem" };
  return unitSystem == 0 ? scaled(v, SIEVERT, 3) : scaled(v * 0.1f, REM, 2);
}

String withUnit(const Value &v) {
  return String(v.number) + " " + v.unit;
}

String number(float v, int digits) {
  String s(v, (unsigned int)digits);
  s.replace('.', decimalSign);
  return s;
}

String count(uint32_t v) {
  String s(v);
  for (int i = (int)s.length() - 3; i > 0; i -= 3) s = s.substring(0, i) + " " + s.substring(i);
  return s;
}

String duration(uint32_t s) {
  char b[16];
  if (s >= 3600) snprintf(b, sizeof(b), "%u:%02u:%02u", (unsigned)(s / 3600), (unsigned)(s / 60 % 60), (unsigned)(s % 60));
  else snprintf(b, sizeof(b), "%u:%02u", (unsigned)(s / 60), (unsigned)(s % 60));
  return b;
}

}  // namespace format
