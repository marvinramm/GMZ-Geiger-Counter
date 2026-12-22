// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "Theme.h"

#include "Lvgl.h"

namespace theme {

static lv_style_t sBox, sCard, sButton, sPressed, sRow;
static uint8_t accentIndex;

static const uint32_t ACCENTS[8][2] = {
  { 0x7C3AED, 0xA78BFA }, { 0x2F6BFF, 0x8DB4FF }, { 0x0891B2, 0x5FE3F5 }, { 0x15A34A, 0x7BE8A4 },
  { 0xCA9A04, 0xFDE047 }, { 0xEA6A10, 0xFDB26B }, { 0xDC2F3F, 0xFF9AA2 }, { 0xDB2F88, 0xF9A8D4 },
};

void begin() {
  lv_style_init(&sBox);
  lv_style_set_bg_opa(&sBox, LV_OPA_TRANSP);
  lv_style_set_border_width(&sBox, 0);
  lv_style_set_pad_all(&sBox, 0);
  lv_style_set_radius(&sBox, 0);
  lv_style_set_text_color(&sBox, rgb(TEXT));
  lv_style_set_text_font(&sBox, &font_text);

  lv_style_init(&sCard);
  lv_style_set_bg_opa(&sCard, LV_OPA_COVER);
  lv_style_set_bg_color(&sCard, rgb(SURFACE));
  lv_style_set_radius(&sCard, 18);
  lv_style_set_pad_hor(&sCard, 14);
  lv_style_set_pad_ver(&sCard, 6);

  lv_style_init(&sButton);
  lv_style_set_bg_opa(&sButton, LV_OPA_COVER);
  lv_style_set_radius(&sButton, 24);
  lv_style_set_pad_hor(&sButton, 18);
  lv_style_set_shadow_width(&sButton, 0);

  lv_style_init(&sPressed);
  lv_style_set_bg_color(&sPressed, rgb(LINE));
  lv_style_set_bg_opa(&sPressed, LV_OPA_COVER);

  lv_style_init(&sRow);
  lv_style_set_radius(&sRow, 12);
}

void setAccent(uint8_t index) {
  accentIndex = index & 7;
}

lv_color_t accent() {
  return rgb(ACCENTS[accentIndex][0]);
}

lv_color_t accentLight() {
  return rgb(ACCENTS[accentIndex][1]);
}

lv_color_t accentColor(uint8_t index) {
  return rgb(ACCENTS[index & 7][0]);
}

lv_color_t levelColor(Level l) {
  static const uint32_t C[] = { GOOD, 0xFDE047, 0xFB923C, BAD, 0xFF2D55 };
  return rgb(C[(int)l]);
}

S levelName(Level l) {
  static const S N[] = { S::LevelNormal, S::LevelElevated, S::LevelHigh, S::LevelAlarm, S::LevelDanger };
  return N[(int)l];
}

// --- Events ------------------------------------------------------------------

static void callAction(lv_event_t *e) {
  auto *a = (Action *)lv_event_get_user_data(e);
  if (lv_event_get_code(e) == LV_EVENT_DELETE) {
    delete a;
    return;
  }
  Action copy = *a;  // the action may delete the object it belongs to
  copy();
}

static void attach(lv_obj_t *o, lv_event_code_t code, Action action) {
  auto *a = new Action(std::move(action));
  lv_obj_add_event_cb(o, callAction, code, a);
  lv_obj_add_event_cb(o, callAction, LV_EVENT_DELETE, a);
}

void onTap(lv_obj_t *o, Action action) {
  lv_obj_add_flag(o, LV_OBJ_FLAG_CLICKABLE);
  attach(o, LV_EVENT_SHORT_CLICKED, [action = std::move(action)] {
    if (!gfx::fingerMoved()) action();  // a swipe must not switch anything
  });
}

void onHold(lv_obj_t *o, Action action) {
  lv_obj_add_flag(o, LV_OBJ_FLAG_CLICKABLE);
  attach(o, LV_EVENT_LONG_PRESSED, std::move(action));
}

void onValue(lv_obj_t *o, Action action) {
  attach(o, LV_EVENT_VALUE_CHANGED, std::move(action));
}

void onEvent(lv_obj_t *o, lv_event_code_t code, Action action) {
  attach(o, code, std::move(action));
}

// --- Building blocks ---------------------------------------------------------

lv_obj_t *box(lv_obj_t *parent) {
  lv_obj_t *o = lv_obj_create(parent);
  lv_obj_remove_style_all(o);
  lv_obj_add_style(o, &sBox, 0);
  lv_obj_set_size(o, LV_SIZE_CONTENT, LV_SIZE_CONTENT);
  lv_obj_remove_flag(o, LV_OBJ_FLAG_SCROLLABLE);
  lv_obj_remove_flag(o, LV_OBJ_FLAG_CLICKABLE);
  return o;
}

lv_obj_t *row(lv_obj_t *parent, int gap) {
  lv_obj_t *o = box(parent);
  lv_obj_set_flex_flow(o, LV_FLEX_FLOW_ROW);
  lv_obj_set_flex_align(o, LV_FLEX_ALIGN_START, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
  lv_obj_set_style_pad_column(o, gap, 0);
  return o;
}

lv_obj_t *column(lv_obj_t *parent, int gap) {
  lv_obj_t *o = box(parent);
  lv_obj_set_flex_flow(o, LV_FLEX_FLOW_COLUMN);
  lv_obj_set_style_pad_row(o, gap, 0);
  return o;
}

lv_obj_t *card(lv_obj_t *parent) {
  lv_obj_t *o = column(parent, 0);
  lv_obj_add_style(o, &sCard, 0);
  lv_obj_set_width(o, lv_pct(100));
  return o;
}

lv_obj_t *label(lv_obj_t *parent, const char *text, const lv_font_t *font, uint32_t color) {
  lv_obj_t *l = lv_label_create(parent);
  lv_obj_set_style_text_font(l, font, 0);
  lv_obj_set_style_text_color(l, rgb(color), 0);
  lv_label_set_text(l, text);
  return l;
}

lv_obj_t *icon(lv_obj_t *parent, const char *symbol, const lv_font_t *font) {
  lv_obj_t *l = lv_label_create(parent);
  lv_obj_set_style_text_font(l, font, 0);
  lv_label_set_text_static(l, symbol);
  return l;
}

lv_obj_t *heading(lv_obj_t *parent, const char *text) {
  lv_obj_t *l = label(parent, text, &font_title);
  lv_label_set_long_mode(l, LV_LABEL_LONG_MODE_WRAP);
  lv_obj_set_width(l, lv_pct(100));
  return l;
}

lv_obj_t *paragraph(lv_obj_t *parent, const char *text, uint32_t color) {
  lv_obj_t *l = label(parent, text, &font_small, color);
  lv_label_set_long_mode(l, LV_LABEL_LONG_MODE_WRAP);
  lv_obj_set_width(l, lv_pct(100));
  lv_obj_set_style_text_line_space(l, 2, 0);
  return l;
}

lv_obj_t *button(lv_obj_t *parent, const char *symbol, const char *text, Kind kind, Action action) {
  lv_obj_t *o = row(parent, 8);
  lv_obj_add_style(o, &sButton, 0);
  lv_obj_set_height(o, 48);
  lv_obj_set_flex_align(o, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
  lv_color_t color = kind == Kind::Primary ? accent() : kind == Kind::Danger ? rgb(0xC4283C) : rgb(RAISED);
  lv_obj_set_style_bg_color(o, color, 0);
  lv_obj_set_style_bg_color(o, lv_color_mix(lv_color_white(), color, 50), LV_STATE_PRESSED);
  if (symbol) icon(o, symbol, &icons_16);
  if (text) label(o, text);
  onTap(o, std::move(action));
  return o;
}

// The base of all rows: icon, title, space for the control on the right
static lv_obj_t *settingRow(lv_obj_t *parent, const char *symbol, const char *title) {
  lv_obj_t *r = row(parent, 12);
  lv_obj_add_style(r, &sRow, 0);
  lv_obj_set_size(r, lv_pct(100), 50);
  if (symbol) {
    lv_obj_t *i = icon(r, symbol, &icons_16);
    lv_obj_set_style_text_color(i, accentLight(), 0);
    lv_obj_set_width(i, 20);
    lv_obj_set_style_text_align(i, LV_TEXT_ALIGN_CENTER, 0);
  }
  lv_obj_t *t = label(r, title);
  lv_obj_set_flex_grow(t, 1);
  lv_label_set_long_mode(t, LV_LABEL_LONG_MODE_DOTS);
  lv_obj_set_height(t, 22);
  return r;
}

lv_obj_t *linkRow(lv_obj_t *parent, const char *symbol, const char *title, const char *value, Action action) {
  lv_obj_t *r = settingRow(parent, symbol, title);
  lv_obj_t *v = label(r, value ? value : "", &font_small, MUTED);
  lv_obj_set_style_max_width(v, 130, 0);
  lv_label_set_long_mode(v, LV_LABEL_LONG_MODE_DOTS);
  lv_obj_set_height(v, 18);
  lv_obj_t *arrow = icon(r, ICON_NEXT, &icons_16);
  lv_obj_set_style_text_color(arrow, rgb(MUTED), 0);
  lv_obj_add_style(r, &sPressed, LV_STATE_PRESSED);
  onTap(r, std::move(action));
  return v;
}

lv_obj_t *valueRow(lv_obj_t *parent, const char *title, const char *value) {
  lv_obj_t *r = settingRow(parent, nullptr, title);
  lv_obj_set_height(r, 34);
  lv_obj_t *t = lv_obj_get_child(r, 0);
  lv_obj_set_style_text_font(t, &font_small, 0);
  lv_obj_set_style_text_color(t, rgb(MUTED), 0);
  lv_obj_set_height(t, 18);
  return label(r, value, &font_text);
}

lv_obj_t *switchRow(lv_obj_t *parent, const char *symbol, const char *title, bool on, std::function<void(bool)> change) {
  lv_obj_t *r = settingRow(parent, symbol, title);
  lv_obj_t *s = lv_switch_create(r);
  lv_obj_set_size(s, 50, 28);
  lv_obj_set_style_bg_color(s, rgb(LINE), 0);
  lv_obj_set_style_bg_color(s, accent(), (lv_style_selector_t)LV_PART_INDICATOR | (lv_style_selector_t)LV_STATE_CHECKED);
  if (on) lv_obj_add_state(s, LV_STATE_CHECKED);
  lv_obj_remove_flag(s, LV_OBJ_FLAG_CLICKABLE);  // the whole row is the target
  onTap(r, [s, change] {
    bool now = !lv_obj_has_state(s, LV_STATE_CHECKED);
    lv_obj_set_state(s, LV_STATE_CHECKED, now);
    change(now);
  });
  return s;
}

static void styleSlider(lv_obj_t *s) {
  lv_obj_set_height(s, 10);
  lv_obj_set_style_bg_color(s, rgb(LINE), LV_PART_MAIN);
  lv_obj_set_style_bg_opa(s, LV_OPA_COVER, LV_PART_MAIN);
  lv_obj_set_style_bg_color(s, accent(), LV_PART_INDICATOR);
  lv_obj_set_style_bg_color(s, lv_color_white(), LV_PART_KNOB);
  lv_obj_set_style_pad_all(s, 7, LV_PART_KNOB);
  lv_obj_set_style_shadow_width(s, 0, LV_PART_KNOB);
  lv_obj_set_ext_click_area(s, 14);
}

lv_obj_t *sliderRow(lv_obj_t *parent, const char *title, int min, int max, int value, std::function<String(int)> text, std::function<void(int, bool)> change) {
  lv_obj_t *c = column(parent, 4);
  lv_obj_set_width(c, lv_pct(100));
  lv_obj_set_style_pad_ver(c, 8, 0);
  lv_obj_set_style_pad_hor(c, 2, 0);
  lv_obj_t *head = row(c);
  lv_obj_set_width(head, lv_pct(100));
  lv_obj_set_flex_grow(label(head, title), 1);
  lv_obj_t *v = label(head, text(value).c_str(), &font_text, MUTED);
  lv_obj_t *line = box(c);
  lv_obj_set_width(line, lv_pct(100));
  // The knob is larger than the bar. Everything outside of the surrounding object would be cut off.
  lv_obj_set_style_pad_hor(line, 14, 0);
  lv_obj_set_style_pad_ver(line, 10, 0);
  lv_obj_t *s = lv_slider_create(line);
  lv_obj_set_width(s, lv_pct(100));
  styleSlider(s);
  lv_slider_set_range(s, min, max);
  lv_slider_set_value(s, value, LV_ANIM_OFF);
  onValue(s, [s, v, text, change] {
    int n = lv_slider_get_value(s);
    setText(v, text(n));
    change(n, false);
  });
  attach(s, LV_EVENT_RELEASED, [s, change] { change(lv_slider_get_value(s), true); });
  return s;
}

lv_obj_t *stepRow(lv_obj_t *parent, const char *title, String value, std::function<String(int)> step) {
  lv_obj_t *r = settingRow(parent, nullptr, title);
  lv_obj_set_height(r, 56);
  lv_obj_set_style_pad_column(r, 4, 0);
  auto *fn = new std::function<String(int)>(std::move(step));
  lv_obj_add_event_cb(r, [](lv_event_t *e) { delete (std::function<String(int)> *)lv_event_get_user_data(e); }, LV_EVENT_DELETE, fn);
  lv_obj_t *v = nullptr;
  for (int direction : { -1, 1 }) {
    lv_obj_t *b = box(r);
    lv_obj_set_size(b, 42, 42);
    lv_obj_set_style_radius(b, 21, 0);
    lv_obj_set_style_bg_opa(b, LV_OPA_COVER, 0);
    lv_obj_set_style_bg_color(b, rgb(RAISED), 0);
    lv_obj_set_style_bg_color(b, accent(), LV_STATE_PRESSED);
    lv_obj_center(icon(b, direction < 0 ? ICON_MINUS : ICON_PLUS, &icons_16));
    if (direction < 0) {
      v = label(r, value.c_str());
      lv_obj_set_width(v, 82);
      lv_obj_set_style_text_align(v, LV_TEXT_ALIGN_CENTER, 0);
    }
    auto act = [v, fn, direction] { setText(v, (*fn)(direction)); };
    onTap(b, act);
    attach(b, LV_EVENT_LONG_PRESSED_REPEAT, act);
  }
  return v;
}

lv_obj_t *segments(lv_obj_t *parent, std::initializer_list<const char *> names, int selected, std::function<void(int)> change) {
  lv_obj_t *r = row(parent, 4);
  lv_obj_set_size(r, lv_pct(100), 44);
  lv_obj_set_style_bg_opa(r, LV_OPA_COVER, 0);
  lv_obj_set_style_bg_color(r, rgb(RAISED), 0);
  lv_obj_set_style_radius(r, 22, 0);
  lv_obj_set_style_pad_all(r, 4, 0);
  int i = 0;
  for (const char *name : names) {
    lv_obj_t *b = box(r);
    lv_obj_set_flex_grow(b, 1);
    lv_obj_set_height(b, lv_pct(100));
    lv_obj_set_style_radius(b, 18, 0);
    lv_obj_set_style_bg_color(b, accent(), LV_STATE_CHECKED);
    lv_obj_set_style_bg_opa(b, LV_OPA_COVER, LV_STATE_CHECKED);
    lv_obj_t *l = label(b, name, &font_small);
    lv_label_set_long_mode(l, LV_LABEL_LONG_MODE_DOTS);
    lv_obj_set_style_max_width(l, lv_pct(96), 0);
    lv_obj_set_height(l, 18);
    lv_obj_center(l);
    lv_obj_set_state(b, LV_STATE_CHECKED, i == selected);
    onTap(b, [r, i, change] {
      for (uint32_t k = 0; k < lv_obj_get_child_count(r); k++) lv_obj_set_state(lv_obj_get_child(r, k), LV_STATE_CHECKED, (int)k == i);
      change(i);
    });
    i++;
  }
  return r;
}

void setText(lv_obj_t *l, const char *text) {
  if (strcmp(lv_label_get_text(l), text)) lv_label_set_text(l, text);
}

void setColor(lv_obj_t *l, lv_color_t color) {
  if (!lv_color_eq(lv_obj_get_style_text_color(l, LV_PART_MAIN), color)) lv_obj_set_style_text_color(l, color, 0);
}

void show(lv_obj_t *o, bool visible) {
  if (lv_obj_has_flag(o, LV_OBJ_FLAG_HIDDEN) == visible) lv_obj_set_flag(o, LV_OBJ_FLAG_HIDDEN, !visible);
}

}  // namespace theme
