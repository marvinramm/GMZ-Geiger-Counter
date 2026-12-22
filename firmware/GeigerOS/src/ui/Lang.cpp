// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "Lang.h"

const char *const LANGUAGE_NAMES[LANGUAGES] = { "English", "Deutsch", "Français", "Español", "Italiano", "Nederlands" };

static const char *const TEXTS[][LANGUAGES] = {
#define X(key, ...) { __VA_ARGS__ },
  GMZ_TEXTS(X)
#undef X
};

static uint8_t current = 0;

void setLanguage(uint8_t language) {
  current = language < LANGUAGES ? language : 0;
}

const char *T(S key) {
  return TEXTS[(uint16_t)key][current];
}
