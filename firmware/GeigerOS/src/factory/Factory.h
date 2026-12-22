// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Factory.h - test firmware for checking a device before it is sold. Built with GMZ_FACTORY_TEST=1.
//
// Tests every part of the hardware, stores the board revision and the result in the device, writes a
// report to the SD card and the USB port, and can then install GeigerOS from the SD card.

#pragma once

namespace factory {
void begin();
void loop();
}  // namespace factory
