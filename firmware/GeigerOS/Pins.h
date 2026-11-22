// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/codemarv42
//
// GMZ-06 pin map (ESP32-D0WDQ6).
// The display pins are repeated in build_opt.h for TFT_eSPI - keep both in sync.

#ifndef PINS_H
#define PINS_H

// Status LED (active low)
#define STAT_LED_RED   17
#define STAT_LED_GREEN 2

// TFT display (ILI9488)
#define D_CS  27
#define D_RST 4
#define D_DC  16
#define D_BL  32  // Backlight PWM

// SPI bus (display, touch, SD)
#define SCK  18
#define MISO 19
#define MOSI 23

// Touch controller (XPT2046)
#define T_CS  25
#define T_IRQ 36  // Pen interrupt, active low

// Micro SD card
#define SD_CS  26
#define SD_INT 35  // Card detect, active low

// Counter tubes and high voltage
#define G_INT 15  // Pulse input, internal J305 tube
#define G_EXT 14  // Pulse input, external tube (BNC)
#define TIMER 5   // PWM to the TLC555 high-voltage generator

// Buzzer
#define BUZZER 13

// Power management
#define P_ON     33  // Power latch
#define VBAT     39  // Battery voltage (ADC)
#define BAT_STAT 34  // Charger status, active low while charging
#define EN_RST   12  // Lets the power button reset the MCU

// I2C
#define RTC_ADDRESS 0x51  // PCF8563

#endif
