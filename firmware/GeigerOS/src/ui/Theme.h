// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Theme.h - colours, shared styles and building blocks of all pages.

#pragma once

#include <Arduino.h>
#include <functional>
#include <lvgl.h>

#include "../app/Device.h"
#include "Fonts.h"
#include "Lang.h"

namespace theme {

constexpr int WIDTH = 320, HEIGHT = 480;
constexpr int STATUS_HEIGHT = 32;
constexpr int TABS_HEIGHT = 62;
constexpr int PAGE_HEIGHT = HEIGHT - STATUS_HEIGHT - TABS_HEIGHT;
constexpr int MARGIN = 12;

inline lv_color_t rgb(uint32_t c) { return lv_color_hex(c); }
constexpr uint32_t BACKGROUND = 0x08080F;
constexpr uint32_t SURFACE = 0x16161F;
constexpr uint32_t RAISED = 0x22222F;
constexpr uint32_t LINE = 0x30303F;
constexpr uint32_t TEXT = 0xF4F4FA;
constexpr uint32_t MUTED = 0xA0A0B8;
constexpr uint32_t GOOD = 0x34D399;
constexpr uint32_t WARN = 0xFBBF24;
constexpr uint32_t BAD = 0xF8485E;

void begin();
void setAccent(uint8_t index);
lv_color_t accent();
lv_color_t accentLight();
lv_color_t accentColor(uint8_t index);
lv_color_t levelColor(Level l);
S levelName(Level l);

using Action = std::function<void()>;

// Calls the function on every tap. It is deleted together with the object.
void onTap(lv_obj_t *o, Action action);
void onHold(lv_obj_t *o, Action action);
void onValue(lv_obj_t *o, Action action);
void onEvent(lv_obj_t *o, lv_event_code_t code, Action action);

lv_obj_t *box(lv_obj_t *parent);                            // invisible container without padding
lv_obj_t *row(lv_obj_t *parent, int gap = 8);
lv_obj_t *column(lv_obj_t *parent, int gap = 8);
lv_obj_t *card(lv_obj_t *parent);                           // rounded surface, full width, column layout
lv_obj_t *label(lv_obj_t *parent, const char *text, const lv_font_t *font = &font_text, uint32_t color = TEXT);
lv_obj_t *icon(lv_obj_t *parent, const char *symbol, const lv_font_t *font = &icons_24);
lv_obj_t *heading(lv_obj_t *parent, const char *text);  // large, over several lines if necessary
lv_obj_t *paragraph(lv_obj_t *parent, const char *text, uint32_t color = MUTED);  // wraps

enum class Kind : uint8_t { Primary, Plain, Danger };
lv_obj_t *button(lv_obj_t *parent, const char *symbol, const char *text, Kind kind, Action action);

// Rows of settings, to be placed in a card
lv_obj_t *linkRow(lv_obj_t *parent, const char *symbol, const char *title, const char *value, Action action);  // returns the value label
lv_obj_t *valueRow(lv_obj_t *parent, const char *title, const char *value);  // returns the value label
lv_obj_t *switchRow(lv_obj_t *parent, const char *symbol, const char *title, bool on, std::function<void(bool)> change);
lv_obj_t *sliderRow(lv_obj_t *parent, const char *title, int min, int max, int value, std::function<String(int)> text, std::function<void(int, bool done)> change);
lv_obj_t *stepRow(lv_obj_t *parent, const char *title, String value, std::function<String(int direction)> step);
lv_obj_t *segments(lv_obj_t *parent, std::initializer_list<const char *> names, int selected, std::function<void(int)> change);

// Changes a text only if it is different, so nothing is drawn unnecessarily
void setText(lv_obj_t *label, const char *text);
inline void setText(lv_obj_t *l, const String &text) { setText(l, text.c_str()); }
void setColor(lv_obj_t *label, lv_color_t color);
void show(lv_obj_t *o, bool visible);

}  // namespace theme
