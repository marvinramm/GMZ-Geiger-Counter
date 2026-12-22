// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Panel.h - ILI9488 display (320 x 480, SPI, 18 bit colour) and XPT2046 touch controller.
// Both share the SPI bus with the SD card.

#pragma once

#include <Arduino.h>

namespace panel {

static constexpr int WIDTH = 320;
static constexpr int HEIGHT = 480;

// Same format as in GeigerOS 1.x: x offset, x range, y offset, y range, flags (1 swap, 2 mirror x, 4 mirror y)
struct TouchCalibration {
  uint16_t v[5];
  bool valid() const { return v[1] > 500 && v[1] < 4096 && v[3] > 500 && v[3] < 4096 && v[4] < 8; }
};

void begin();
void setFlipped(bool flipped);  // turned by 180 degrees
void sleep(bool on);

// Vertical scrolling by the display controller: the rows from top to top + height - 1 are shown shifted
// by offset. draw() takes that into account, so its coordinates always are those on the screen.
void setScrollArea(int top, int height);
void setScroll(int offset);
void blank(bool on);  // black, without changing the picture memory

// Writes RGB565 pixels (CPU byte order) into a window
void draw(int x, int y, int w, int h, const uint16_t *pixels);
void fill(uint16_t color);

// Reads back the controller status, false if no display answers
bool readId(uint32_t &id);

bool touched();                              // from the interrupt line, very fast
bool readRaw(uint16_t &x, uint16_t &y);      // filtered raw values
bool readTouch(int &x, int &y);              // screen coordinates
void setCalibration(const TouchCalibration &c);

// raw: values at the corners top left, bottom left, top right, bottom right, inset by "inset" pixels
TouchCalibration solve(const uint16_t raw[4][2], int inset);

}  // namespace panel
