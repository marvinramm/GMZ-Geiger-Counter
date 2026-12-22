// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "Panel.h"

#include <SPI.h>

#include "../core/Pins.h"

// Display pins, only used here
static constexpr uint8_t PIN_SCK = 18, PIN_MISO = 19, PIN_MOSI = 23;
static constexpr uint8_t PIN_CS = 27, PIN_DC = 16, PIN_RESET = 4, PIN_TOUCH_CS = 25;

namespace panel {

static const SPISettings WRITE(40000000, MSBFIRST, SPI_MODE0);
static const SPISettings READ(8000000, MSBFIRST, SPI_MODE0);
static const SPISettings TOUCH(2500000, MSBFIRST, SPI_MODE0);

static constexpr uint16_t PRESSURE_MIN = 350;

static bool flipped;
static int scrollTop = 0, scrollHeight = HEIGHT, scrollOffset = 0;
static TouchCalibration calibration = { { 300, 3500, 300, 3500, 2 } };

static void command(uint8_t c, const uint8_t *data = nullptr, size_t n = 0) {
  digitalWrite(PIN_DC, LOW);
  SPI.write(c);
  digitalWrite(PIN_DC, HIGH);
  if (n) SPI.writeBytes(data, n);
}

static void select() {
  SPI.beginTransaction(WRITE);
  digitalWrite(PIN_CS, LOW);
}

static void release() {
  digitalWrite(PIN_CS, HIGH);
  SPI.endTransaction();
}

static void window(int x, int y, int w, int h) {
  int x2 = x + w - 1, y2 = y + h - 1;
  const uint8_t col[4] = { (uint8_t)(x >> 8), (uint8_t)x, (uint8_t)(x2 >> 8), (uint8_t)x2 };
  const uint8_t row[4] = { (uint8_t)(y >> 8), (uint8_t)y, (uint8_t)(y2 >> 8), (uint8_t)y2 };
  command(0x2A, col, 4);
  command(0x2B, row, 4);
  command(0x2C);
}

void begin() {
  for (uint8_t p : { PIN_CS, PIN_TOUCH_CS, pin::SD_SELECT }) {
    pinMode(p, OUTPUT);
    digitalWrite(p, HIGH);
  }
  pinMode(PIN_DC, OUTPUT);
  pinMode(PIN_RESET, OUTPUT);
  SPI.begin(PIN_SCK, PIN_MISO, PIN_MOSI, -1);

  digitalWrite(PIN_RESET, HIGH);
  delay(5);
  digitalWrite(PIN_RESET, LOW);
  delay(20);
  digitalWrite(PIN_RESET, HIGH);
  delay(150);

  // Command, number of parameters, parameters - see the ILI9488 data sheet
  static const uint8_t INIT[] = {
    0xE0, 15, 0x00, 0x03, 0x09, 0x08, 0x16, 0x0A, 0x3F, 0x78, 0x4C, 0x09, 0x0A, 0x08, 0x16, 0x1A, 0x0F,  // gamma +
    0xE1, 15, 0x00, 0x16, 0x19, 0x03, 0x0F, 0x05, 0x32, 0x45, 0x46, 0x04, 0x0E, 0x0D, 0x35, 0x37, 0x0F,  // gamma -
    0xC0, 2, 0x17, 0x15,                    // power control 1
    0xC1, 1, 0x41,                          // power control 2
    0xC5, 3, 0x00, 0x12, 0x80,              // VCOM
    0x3A, 1, 0x66,                          // 18 bit colour, the only format over SPI
    0xB0, 1, 0x00,                          // interface mode
    0xB1, 1, 0xA0,                          // 60 Hz
    0xB4, 1, 0x02,                          // 2-dot inversion
    0xB6, 3, 0x02, 0x02, 0x3B,              // display function
    0xB7, 1, 0xC6,                          // entry mode
    0xF7, 4, 0xA9, 0x51, 0x2C, 0x82,        // adjust control 3
  };
  select();
  for (size_t i = 0; i < sizeof(INIT); i += 2 + INIT[i + 1]) command(INIT[i], INIT + i + 2, INIT[i + 1]);
  release();
  setFlipped(false);
  setScrollArea(0, HEIGHT);
  select();
  command(0x11);  // sleep out
  release();
  delay(120);
  fill(0);
  select();
  command(0x29);  // display on
  release();
}

void setFlipped(bool on) {
  flipped = on;
  const uint8_t order = on ? 0x88 : 0x48;
  select();
  command(0x36, &order, 1);
  release();
}

void sleep(bool on) {
  select();
  command(on ? 0x28 : 0x11);
  if (on) command(0x10);
  release();
  delay(on ? 5 : 120);
  if (!on) {
    select();
    command(0x29);
    release();
  }
}

void setScrollArea(int top, int height) {
  scrollTop = top;
  scrollHeight = height;
  // The controller counts from its first line, which is the last one on a flipped screen
  int above = flipped ? HEIGHT - top - height : top;
  int below = HEIGHT - above - height;
  const uint8_t area[6] = { (uint8_t)(above >> 8), (uint8_t)above, (uint8_t)(height >> 8), (uint8_t)height, (uint8_t)(below >> 8), (uint8_t)below };
  select();
  command(0x33, area, 6);
  release();
  setScroll(0);
}

void setScroll(int offset) {
  scrollOffset = offset;
  int start = flipped ? HEIGHT - scrollTop - scrollHeight + (scrollHeight - offset) % scrollHeight : scrollTop + offset;
  const uint8_t line[2] = { (uint8_t)(start >> 8), (uint8_t)start };
  select();
  command(0x37, line, 2);
  release();
}

void blank(bool on) {
  select();
  command(on ? 0x22 : 0x13);
  release();
  if (!on) setScrollArea(scrollTop, scrollHeight);  // command 0x13 also ends the scroll mode
}

static int memoryRow(int y) {
  return y < scrollTop || y >= scrollTop + scrollHeight ? y : scrollTop + (y - scrollTop + scrollOffset) % scrollHeight;
}

static void drawRows(int x, int y, int w, int h, const uint16_t *pixels);

void draw(int x, int y, int w, int h, const uint16_t *pixels) {
  while (h > 0) {
    int row = memoryRow(y), n = h;
    if (y < scrollTop) n = min(h, scrollTop - y);
    else if (y < scrollTop + scrollHeight) n = min(h, min(scrollTop + scrollHeight - row, scrollTop + scrollHeight - y));
    drawRows(x, row, w, n, pixels);
    pixels += n * w;
    y += n;
    h -= n;
  }
}

static void drawRows(int x, int y, int w, int h, const uint16_t *pixels) {
  static uint32_t line[320 * 3];  // 4 rows
  select();
  window(x, y, w, h);
  for (uint32_t left = w * h; left;) {
    uint32_t n = min<uint32_t>(left, sizeof(line) / 3);
    // Four pixels at once, 24 bits each: red, green, blue
    auto wide = [](uint32_t v) { return (v >> 8 & 0xF8) | (v << 5 & 0xFC00) | (v << 19 & 0xF80000); };
    uint32_t *o = line;
    for (uint32_t i = 0; i < n; i += 4, pixels += 4, o += 3) {
      uint32_t a = wide(pixels[0]), b = i + 1 < n ? wide(pixels[1]) : 0, c = i + 2 < n ? wide(pixels[2]) : 0, d = i + 3 < n ? wide(pixels[3]) : 0;
      o[0] = a | b << 24;
      o[1] = b >> 8 | c << 16;
      o[2] = c >> 16 | d << 8;
    }
    pixels -= (4 - n % 4) % 4;
    SPI.writeBytes((const uint8_t *)line, n * 3);
    left -= n;
  }
  release();
}

void fill(uint16_t color) {
  uint16_t row[WIDTH];
  for (uint16_t &p : row) p = color;
  for (int y = 0; y < HEIGHT; y++) draw(0, y, WIDTH, 1, row);
}

bool readId(uint32_t &id) {
  // 0xD3: read ID4, a dummy byte followed by 00 94 88
  SPI.beginTransaction(READ);
  digitalWrite(PIN_CS, LOW);
  digitalWrite(PIN_DC, LOW);
  SPI.transfer(0xD3);
  digitalWrite(PIN_DC, HIGH);
  id = 0;
  for (int i = 0; i < 4; i++) id = id << 8 | SPI.transfer(0);
  digitalWrite(PIN_CS, HIGH);
  SPI.endTransaction();
  return (id & 0xFFFF) == 0x9488;
}

// --- Touch -----------------------------------------------------------------

bool touched() {
  return digitalRead(pin::TOUCH_IRQ) == LOW;
}

static uint16_t sample(uint8_t control) {
  SPI.transfer(control);
  return SPI.transfer16(0) >> 3;
}

bool readRaw(uint16_t &x, uint16_t &y) {
  if (!touched()) return false;
  uint16_t xs[5], ys[5];
  SPI.beginTransaction(TOUCH);
  digitalWrite(PIN_TOUCH_CS, LOW);
  sample(0xB1);
  int32_t z = 4095 + sample(0xB1) - sample(0xC1);
  sample(0xD1);  // the first conversion after switching the axis is inaccurate
  for (int i = 0; i < 5; i++) {
    xs[i] = sample(0xD1);
    ys[i] = sample(0x91);
  }
  sample(0x90);  // power down, enables the interrupt line again
  digitalWrite(PIN_TOUCH_CS, HIGH);
  SPI.endTransaction();
  if (z < PRESSURE_MIN || !touched()) return false;

  // Median, so single outliers have no effect
  auto median = [](uint16_t *v) {
    for (int i = 1; i < 5; i++) {
      for (int k = i; k > 0 && v[k - 1] > v[k]; k--) std::swap(v[k - 1], v[k]);
    }
    return v[4] - v[0] < 300 ? v[2] : (uint16_t)0;
  };
  x = median(xs);
  y = median(ys);
  return x && y;
}

bool readTouch(int &x, int &y) {
  uint16_t rx, ry;
  if (!readRaw(rx, ry)) return false;
  const uint16_t *c = calibration.v;
  if (c[4] & 1) std::swap(rx, ry);
  x = ((int)rx - c[0]) * WIDTH / c[1];
  y = ((int)ry - c[2]) * HEIGHT / c[3];
  if (c[4] & 2) x = WIDTH - 1 - x;
  if (c[4] & 4) y = HEIGHT - 1 - y;
  if (flipped) {
    x = WIDTH - 1 - x;
    y = HEIGHT - 1 - y;
  }
  x = constrain(x, 0, WIDTH - 1);
  y = constrain(y, 0, HEIGHT - 1);
  return true;
}

void setCalibration(const TouchCalibration &c) {
  if (c.valid()) calibration = c;
}

TouchCalibration solve(const uint16_t raw[4][2], int inset) {
  TouchCalibration c = {};
  // From the top left to the bottom left corner only y changes. If raw x changes more, the axes are swapped.
  bool swap = abs(raw[0][0] - raw[1][0]) > abs(raw[0][1] - raw[1][1]);
  int ix = swap ? 1 : 0, iy = swap ? 0 : 1;
  float left = (raw[0][ix] + raw[1][ix]) / 2.0f, right = (raw[2][ix] + raw[3][ix]) / 2.0f;
  float top = (raw[0][iy] + raw[2][iy]) / 2.0f, bottom = (raw[1][iy] + raw[3][iy]) / 2.0f;

  auto axis = [&](float a, float b, int size, uint16_t &offset, uint16_t &range) {
    float perPixel = (b - a) / (size - 2 * inset);
    float first = a - perPixel * inset, last = b + perPixel * inset;
    bool mirrored = first > last;
    if (mirrored) std::swap(first, last);
    offset = constrain(first, 1.0f, 4095.0f);
    range = constrain(last - first, 1.0f, 4095.0f);
    return mirrored;
  };
  bool mx = axis(left, right, WIDTH, c.v[0], c.v[1]);
  bool my = axis(top, bottom, HEIGHT, c.v[2], c.v[3]);
  c.v[4] = (swap ? 1 : 0) | (mx ? 2 : 0) | (my ? 4 : 0);
  return c;
}

}  // namespace panel
