// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Tubes.h - parameters of the counter tubes.

#pragma once

#include <stdint.h>

enum class Input : uint8_t { Internal = 0, External = 1 };

struct Tube {
  const char *name;
  uint16_t deadTimeUs;  // pulses that follow within this time are not counted
  float factor;         // (uSv/h) per CPM
  uint16_t volts;       // working voltage
};

constexpr uint8_t TUBE_CUSTOM = 4;  // index of the user-defined external tube
constexpr uint8_t TUBE_COUNT = 5;

// Tube voltages the high-voltage generator can produce
constexpr uint16_t HV_VOLTS[] = { 250, 300, 350, 400, 450 };
constexpr uint8_t HV_STEPS = sizeof(HV_VOLTS) / sizeof(HV_VOLTS[0]);

const Tube &internalTube();
const Tube &externalTube(uint8_t model);  // TUBE_CUSTOM has placeholder values, see Settings
