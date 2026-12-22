// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "Tubes.h"

static const Tube INTERNAL = { "J305 80 mm", 200, 0.005644f, 450 };

static const Tube EXTERNAL[TUBE_COUNT] = {
  { "SBM-20", 1430, 0.005732f, 400 },
  { "SBM-19 / STS-6", 1650, 0.00177f, 400 },
  { "15 mm (type B)", 200, 0.007746f, 450 },
  { "Ludlum 44-9", 200, 0.0004f, 450 },
  { "Custom", 500, 0.04f, 450 },
};

const Tube &internalTube() {
  return INTERNAL;
}

const Tube &externalTube(uint8_t model) {
  return EXTERNAL[model < TUBE_COUNT ? model : 0];
}
