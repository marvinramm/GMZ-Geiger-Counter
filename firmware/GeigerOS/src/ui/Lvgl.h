// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Lvgl.h - connects LVGL with the display and the touch controller.

#pragma once

#include <Arduino.h>

namespace gfx {

void begin();
void loop();                       // draws what has changed, called in the Arduino loop
void setFlipped(bool flipped);
bool fingerMoved();  // during the current or last touch
void setCompact(bool on);  // smaller buffers while Wi-Fi needs the memory; waits until it is done

// Lets the display controller move the picture when this object is scrolled, so only the rows that become
// visible have to be drawn. The object must be as wide as the screen. nullptr: nothing is scrolled.
void setScrollArea(struct _lv_obj_t *object);

// Development tools over USB (see Remote.cpp)
void inject(int x, int y, uint32_t ms);        // simulates a touch
void capture(void (*sink)(int x, int y, int w, int h, const uint16_t *pixels));

void injectSwipe(int fromY, int toY, uint32_t ms);
void trace(void (*area)(int, int, int, int, const uint16_t *), void (*scroll)(int top, int height, int offset));
uint32_t pictures();  // number of updates of the display since the start
uint32_t idleTime();               // ms since the last touch
void swallowTouch();               // ignores the current touch until it is released

}  // namespace gfx
