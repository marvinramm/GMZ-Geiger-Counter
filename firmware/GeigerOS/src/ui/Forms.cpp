// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "Forms.h"

#include "../app/Settings.h"
#include "../hal/Board.h"
#include "../hal/Clock.h"
#include "Format.h"

using namespace theme;

namespace forms {

template<typename V> static void change(const char *key, V v) {
  JsonDocument d;
  d.set(v);
  settings::set(key, d.as<JsonVariantConst>());
}

// --- Keyboard ------------------------------------------------------------------

// The maps differ only in the letters. "1#", "ABC" and "abc" are understood by LVGL.
#define DEL LV_SYMBOL_BACKSPACE
static const char *const GERMAN[2][43] = {
  { "q", "w", "e", "r", "t", "z", "u", "i", "o", "p", "ü", "\n", "a", "s", "d", "f", "g", "h", "j", "k", "l", "ö", "ä", "\n",
    "ABC", "y", "x", "c", "v", "b", "n", "m", "ß", "-", DEL, "\n", "1#", LV_SYMBOL_LEFT, " ", ".", LV_SYMBOL_RIGHT, LV_SYMBOL_OK, "" },
  { "Q", "W", "E", "R", "T", "Z", "U", "I", "O", "P", "Ü", "\n", "A", "S", "D", "F", "G", "H", "J", "K", "L", "Ö", "Ä", "\n",
    "abc", "Y", "X", "C", "V", "B", "N", "M", "ß", "_", DEL, "\n", "1#", LV_SYMBOL_LEFT, " ", ".", LV_SYMBOL_RIGHT, LV_SYMBOL_OK, "" },
};
static const char *const FRENCH[2][43] = {
  { "a", "z", "e", "r", "t", "y", "u", "i", "o", "p", "é", "\n", "q", "s", "d", "f", "g", "h", "j", "k", "l", "m", "è", "\n",
    "ABC", "w", "x", "c", "v", "b", "n", "ç", "à", "-", DEL, "\n", "1#", LV_SYMBOL_LEFT, " ", ".", LV_SYMBOL_RIGHT, LV_SYMBOL_OK, "" },
  { "A", "Z", "E", "R", "T", "Y", "U", "I", "O", "P", "É", "\n", "Q", "S", "D", "F", "G", "H", "J", "K", "L", "M", "È", "\n",
    "abc", "W", "X", "C", "V", "B", "N", "Ç", "À", "_", DEL, "\n", "1#", LV_SYMBOL_LEFT, " ", ".", LV_SYMBOL_RIGHT, LV_SYMBOL_OK, "" },
};
static const char *const OTHERS[2][43] = {
  { "q", "w", "e", "r", "t", "y", "u", "i", "o", "p", "'", "\n", "a", "s", "d", "f", "g", "h", "j", "k", "l", "ñ", "@", "\n",
    "ABC", "z", "x", "c", "v", "b", "n", "m", ",", "-", DEL, "\n", "1#", LV_SYMBOL_LEFT, " ", ".", LV_SYMBOL_RIGHT, LV_SYMBOL_OK, "" },
  { "Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P", "\"", "\n", "A", "S", "D", "F", "G", "H", "J", "K", "L", "Ñ", "&", "\n",
    "abc", "Z", "X", "C", "V", "B", "N", "M", ";", "_", DEL, "\n", "1#", LV_SYMBOL_LEFT, " ", ".", LV_SYMBOL_RIGHT, LV_SYMBOL_OK, "" },
};
static const char *const SYMBOLS[42] = {
  "1", "2", "3", "4", "5", "6", "7", "8", "9", "0", "=", "\n", "+", "*", "/", "\\", "|", "<", ">", "(", ")", "[", "]", "\n",
  "!", "?", "@", "#", "$", "%", "&", "\"", ":", DEL, "\n", "abc", LV_SYMBOL_LEFT, " ", "-", LV_SYMBOL_RIGHT, LV_SYMBOL_OK, "" };

static lv_buttonmatrix_ctrl_t letterWidths[40], symbolWidths[40];

static void prepare(lv_buttonmatrix_ctrl_t *widths, const char *const *map) {
  for (int i = 0, k = 0; map[i][0]; i++) {
    if (map[i][0] == '\n') continue;
    bool control = strlen(map[i]) > 2 || !strcmp(map[i], "1#");
    int width = map[i][0] == ' ' ? 8 : !strcasecmp(map[i], "abc") ? 4 : !strcmp(map[i], DEL) ? 3 : 2;
    widths[k++] = (lv_buttonmatrix_ctrl_t)(width | (control ? (int)LV_BUTTONMATRIX_CTRL_CHECKED : 0) | (control && strcmp(map[i], DEL) ? (int)LV_BUTTONMATRIX_CTRL_NO_REPEAT : 0));
  }
}

lv_obj_t *textInput(lv_obj_t *page, lv_obj_t *screen, const char *value, const char *hint, int maxLength, Action done) {
  static lv_font_t keyFont;  // the arrows and symbols come from the font of LVGL
  keyFont = font_text;
  keyFont.fallback = &lv_font_montserrat_14;

  lv_obj_t *field = lv_textarea_create(page);
  lv_obj_set_width(field, lv_pct(100));
  lv_textarea_set_one_line(field, true);
  lv_textarea_set_max_length(field, maxLength);
  lv_textarea_set_placeholder_text(field, hint);
  lv_textarea_set_text(field, value);
  lv_obj_set_style_text_font(field, &font_text, 0);
  lv_obj_set_style_bg_color(field, rgb(SURFACE), 0);
  lv_obj_set_style_bg_opa(field, LV_OPA_COVER, 0);
  lv_obj_set_style_text_color(field, rgb(TEXT), 0);
  lv_obj_set_style_text_color(field, rgb(MUTED), LV_PART_TEXTAREA_PLACEHOLDER);
  lv_obj_set_style_border_color(field, accent(), 0);
  lv_obj_set_style_border_width(field, 2, 0);
  lv_obj_set_style_border_color(field, rgb(TEXT), (lv_style_selector_t)LV_PART_CURSOR | (lv_style_selector_t)LV_STATE_FOCUSED);
  lv_obj_set_style_radius(field, 14, 0);
  lv_obj_set_style_pad_all(field, 13, 0);
  lv_obj_add_state(field, LV_STATE_FOCUSED);

  uint8_t language = settings::get().language;
  const char *const(*map)[43] = language == 1 ? GERMAN : language == 2 ? FRENCH : OTHERS;
  prepare(letterWidths, map[0]);
  prepare(symbolWidths, SYMBOLS);
  lv_obj_t *keys = lv_keyboard_create(screen);
  lv_keyboard_set_map(keys, LV_KEYBOARD_MODE_TEXT_LOWER, (const char **)map[0], letterWidths);
  lv_keyboard_set_map(keys, LV_KEYBOARD_MODE_TEXT_UPPER, (const char **)map[1], letterWidths);
  lv_keyboard_set_map(keys, LV_KEYBOARD_MODE_SPECIAL, (const char **)SYMBOLS, symbolWidths);
  lv_keyboard_set_textarea(keys, field);
  lv_obj_set_size(keys, WIDTH, KEYBOARD_HEIGHT);
  lv_obj_align(keys, LV_ALIGN_BOTTOM_MID, 0, 0);
  lv_obj_set_style_bg_color(keys, rgb(SURFACE), 0);
  lv_obj_set_style_bg_opa(keys, LV_OPA_COVER, 0);
  lv_obj_set_style_border_width(keys, 0, 0);
  lv_obj_set_style_radius(keys, 0, 0);
  lv_obj_set_style_pad_all(keys, 4, 0);
  lv_obj_set_style_pad_gap(keys, 4, 0);
  lv_obj_set_style_text_font(keys, &keyFont, LV_PART_ITEMS);
  lv_obj_set_style_text_color(keys, rgb(TEXT), LV_PART_ITEMS);
  lv_obj_set_style_bg_color(keys, rgb(LINE), LV_PART_ITEMS);
  lv_obj_set_style_bg_opa(keys, LV_OPA_COVER, LV_PART_ITEMS);
  lv_obj_set_style_border_width(keys, 0, LV_PART_ITEMS);
  lv_obj_set_style_shadow_width(keys, 0, LV_PART_ITEMS);
  lv_obj_set_style_radius(keys, 8, LV_PART_ITEMS);
  lv_obj_set_style_bg_color(keys, rgb(RAISED), (lv_style_selector_t)LV_PART_ITEMS | (lv_style_selector_t)LV_STATE_CHECKED);
  lv_obj_set_style_bg_color(keys, accent(), (lv_style_selector_t)LV_PART_ITEMS | (lv_style_selector_t)LV_STATE_PRESSED);
  onEvent(keys, LV_EVENT_READY, std::move(done));
  return field;
}

lv_obj_t *nameInput(lv_obj_t *page, lv_obj_t *screen, Action done) {
  return textInput(page, screen, settings::get().name.c_str(), board::deviceName().c_str(), 20, std::move(done));
}

bool saveName(lv_obj_t *field) {
  String name = lv_textarea_get_text(field);
  // At most 20 bytes, umlauts have two of them
  while (name.length() > 20) {
    int end = name.length() - 1;
    while (end > 0 && (name[end] & 0xC0) == 0x80) end--;
    name.remove(end);
  }
  name.trim();
  if (name.isEmpty()) name = board::deviceName();
  JsonDocument d;
  d.set(name);
  return settings::set("name", d.as<JsonVariantConst>());
}

// --- Settings --------------------------------------------------------------------

void accentColors(lv_obj_t *card, Action changed) {
  label(card, T(S::AccentColor));
  lv_obj_t *colors = row(card, 0);
  lv_obj_set_width(colors, lv_pct(100));
  lv_obj_set_flex_align(colors, LV_FLEX_ALIGN_SPACE_BETWEEN, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
  int selected = settings::get().accent;
  for (int i = 0; i < 8; i++) {
    lv_obj_t *dot = box(colors);
    lv_obj_set_size(dot, 30, 30);
    lv_obj_set_style_radius(dot, 15, 0);
    lv_obj_set_style_bg_opa(dot, LV_OPA_COVER, 0);
    lv_obj_set_style_bg_color(dot, accentColor(i), 0);
    lv_obj_set_style_border_color(dot, rgb(TEXT), 0);
    lv_obj_set_style_border_width(dot, i == selected ? 3 : 0, 0);
    lv_obj_set_ext_click_area(dot, 4);
    onTap(dot, [i, changed] {
      change("accent", i);
      setAccent(i);
      if (changed) changed();
    });
  }
}

void mainViews(lv_obj_t *card) {
  label(card, T(S::MainView));
  segments(card, { T(S::ViewGauge), T(S::ViewNeedle), "CPM", T(S::Dosimeter) }, settings::get().view, [](int i) { change("view", i); });
}

void brightness(lv_obj_t *card) {
  sliderRow(card, T(S::Brightness), 5, 100, settings::get().brightness, [](int v) { return String(v) + " %"; }, [](int v, bool done) {
    board::backlight(v);
    if (done) change("bright", v);
  });
}

static int nextLimit(int v, int direction, int maximum) {
  int below = direction < 0 ? 1 : 0;
  int step = v < 10 + below ? 1 : v < 50 + below ? 5 : v < 100 + below ? 10 : v < 500 + below ? 50 : v < 1000 + below ? 100 : 1000;
  return constrain((v + direction * step) / step * step, 1, maximum);
}

void alarmLimits(lv_obj_t *card) {
  Settings s = settings::get();
  auto limit = [card](S title, String value, std::function<String(int)> step) {
    label(card, T(title));
    lv_obj_t *v = stepRow(card, "", value, step);
    lv_obj_set_width(v, 130);
  };
  limit(S::AlarmRate, format::withUnit(format::rate(s.alarmRate)), [](int d) {
    int v = nextLimit(settings::get().alarmRate, d, 1000);
    change("alarmRate", v);
    return format::withUnit(format::rate(v));
  });
  limit(S::AlarmDose, format::withUnit(format::dose(s.alarmDose)), [](int d) {
    int v = nextLimit(settings::get().alarmDose, d, 10000);
    change("alarmDose", v);
    return format::withUnit(format::dose(v));
  });
}

static tm buildDate() {
  static const char MONTHS[] = "JanFebMarAprMayJunJulAugSepOctNovDec";
  char month[4] = "";
  tm t = {};
  t.tm_hour = 12;
  if (sscanf(__DATE__, "%3s %d %d", month, &t.tm_mday, &t.tm_year) != 3) return t;
  t.tm_year -= 1900;
  if (const char *m = strstr(MONTHS, month)) t.tm_mon = (m - MONTHS) / 3;
  return t;
}

Action dateTime(lv_obj_t *page) {
  static tm t;
  t = rtc::valid() ? rtc::now() : buildDate();
  lv_obj_t *preview = label(page, "", &font_title);
  lv_obj_set_width(preview, lv_pct(100));
  lv_obj_set_style_text_align(preview, LV_TEXT_ALIGN_CENTER, 0);
  lv_obj_t *c = card(page);
  auto show = [preview] { setText(preview, rtc::format(t, "%d.%m.%Y   %H:%M")); };
  show();
  static const S NAMES[] = { S::Day, S::Month, S::Year, S::Hour, S::Minute };
  for (int i = 0; i < 5; i++) {
    auto value = [i] { return String(i == 0 ? t.tm_mday : i == 1 ? t.tm_mon + 1 : i == 2 ? t.tm_year + 1900 : i == 3 ? t.tm_hour : t.tm_min); };
    lv_obj_t *v = stepRow(c, T(NAMES[i]), value(), [i, value, show](int d) {
      if (i == 0) t.tm_mday = (t.tm_mday + d + 30) % 31 + 1;
      if (i == 1) t.tm_mon = (t.tm_mon + d + 12) % 12;
      if (i == 2) t.tm_year = constrain(t.tm_year + d, 124, 199);
      if (i == 3) t.tm_hour = (t.tm_hour + d + 24) % 24;
      if (i == 4) t.tm_min = (t.tm_min + d + 60) % 60;
      t = rtc::toTm(rtc::toTime(t));  // 31 April becomes 1 May
      show();
      return value();
    });
    lv_obj_set_height(lv_obj_get_parent(v), 50);
  }
  return [] {
    tm copy = t;
    copy.tm_sec = 0;
    rtc::set(rtc::toTime(copy));
  };
}

}  // namespace forms
