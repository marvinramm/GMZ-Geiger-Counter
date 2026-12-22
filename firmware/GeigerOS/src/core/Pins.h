// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// GMZ-06 pin map (ESP32-D0WDQ6), schematic rev. 2.
// The pins of the display and the SPI bus are in hal/Panel.cpp.

#pragma once

#include <stdint.h>

namespace pin {
constexpr uint8_t LED_RED = 17;      // active low
constexpr uint8_t LED_GREEN = 2;     // active low
constexpr uint8_t BACKLIGHT = 32;    // PWM
constexpr uint8_t TOUCH_IRQ = 36;    // active low
constexpr uint8_t SD_SELECT = 26;
constexpr uint8_t SD_DETECT = 35;    // active low
constexpr uint8_t TUBE_INT = 15;     // pulses of the internal tube, falling edge
constexpr uint8_t TUBE_EXT = 14;     // pulses of the external tube (BNC), falling edge
constexpr uint8_t HV_CONTROL = 5;    // PWM to the TLC555 control input
constexpr uint8_t BUZZER = 13;
constexpr uint8_t POWER_HOLD = 33;   // keeps the supply on
constexpr uint8_t BATTERY = 39;      // ADC, divider 33k / 100k
constexpr uint8_t CHARGING = 34;     // active low
constexpr uint8_t BUTTON_RESET = 12; // high: the power button resets the ESP32
constexpr uint8_t I2C_SDA = 21;
constexpr uint8_t I2C_SCL = 22;
}  // namespace pin
