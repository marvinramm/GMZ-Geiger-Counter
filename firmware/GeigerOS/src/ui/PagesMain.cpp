// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// PagesMain.cpp - the four measuring pages: measure, history, dosimeter, timed count.

#include <math.h>

#include "../app/Settings.h"
#include "Format.h"
#include "Ui.h"

using namespace theme;

namespace ui {

static void setNumber(const char *key, float v) {
  JsonDocument d;
  d.set(v);
  settings::set(key, d.as<JsonVariantConst>());
}

// A small tile with a caption and a value. Returns the value label.
static lv_obj_t *tile(lv_obj_t *parent, S caption, lv_obj_t **unit = nullptr, theme::Action reset = nullptr) {
  lv_obj_t *c = card(parent);
  lv_obj_set_width(c, 144);
  lv_obj_set_height(c, 62);
  lv_obj_set_style_pad_ver(c, 9, 0);
  lv_obj_set_flex_grow(c, 1);
  lv_obj_t *t = label(c, T(caption), &font_small, MUTED);
  lv_label_set_long_mode(t, LV_LABEL_LONG_MODE_DOTS);
  lv_obj_set_size(t, lv_pct(100), 18);
  lv_obj_t *r = row(c, 5);
  lv_obj_set_style_flex_cross_place(r, LV_FLEX_ALIGN_END, 0);
  lv_obj_t *v = label(r, "–", &font_title);
  if (unit) *unit = label(r, "", &font_small, MUTED);
  if (reset) {
    lv_obj_set_style_bg_color(c, rgb(LINE), LV_STATE_PRESSED);
    onHold(c, [reset] { ask(S::Reset, S::ResetValue, S::Reset, Kind::Danger, reset); });
    onTap(c, [reset] { ask(S::Reset, S::ResetValue, S::Reset, Kind::Danger, reset); });
  }
  return v;
}

static lv_obj_t *tiles(lv_obj_t *parent) {
  lv_obj_t *r = row(parent, 8);
  lv_obj_set_width(r, WIDTH - 2 * MARGIN);
  return r;
}

static void setValue(lv_obj_t *number, lv_obj_t *unit, const Value &v) {
  setText(number, v.number);
  setText(unit, v.unit);
}

// --- Measure -------------------------------------------------------------------------

// Logarithmic scale of the gauge: 0.03 to 300 uSv/h
static constexpr float DECADES = 4;
static float position(float rate) {
  return constrain((log10f(max(rate, 1e-4f)) - log10f(0.03f)) / DECADES, 0.0f, 1.0f);
}

struct Zone { float from, to; uint32_t color; };
static const Zone ZONES[] = { { 0.03f, 0.3f, GOOD }, { 0.3f, 3, 0xFDE047 }, { 3, 30, 0xFB923C }, { 30, 300, BAD } };

static constexpr int GAUGE_SIZE = 250;
static constexpr int GAUGE_START = 140, GAUGE_SPAN = 260;

// Draws the coloured scale and the needle. The needle position is kept in the user data (1/1000).
static void drawNeedleGauge(lv_event_t *e) {
  lv_obj_t *o = lv_event_get_target_obj(e);
  lv_layer_t *layer = lv_event_get_layer(e);
  lv_area_t a;
  lv_obj_get_coords(o, &a);
  int cx = (a.x1 + a.x2) / 2, cy = a.y1 + GAUGE_SIZE / 2 + 10;
  lv_draw_arc_dsc_t arc;
  lv_draw_arc_dsc_init(&arc);
  arc.center.x = cx;
  arc.center.y = cy;
  arc.radius = GAUGE_SIZE / 2;
  arc.width = 12;
  arc.rounded = 0;
  for (const Zone &z : ZONES) {
    arc.start_angle = GAUGE_START + (int)(GAUGE_SPAN * position(z.from)) + 1;
    arc.end_angle = GAUGE_START + (int)(GAUGE_SPAN * position(z.to)) - 1;
    arc.color = rgb(z.color);
    lv_draw_arc(layer, &arc);
  }
  lv_draw_line_dsc_t line;
  lv_draw_line_dsc_init(&line);
  auto at = [&](float angle, float radius) {
    lv_point_precise_t p;
    p.x = cx + (int)lroundf(cosf(angle) * radius);
    p.y = cy + (int)lroundf(sinf(angle) * radius);
    return p;
  };
  line.color = rgb(MUTED);
  for (int decade = -2; decade <= 2; decade++) {
    for (int k = 1; k <= 9; k++) {
      float value = k * powf(10, decade);
      if (value < 0.03f || value > 300) continue;
      float angle = (GAUGE_START + GAUGE_SPAN * position(value)) * PI / 180;
      line.width = k == 1 ? 3 : 1;
      line.p1 = at(angle, GAUGE_SIZE / 2 - 17);
      line.p2 = at(angle, GAUGE_SIZE / 2 - (k == 1 ? 29 : 24));
      lv_draw_line(layer, &line);
    }
  }
  // The scale is in uSv/h, or in mRem/h with a tenth of the value
  static const char *const SIEVERT[] = { "0.1", "1", "10", "100" }, *const REM[] = { "0.01", "0.1", "1", "10" };
  lv_draw_label_dsc_t text;
  lv_draw_label_dsc_init(&text);
  text.font = &font_small;
  text.color = rgb(TEXT);
  text.align = LV_TEXT_ALIGN_CENTER;
  bool rem = settings::get().unit == 1;
  for (int i = 0; i < 4; i++) {
    float angle = (GAUGE_START + GAUGE_SPAN * position(powf(10, i - 1))) * PI / 180;
    lv_point_precise_t p = at(angle, GAUGE_SIZE / 2 - 44);
    lv_area_t t = { (int32_t)p.x - 20, (int32_t)p.y - 9, (int32_t)p.x + 20, (int32_t)p.y + 9 };
    char number[8];
    strlcpy(number, rem ? REM[i] : SIEVERT[i], sizeof(number));
    if (char *dot = strchr(number, '.'); dot && settings::get().language) *dot = ',';
    text.text = number;
    text.text_local = 1;  // drawn later
    lv_draw_label(layer, &text, &t);
  }
  float needle = (GAUGE_START + GAUGE_SPAN * ((intptr_t)lv_obj_get_user_data(o) / 1000.0f)) * PI / 180;
  line.color = rgb(TEXT);
  line.width = 5;
  line.round_start = line.round_end = 1;
  line.p1 = at(needle, 0);
  line.p2 = at(needle, GAUGE_SIZE / 2 - 20);
  lv_draw_line(layer, &line);
  lv_draw_rect_dsc_t hub;
  lv_draw_rect_dsc_init(&hub);
  hub.radius = LV_RADIUS_CIRCLE;
  hub.bg_color = accent();
  hub.border_color = rgb(TEXT);
  hub.border_width = 3;
  lv_area_t h = { cx - 11, cy - 11, cx + 11, cy + 11 };
  lv_draw_rect(layer, &hub, &h);
}

static void animate(lv_obj_t *o, int from, int to, lv_anim_exec_xcb_t set) {
  if (from == to) return;
  lv_anim_t a;
  lv_anim_init(&a);
  lv_anim_set_var(&a, o);
  lv_anim_set_values(&a, from, to);
  lv_anim_set_duration(&a, 450);
  lv_anim_set_path_cb(&a, lv_anim_path_ease_out);
  lv_anim_set_exec_cb(&a, set);
  lv_anim_start(&a);
}

void buildMeasure(lv_obj_t *page) {
  Settings s = settings::get();
  lv_obj_t *top = box(page);
  lv_obj_set_size(top, WIDTH, 242);
  lv_obj_set_style_bg_opa(top, LV_OPA_TRANSP, 0);
  onTap(top, [] { setNumber("view", (settings::get().view + 1) % 4); });

  lv_obj_t *gauge = nullptr, *chart = nullptr;
  lv_chart_series_t *series = nullptr;
  if (s.view == 0) {
    gauge = lv_arc_create(top);
    lv_obj_set_size(gauge, GAUGE_SIZE, GAUGE_SIZE);
    lv_obj_align(gauge, LV_ALIGN_TOP_MID, 0, 2);
    lv_arc_set_rotation(gauge, GAUGE_START);
    lv_arc_set_bg_angles(gauge, 0, GAUGE_SPAN);
    lv_arc_set_range(gauge, 0, 1000);
    lv_arc_set_value(gauge, 0);
    lv_obj_remove_style(gauge, nullptr, LV_PART_KNOB);
    lv_obj_remove_flag(gauge, LV_OBJ_FLAG_CLICKABLE);
    lv_obj_set_style_arc_width(gauge, 16, LV_PART_MAIN);
    lv_obj_set_style_arc_width(gauge, 16, LV_PART_INDICATOR);
    lv_obj_set_style_arc_color(gauge, rgb(RAISED), LV_PART_MAIN);
  } else if (s.view == 1) {
    gauge = box(top);
    lv_obj_set_size(gauge, WIDTH, 236);
    lv_obj_set_user_data(gauge, (void *)(intptr_t)0);
    lv_obj_add_event_cb(gauge, drawNeedleGauge, LV_EVENT_DRAW_MAIN, nullptr);
  } else if (s.view == 3) {
    // The bar shows how much of the alarm limit of the total dose is used up
    gauge = lv_bar_create(top);
    lv_obj_set_size(gauge, WIDTH - 2 * MARGIN - 20, 12);
    lv_obj_align(gauge, LV_ALIGN_TOP_MID, 0, 176);
    lv_bar_set_range(gauge, 0, 1000);
    lv_obj_remove_flag(gauge, LV_OBJ_FLAG_CLICKABLE);
    lv_obj_set_style_bg_color(gauge, rgb(RAISED), 0);
    lv_obj_set_style_bg_opa(gauge, LV_OPA_COVER, 0);
  } else {
    chart = lv_chart_create(top);
    lv_obj_remove_style_all(chart);
    lv_obj_set_size(chart, WIDTH, 96);
    lv_obj_align(chart, LV_ALIGN_BOTTOM_MID, 0, -8);
    lv_obj_remove_flag(chart, LV_OBJ_FLAG_CLICKABLE);
    lv_chart_set_type(chart, LV_CHART_TYPE_BAR);
    lv_chart_set_div_line_count(chart, 0, 0);
    lv_chart_set_point_count(chart, 60);
    lv_obj_set_style_pad_column(chart, 1, 0);
    series = lv_chart_add_series(chart, accent(), LV_CHART_AXIS_PRIMARY_Y);
  }

  lv_obj_t *middle = column(top, 2);
  lv_obj_set_flex_align(middle, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
  lv_obj_t *number = label(middle, "0", &font_huge);
  lv_obj_t *unit = label(middle, "", &font_title, MUTED);
  lv_obj_t *level = row(middle);
  lv_obj_set_style_margin_top(level, 6, 0);
  lv_obj_set_style_radius(level, 13, 0);
  lv_obj_set_style_pad_hor(level, 13, 0);
  lv_obj_set_style_pad_ver(level, 3, 0);
  lv_obj_set_style_bg_opa(level, LV_OPA_20, 0);
  lv_obj_t *levelText = label(level, "", &font_small);
  lv_obj_align(middle, LV_ALIGN_TOP_MID, 0, s.view == 2 ? 8 : s.view == 3 ? 40 : s.view == 1 ? 156 : 68);
  if (s.view == 1) {  // the colours of the scale show the level
    lv_obj_add_flag(level, LV_OBJ_FLAG_HIDDEN);
    lv_obj_set_style_text_font(unit, &font_text, 0);
    lv_obj_set_style_pad_row(middle, 0, 0);
  }
  lv_obj_t *caption = nullptr, *limit = nullptr;
  if (s.view == 3) {
    caption = label(top, T(S::TotalDose), &font_text, MUTED);
    lv_obj_align(caption, LV_ALIGN_TOP_MID, 0, 12);
    limit = label(top, "", &font_small, MUTED);
    lv_obj_align(limit, LV_ALIGN_TOP_MID, 0, 200);
  }

  lv_obj_t *below = column(page, 8);
  lv_obj_set_pos(below, MARGIN, 246);
  lv_obj_t *r1 = tiles(below), *r2 = tiles(below);
  lv_obj_t *errorUnit, *doseUnit, *maxUnit;
  lv_obj_t *cpm = tile(r1, S::Counts, &errorUnit);
  setText(lv_obj_get_child(lv_obj_get_child(r1, 0), 0), "CPM");
  lv_obj_t *counts = tile(r1, S::Counts, nullptr, device::resetCounts);
  // The tiles show what isn't shown in large
  if (s.view == 2) setText(lv_obj_get_child(lv_obj_get_child(r1, 0), 0), T(S::DoseRate));
  lv_obj_t *dose = s.view == 3 ? tile(r2, S::DoseRate, &doseUnit) : tile(r2, S::TotalDose, &doseUnit, device::resetDose);
  lv_obj_t *maximum = tile(r2, S::MaxRate, &maxUnit, device::resetMax);

  uint8_t view = s.view;
  auto shown = std::make_shared<uint32_t>(0xFFFFFFFF);
  setUpdate([=] {
    Live l = device::live();
    if (l.uptime == *shown) return;
    bool first = *shown == 0xFFFFFFFF;
    *shown = l.uptime;
    if (view == 2) {
      setText(number, format::count(lroundf(l.cpm)));
      setText(unit, l.error < 1 ? "CPM  ±" + String((int)lroundf(l.error * 100)) + " %" : String("CPM"));
    } else if (view == 3) {
      setValue(number, unit, format::dose(l.dose));
    } else {
      setValue(number, unit, format::rate(l.rate));
    }
    lv_color_t color = levelColor(l.level);
    setText(levelText, T(levelName(l.level)));
    setColor(levelText, color);
    lv_obj_set_style_bg_color(level, color, 0);
    int p = lroundf(position(l.rate) * 1000);
    if (view == 0) {
      lv_color_t indicator = l.level == Level::Normal ? accentLight() : color;
      if (!lv_color_eq(lv_obj_get_style_arc_color(gauge, LV_PART_INDICATOR), indicator)) lv_obj_set_style_arc_color(gauge, indicator, LV_PART_INDICATOR);
      if (first) lv_arc_set_value(gauge, p);
      else animate(gauge, lv_arc_get_value(gauge), p, [](void *o, int32_t v) { lv_arc_set_value((lv_obj_t *)o, v); });
    } else if (view == 1) {
      animate(gauge, (intptr_t)lv_obj_get_user_data(gauge), p, [](void *o, int32_t v) {
        lv_obj_set_user_data((lv_obj_t *)o, (void *)(intptr_t)v);
        lv_obj_invalidate((lv_obj_t *)o);
      });
    } else if (view == 3) {
      float maximum = settings::get().alarmDose;
      int share = constrain((int)(l.dose / maximum * 1000), 0, 1000);
      if (lv_bar_get_value(gauge) != share) lv_bar_set_value(gauge, share, LV_ANIM_OFF);
      lv_obj_set_style_bg_color(gauge, share >= 1000 ? rgb(BAD) : share > 500 ? rgb(WARN) : rgb(GOOD), LV_PART_INDICATOR);
      setText(limit, format::number(share / 10.0f, 1) + " %  -  " + T(S::LevelAlarm) + ": " + format::withUnit(format::dose(maximum)));
    } else {
      static float values[device::SECONDS];
      int n = device::secondsHistory(values);
      float top = 10;
      for (int i = max(0, n - 60); i < n; i++) top = max(top, values[i] * 1.1f);
      for (int i = 0; i < 60; i++) {  // one bar per second with the CPM at this time
        int k = n - 60 + i;
        lv_chart_set_series_value_by_id(chart, series, i, k < 0 ? 0 : (int32_t)lroundf(values[k] / top * 1000));
      }
      lv_chart_set_axis_range(chart, LV_CHART_AXIS_PRIMARY_Y, 0, 1000);
      lv_chart_set_series_color(chart, series, l.level == Level::Normal ? accent() : color);
      lv_chart_refresh(chart);
    }
    if (view == 2) setValue(cpm, errorUnit, format::rate(l.rate));
    else setText(cpm, format::count(lroundf(l.cpm)));
    if (view != 2) setText(errorUnit, l.error < 1 ? "±" + String((int)lroundf(l.error * 100)) + " %" : String());
    setText(counts, format::count(l.counts));
    setValue(dose, doseUnit, view == 3 ? format::rate(l.rate) : format::dose(l.dose));
    setValue(maximum, maxUnit, format::rate(l.maxRate));
  });
}

// --- History ----------------------------------------------------------------------------

static bool historyMinutes;

void buildHistory(lv_obj_t *page) {
  lv_obj_t *c = column(page, 10);
  lv_obj_set_pos(c, MARGIN, 4);
  lv_obj_set_width(c, WIDTH - 2 * MARGIN);
  segments(c, { T(S::Minutes2), T(S::Minutes60) }, historyMinutes, [](int i) {
    historyMinutes = i;
    rebuild();
  });

  lv_obj_t *box1 = card(c);
  lv_obj_set_height(box1, 246);
  lv_obj_set_style_pad_ver(box1, 12, 0);
  lv_obj_set_style_pad_row(box1, 8, 0);
  lv_obj_t *head = row(box1);
  lv_obj_set_width(head, lv_pct(100));
  lv_obj_t *highest = label(head, "", &font_small, MUTED);
  lv_obj_set_flex_grow(highest, 1);
  label(head, "CPM", &font_small, MUTED);

  lv_obj_t *chart = lv_chart_create(box1);
  lv_obj_remove_style_all(chart);
  lv_obj_set_width(chart, lv_pct(100));
  lv_obj_set_flex_grow(chart, 1);
  lv_obj_remove_flag(chart, LV_OBJ_FLAG_CLICKABLE);
  lv_chart_set_div_line_count(chart, 5, 0);
  lv_obj_set_style_line_color(chart, rgb(LINE), LV_PART_MAIN);
  lv_obj_set_style_line_width(chart, 1, LV_PART_MAIN);
  lv_obj_set_style_line_width(chart, 3, LV_PART_ITEMS);
  lv_obj_set_style_line_rounded(chart, true, LV_PART_ITEMS);
  lv_obj_set_style_size(chart, 0, 0, LV_PART_INDICATOR);
  lv_obj_set_style_pad_column(chart, 1, 0);
  lv_chart_set_type(chart, historyMinutes ? LV_CHART_TYPE_LINE : LV_CHART_TYPE_BAR);
  int points = historyMinutes ? device::MINUTES : device::SECONDS / 2;  // two seconds per bar
  lv_chart_set_point_count(chart, points);
  lv_chart_series_t *series = lv_chart_add_series(chart, historyMinutes ? accentLight() : accent(), LV_CHART_AXIS_PRIMARY_Y);
  lv_obj_t *foot = row(box1);
  lv_obj_set_width(foot, lv_pct(100));
  lv_obj_t *from = label(foot, historyMinutes ? "-60 min" : "-120 s", &font_small, MUTED);
  lv_obj_set_flex_grow(from, 1);
  label(foot, "0", &font_small, MUTED);

  lv_obj_t *r = tiles(c);
  lv_obj_t *vMin = tile(r, S::Minimum), *vMean = tile(r, S::Mean), *vMax = tile(r, S::MaxRate);
  static const char *const CAPTIONS[] = { "Min", "Ø", "Max" };
  for (int i = 0; i < 3; i++) setText(lv_obj_get_child(lv_obj_get_child(r, i), 0), CAPTIONS[i]);
  for (lv_obj_t *v : { vMin, vMean, vMax }) {
    lv_obj_set_width(lv_obj_get_parent(lv_obj_get_parent(v)), 90);
    lv_obj_set_style_text_font(v, &font_text, 0);
  }

  auto shown = std::make_shared<uint32_t>(0xFFFFFFFF);
  bool minutes = historyMinutes;
  setUpdate([=] {
    Live l = device::live();
    if (l.uptime == *shown) return;
    *shown = l.uptime;
    static float values[device::SECONDS];
    int n;
    if (minutes) {
      n = device::minutesHistory(values);
    } else {
      n = device::secondsHistory(values);
    }
    if (n == 0) {
      setText(highest, minutes ? T(S::NoHistory) : "");
      return;
    }
    float low = values[0], high = values[0], sum = 0;
    for (int i = 0; i < n; i++) {
      low = min(low, values[i]);
      high = max(high, values[i]);
      sum += values[i];
    }
    float top = max(high * 1.15f, 10.0f);
    lv_chart_set_axis_range(chart, LV_CHART_AXIS_PRIMARY_Y, 0, 1000);
    int perPoint = minutes ? 1 : 2;
    for (int i = 0; i < points; i++) {
      int k = n - (points - i) * perPoint;
      float v = 0;
      bool known = k >= 0;
      for (int j = 0; known && j < perPoint; j++) v = max(v, values[k + j]);
      lv_chart_set_series_value_by_id(chart, series, i, known ? (int32_t)lroundf(v / top * 1000) : LV_CHART_POINT_NONE);
    }
    lv_chart_refresh(chart);
    setText(highest, format::count(lroundf(top)));
    setText(vMin, format::count(lroundf(low)));
    setText(vMean, format::number(sum / n, sum / n < 1000 ? 1 : 0));
    setText(vMax, format::count(lroundf(high)));
  });
}

// --- Dosimeter ------------------------------------------------------------------------------

struct Tissue { S name; float weight; };  // tissue weighting factors of ICRP 103
static const Tissue HEAD[] = { { S::Thyroid, 0.04f }, { S::Oesophagus, 0.04f }, { S::Brain, 0.01f }, { S::Salivary, 0.01f } };
static const Tissue UPPER[] = { { S::Lungs, 0.12f }, { S::Breast, 0.12f }, { S::Stomach, 0.12f }, { S::RedMarrow, 0.12f }, { S::Liver, 0.04f }, { S::BoneSurface, 0.01f } };
static const Tissue LOWER[] = { { S::Colon, 0.12f }, { S::Gonads, 0.08f }, { S::Bladder, 0.04f }, { S::Skin, 0.01f }, { S::Remainder, 0.12f } };

static void openTissues(S title, const Tissue *list, int count) {
  open(title, [=](lv_obj_t *page) {
    paragraph(page, T(S::OrgansInfo));
    lv_obj_t *c = card(page);
    std::vector<lv_obj_t *> values;
    for (int i = 0; i < count; i++) {
      lv_obj_t *v = valueRow(c, T(list[i].name), "");
      lv_obj_set_height(lv_obj_get_parent(v), 44);
      values.push_back(v);
    }
    setUpdate([=] {
      float dose = device::live().dose;
      for (int i = 0; i < count; i++) setText(values[i], format::withUnit(format::dose(dose * list[i].weight)));
    });
  });
}

void buildDosimeter(lv_obj_t *page) {
  lv_obj_t *c = column(page, 10);
  lv_obj_set_pos(c, MARGIN, 4);
  lv_obj_set_width(c, WIDTH - 2 * MARGIN);

  lv_obj_t *d = card(c);
  lv_obj_set_style_pad_all(d, 16, 0);
  lv_obj_set_style_pad_row(d, 8, 0);
  lv_obj_t *head = row(d);
  lv_obj_set_width(head, lv_pct(100));
  lv_obj_set_flex_grow(label(head, T(S::TotalDose), &font_text, MUTED), 1);
  lv_obj_t *reset = box(head);
  lv_obj_set_size(reset, 40, 32);
  lv_obj_set_style_radius(reset, 16, 0);
  lv_obj_set_style_bg_opa(reset, LV_OPA_COVER, 0);
  lv_obj_set_style_bg_color(reset, rgb(RAISED), 0);
  lv_obj_set_style_bg_color(reset, accent(), LV_STATE_PRESSED);
  lv_obj_set_ext_click_area(reset, 8);
  lv_obj_center(icon(reset, ICON_REFRESH, &icons_16));
  onTap(reset, [] { ask(S::Reset, S::ResetValue, S::Reset, Kind::Danger, device::resetDose); });
  lv_obj_t *r = row(d, 8);
  lv_obj_set_style_flex_cross_place(r, LV_FLEX_ALIGN_END, 0);
  lv_obj_t *dose = label(r, "", &font_huge);
  lv_obj_t *unit = label(r, "", &font_title, MUTED);
  lv_obj_t *bar = lv_bar_create(d);
  lv_obj_set_size(bar, lv_pct(100), 8);
  lv_bar_set_range(bar, 0, 1000);
  lv_obj_set_style_bg_color(bar, rgb(LINE), 0);
  lv_obj_set_style_bg_opa(bar, LV_OPA_COVER, 0);
  lv_obj_t *limit = label(d, "", &font_small, MUTED);

  // The body: three parts next to each other with their share of the effective dose
  lv_obj_t *body = card(c);
  lv_obj_set_style_pad_ver(body, 4, 0);
  struct Part { S name; const Tissue *list; int count; const char *symbol; };
  static const Part PARTS[] = {
    { S::Head, HEAD, sizeof(HEAD) / sizeof(HEAD[0]), ICON_BRAIN },
    { S::UpperBody, UPPER, sizeof(UPPER) / sizeof(UPPER[0]), ICON_HEART },
    { S::LowerBody, LOWER, sizeof(LOWER) / sizeof(LOWER[0]), ICON_PERSON },
  };
  std::vector<lv_obj_t *> values;
  for (const Part &p : PARTS) values.push_back(linkRow(body, p.symbol, T(p.name), "", [&p] { openTissues(p.name, p.list, p.count); }));

  setUpdate([=] {
    float total = device::live().dose;
    float maximum = settings::get().alarmDose;
    setValue(dose, unit, format::dose(total));
    int share = constrain((int)(total / maximum * 1000), 0, 1000);
    if (lv_bar_get_value(bar) != share) lv_bar_set_value(bar, share, LV_ANIM_OFF);
    lv_obj_set_style_bg_color(bar, share >= 1000 ? rgb(BAD) : share > 500 ? rgb(WARN) : rgb(GOOD), LV_PART_INDICATOR);
    setText(limit, String(T(S::LevelAlarm)) + ": " + format::withUnit(format::dose(maximum)));
    for (int i = 0; i < 3; i++) {
      float weight = 0;
      for (int k = 0; k < PARTS[i].count; k++) weight += PARTS[i].list[k].weight;
      setText(values[i], format::withUnit(format::dose(total * weight)));
    }
  });
}

// --- Timed count ------------------------------------------------------------------------------

static int countMinutes = 10;
static bool countLog;

static String minutesText(int m) {
  return m < 60 ? String(m) + " min" : String(m / 60) + " h" + (m % 60 ? " " + String(m % 60) : String());
}

static int stepMinutes(int m, int direction) {
  int step = m < 10 + (direction > 0 ? 0 : 1) ? 1 : m < 60 + (direction > 0 ? 0 : 1) ? 5 : 30;
  return constrain((m + direction * step) / step * step, 1, 995);
}

void buildCount(lv_obj_t *page) {
  TimedCount t = device::timedCount();
  lv_obj_t *c = column(page, 10);
  lv_obj_set_pos(c, MARGIN, 4);
  lv_obj_set_width(c, WIDTH - 2 * MARGIN);

  if (t.state == TimedCount::State::Idle) {
    heading(c, T(S::TimedCount));
    lv_obj_t *d = card(c);
    stepRow(d, T(S::Duration), minutesText(countMinutes), [](int direction) {
      countMinutes = stepMinutes(countMinutes, direction);
      return minutesText(countMinutes);
    });
    lv_obj_t *presets = row(d, 6);
    lv_obj_set_width(presets, lv_pct(100));
    lv_obj_set_style_pad_bottom(presets, 8, 0);
    for (int m : { 1, 10, 60, 720 }) {
      lv_obj_t *b = button(presets, nullptr, minutesText(m).c_str(), Kind::Plain, [m] {
        countMinutes = m;
        rebuild();
      });
      lv_obj_set_flex_grow(b, 1);
      lv_obj_set_height(b, 38);
      lv_obj_set_style_pad_hor(b, 0, 0);
      lv_obj_set_style_text_font(lv_obj_get_child(b, 0), &font_small, 0);
    }
    bool card1 = device::live().sd == storage::State::Mounted;
    if (card1) switchRow(d, ICON_SDCARD, T(S::SaveToCard), countLog, [](bool on) { countLog = on; });
    lv_obj_t *b = button(c, ICON_PLAY, T(S::Start), Kind::Primary, [card1] {
      device::startCount(countMinutes, countLog && card1);
      rebuild();
    });
    lv_obj_set_size(b, lv_pct(100), 54);
    setUpdate([card1] {
      bool now = device::live().sd == storage::State::Mounted;
      if (now != card1 || device::timedCount().state != TimedCount::State::Idle) rebuild();
    });
    return;
  }

  bool running = t.state == TimedCount::State::Running;
  lv_obj_t *top = box(c);
  lv_obj_set_size(top, lv_pct(100), 176);
  lv_obj_t *arc = lv_arc_create(top);
  lv_obj_set_size(arc, 172, 172);
  lv_obj_center(arc);
  lv_arc_set_rotation(arc, 270);
  lv_arc_set_bg_angles(arc, 0, 360);
  lv_arc_set_range(arc, 0, 1000);
  lv_obj_remove_style(arc, nullptr, LV_PART_KNOB);
  lv_obj_remove_flag(arc, LV_OBJ_FLAG_CLICKABLE);
  lv_obj_set_style_arc_width(arc, 12, LV_PART_MAIN);
  lv_obj_set_style_arc_width(arc, 12, LV_PART_INDICATOR);
  lv_obj_set_style_arc_color(arc, rgb(RAISED), LV_PART_MAIN);
  lv_obj_set_style_arc_color(arc, running ? accentLight() : rgb(GOOD), LV_PART_INDICATOR);
  lv_obj_t *middle = column(top, 4);
  lv_obj_set_flex_align(middle, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
  lv_obj_t *time = label(middle, "", &font_number);
  label(middle, T(running ? S::Remaining : S::Result), &font_small, MUTED);
  lv_obj_center(middle);

  lv_obj_t *r1 = tiles(c), *r2 = tiles(c);
  lv_obj_t *rateUnit, *cpmUnit;
  lv_obj_t *counts = tile(r1, S::Counts), *cpm = tile(r1, S::Counts, &cpmUnit);
  setText(lv_obj_get_child(lv_obj_get_child(r1, 1), 0), "CPM");
  lv_obj_t *rate = tile(r2, S::DoseRate, &rateUnit), *error = tile(r2, S::Uncertainty);
  lv_obj_t *b = running ? button(c, ICON_STOP, T(S::Stop), Kind::Danger, [] { device::stopCount(); rebuild(); })
                        : button(c, ICON_PLUS, T(S::NewCount), Kind::Primary, [] {
                            device::clearCount();
                            rebuild();
                          });
  lv_obj_set_width(b, lv_pct(100));

  setUpdate([=] {
    TimedCount n = device::timedCount();
    if ((n.state == TimedCount::State::Running) != running || n.state == TimedCount::State::Idle) {
      rebuild();
      return;
    }
    uint32_t total = n.minutes * 60UL;
    lv_arc_set_value(arc, n.seconds * 1000ULL / total);
    setText(time, format::duration(running ? total - n.seconds : n.seconds));
    setText(counts, format::count(n.counts));
    setText(cpm, format::number(n.cpm, n.cpm < 1000 ? 1 : 0));
    setText(cpmUnit, "");
    setValue(rate, rateUnit, format::rate(n.rate));
    setText(error, "±" + format::number(n.error * 100, 1) + " %");
  });
}

}  // namespace ui
