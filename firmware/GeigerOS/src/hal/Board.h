// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Board.h - power latch, status LED, buzzer, battery and high voltage of the GMZ-06.

#pragma once

#include <Arduino.h>

namespace board {

void begin();  // pins, power latch, high voltage at the lowest step

// Power
void powerOff();                      // releases the power latch, never returns
void standby();                       // deep sleep until the display is touched, never returns
void restart();
void enableResetButton(bool enable);  // the power button resets the ESP32
bool charging();
float batteryVolts();                 // averaged
uint16_t batteryRaw();                // ADC value, for the factory test
uint8_t batteryPercent(float volts);

// Tube voltage, one of HV_VOLTS. Other values select the next lower step.
void setHighVoltage(uint16_t volts);
uint16_t highVoltage();

// Status LED (the blue part belongs to the charger)
void led(bool red, bool green);

// Buzzer. tone(0) stops the tone.
void click();
void tone(uint16_t frequency);

void backlight(uint8_t percent);

uint32_t serialNumber();  // of the ESP32 core, derived from its factory MAC address
String deviceName();      // GMZ-<serial number>: Bluetooth, Wi-Fi network and default name

}  // namespace board
