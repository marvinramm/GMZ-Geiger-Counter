// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Io.h - one task for everything that may take a while: SD card, commands from the app and the
// web interface, saving settings. Jobs run one after the other, so they never disturb each other.

#pragma once

#include <Arduino.h>
#include <functional>

namespace io {

void begin();
// Runs a job in the I/O task. False if the queue is full.
bool post(std::function<void()> job);

}  // namespace io
