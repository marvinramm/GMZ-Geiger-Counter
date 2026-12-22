// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Pulses.h - counts the pulses of both tubes in interrupts.

#pragma once

#include <Arduino.h>

namespace pulses {

void begin(TaskHandle_t notify);  // this task is notified for every pulse of the selected input

// Pulses that follow within the dead time are not counted
void configure(uint8_t selectedInput, uint16_t internalDeadUs, uint16_t externalDeadUs);

uint32_t count(uint8_t input);  // running count since the start, overflows after 4.3 billion

}  // namespace pulses
