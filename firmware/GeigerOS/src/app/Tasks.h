// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Tasks.h - how the work is split between the two cores.
//
//   Core 1   display and touch (Arduino loop), clicks and alarm (short, high priority), pulse interrupts
//   Core 0   measurement, SD card, commands and settings, Bluetooth, Wi-Fi, web server
//
// So the display stays smooth while an app and a browser are connected, and a slow SD card never
// delays the measurement.

#pragma once

#include <Arduino.h>

namespace tasks {
constexpr BaseType_t CORE_UI = 1;
constexpr BaseType_t CORE_WORK = 0;
constexpr UBaseType_t PRIO_FEEDBACK = 12;
constexpr UBaseType_t PRIO_MEASURE = 8;
constexpr UBaseType_t PRIO_IO = 3;

struct Load { uint8_t core0, core1; };  // %
Load load();  // since the last call
}  // namespace tasks
