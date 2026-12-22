// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Setup.cpp - touch calibration and the first start.

#include "../app/Settings.h"
#include "../hal/Board.h"
#include "../hal/Panel.h"
#include "Format.h"
#include "Forms.h"
#include "Lvgl.h"
#include "Ui.h"

using namespace theme;

namespace ui {

// --- Touch calibration ---------------------------------------------------------------

static constexpr int INSET = 24;
static constexpr uint32_t KEEP_MS = 15000;

struct TouchJob {
  lv_obj_t *screen, *cross, *text;
  lv_timer_t *timer;
  int step = 0;
  uint32_t pressedSince = 0;
  bool waitRelease = true;
  uint32_t sumX = 0, sumY = 0;
  int samples = 0;
  uint16_t raw[4][2];
  panel::TouchCalibration before;
  uint32_t checkSince = 0;
  std::function<void()> done;
};
static TouchJob *job;

static void place(int step) {
  static const lv_align_t CORNERS[] = { LV_ALIGN_TOP_LEFT, LV_ALIGN_BOTTOM_LEFT, LV_ALIGN_TOP_RIGHT, LV_ALIGN_BOTTOM_RIGHT };
  int x = step < 2 ? INSET - 20 : -(INSET - 20) + 1, y = step % 2 == 0 ? INSET - 20 : -(INSET - 20) + 1;
  lv_obj_align(job->cross, CORNERS[step], x, y);
}

static void finishTouch(bool keep) {
  TouchJob *j = job;
  job = nullptr;
  if (!keep) panel::setCalibration(j->before);
  lv_timer_delete(j->timer);
  lv_obj_delete_async(j->screen);
  auto done = j->done;
  delete j;
  if (keep && done) done();
  else if (!keep) runTouchCalibration(done);  // it was not usable, so once more
}

static void touchStep(lv_timer_t *) {
  if (job->step == 4) {
    if (millis() - job->checkSince > KEEP_MS) {
      if (job->before.valid()) {
        // Without the confirmation the old calibration stays
        panel::setCalibration(job->before);
        finishTouch(true);
      } else finishTouch(false);
    }
    return;
  }
  uint16_t x, y;
  bool pressed = panel::touched() && panel::readRaw(x, y);
  if (!pressed) {
    if (!panel::touched()) job->waitRelease = false;
    job->pressedSince = 0;
    job->sumX = job->sumY = job->samples = 0;
    return;
  }
  if (job->waitRelease) return;
  if (!job->pressedSince) job->pressedSince = millis();
  if (millis() - job->pressedSince < 120) return;  // the first values are inaccurate
  job->sumX += x;
  job->sumY += y;
  if (++job->samples < 16) return;
  job->raw[job->step][0] = job->sumX / job->samples;
  job->raw[job->step][1] = job->sumY / job->samples;
  job->sumX = job->sumY = job->samples = 0;
  job->waitRelease = true;
  board::click();
  if (++job->step < 4) {
    place(job->step);
    return;
  }

  panel::TouchCalibration c = panel::solve(job->raw, INSET);
  if (!c.valid()) {
    job->step = 0;
    place(0);
    return;
  }
  panel::setCalibration(c);
  gfx::swallowTouch();
  job->checkSince = millis();
  show(job->cross, false);
  setText(job->text, T(S::TouchCheck));
  lv_obj_t *b = button(job->screen, ICON_CHECK, T(S::Ok), Kind::Primary, [c] {
    settings::edit([&](Settings &s) { s.touch = c; });
    finishTouch(true);
  });
  lv_obj_set_width(b, 160);
  lv_obj_align(b, LV_ALIGN_CENTER, 0, 60);
}

static lv_obj_t *fullScreen() {
  lv_obj_t *o = box(lv_layer_top());
  lv_obj_set_size(o, WIDTH, HEIGHT);
  lv_obj_set_style_bg_color(o, rgb(BACKGROUND), 0);
  lv_obj_set_style_bg_opa(o, LV_OPA_COVER, 0);
  lv_obj_add_flag(o, LV_OBJ_FLAG_CLICKABLE);
  return o;
}

void runTouchCalibration(std::function<void()> done) {
  if (job) return;
  job = new TouchJob();
  job->done = std::move(done);
  job->before = settings::get().touch;
  job->screen = fullScreen();
  job->text = paragraph(job->screen, T(S::TouchTarget), TEXT);
  lv_obj_set_style_text_font(job->text, &font_text, 0);
  lv_obj_set_width(job->text, 220);
  lv_obj_set_style_text_align(job->text, LV_TEXT_ALIGN_CENTER, 0);
  lv_obj_center(job->text);
  job->cross = box(job->screen);
  lv_obj_set_size(job->cross, 41, 41);
  for (int i = 0; i < 2; i++) {
    lv_obj_t *line = box(job->cross);
    lv_obj_set_size(line, i ? 41 : 3, i ? 3 : 41);
    lv_obj_set_style_bg_opa(line, LV_OPA_COVER, 0);
    lv_obj_set_style_bg_color(line, accentLight(), 0);
    lv_obj_center(line);
  }
  place(0);
  job->timer = lv_timer_create(touchStep, 8, nullptr);
}

// --- First start --------------------------------------------------------------------------

namespace {
enum class Step : uint8_t { Language, Welcome, Name, Clock, Measurement, Look, Sound, Connections, Done, COUNT };
}

static void setupPage(Step step);

static void setupBody(Step step, lv_obj_t *s, lv_obj_t *c, Action &leave, Action again) {
  Settings now = settings::get();
  auto change = [](const char *key, int v) {
    JsonDocument d;
    d.set(v);
    settings::set(key, d.as<JsonVariantConst>());
  };
  auto spaced = [](lv_obj_t *card) {
    lv_obj_set_style_pad_ver(card, 12, 0);
    lv_obj_set_style_pad_row(card, 10, 0);
    return card;
  };
  auto centered = [c] {
    lv_obj_set_flex_align(c, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
  };
  auto text = [c](S t) { lv_obj_set_style_text_align(paragraph(c, T(t)), LV_TEXT_ALIGN_CENTER, 0); };

  switch (step) {
    case Step::Language: {
      lv_obj_set_style_pad_row(c, 8, 0);
      for (int i = 0; i < LANGUAGES; i++) {
        lv_obj_t *b = button(c, nullptr, LANGUAGE_NAMES[i], i == now.language ? Kind::Primary : Kind::Plain, [i, s] {
          settings::edit([i](Settings &x) { x.language = i; });
          setLanguage(i);
          format::configure(settings::get().unit, i);
          lv_obj_delete_async(s);
          setupPage(Step::Welcome);
        });
        lv_obj_set_width(b, lv_pct(100));
      }
      break;
    }
    case Step::Welcome:
      centered();
      lv_obj_set_style_text_color(icon(c, ICON_RADIATION, &icons_48), accentLight(), 0);
      label(c, "GeigerOS", &font_title);
      text(S::SetupInfo);
      text(S::NotDosimeter);
      break;
    case Step::Name: {
      auto field = std::make_shared<lv_obj_t *>();
      leave = [field] { forms::saveName(*field); };
      *field = forms::nameInput(c, s, [s, leave] {
        leave();
        lv_obj_delete_async(s);
        setupPage(Step::Clock);
      });
      paragraph(c, T(S::NameInfo));
      break;
    }
    case Step::Clock: leave = forms::dateTime(c); break;
    case Step::Measurement: {
      lv_obj_t *k = spaced(card(c));
      label(k, T(S::Unit));
      segments(k, { "Sievert", "Rem" }, now.unit, [change, again, now](int i) {
        change("unit", i);
        format::configure(i, now.language);
        again();
      });
      label(k, T(S::Tube));
      segments(k, { T(S::Internal), T(S::External) }, now.input, [change](int i) { change("input", i); });
      forms::alarmLimits(spaced(card(c)));
      break;
    }
    case Step::Look: {
      lv_obj_t *k = spaced(card(c));
      forms::accentColors(k, again);
      forms::mainViews(k);
      forms::brightness(card(c));
      break;
    }
    case Step::Sound: {
      lv_obj_t *k = card(c);
      switchRow(k, ICON_VOLUME, T(S::Clicks), now.sound, [change](bool on) { change("sound", on); });
      switchRow(k, ICON_BULB, T(S::StatusLight), now.led, [change](bool on) { change("led", on); });
      switchRow(k, ICON_LEAF, T(S::PowerSave), now.powerSave, [change](bool on) { change("save", on); });
      break;
    }
    case Step::Connections: {
      lv_obj_t *k = card(c);
      switchRow(k, ICON_BLUETOOTH, T(S::Bluetooth), now.ble, [change](bool on) { change("ble", on); });
      switchRow(k, ICON_WIFI, (String(T(S::Wifi)) + ": " + T(S::OwnNetwork)).c_str(), now.wifi == 1, [](bool on) {
        settings::edit([on](Settings &x) { x.wifi = on ? 1 : 0; });
      });
      paragraph(c, T(S::ConnectInfo));
      valueRow(card(c), T(S::Bluetooth), board::deviceName().c_str());
      break;
    }
    case Step::Done:
      centered();
      lv_obj_set_style_text_color(icon(c, ICON_CHECK, &icons_48), rgb(GOOD), 0);
      label(c, now.name.c_str(), &font_title);
      text(S::WelcomeText);
      leave = [] { settings::edit([](Settings &x) { x.setupDone = true; }); };
      break;
    case Step::COUNT: break;
  }
}

static void setupPage(Step step) {
  static const S TITLES[] = { S::Language, S::Welcome, S::DeviceName, S::DateTime, S::Measurement, S::Look, S::SoundAlarm, S::Connections, S::AllSet };
  lv_obj_t *s = fullScreen();
  auto go = [s](Step next) {
    lv_obj_delete_async(s);
    if (next != Step::COUNT) setupPage(next);
  };

  lv_obj_t *head = row(s, 6);
  lv_obj_set_size(head, WIDTH, 48);
  lv_obj_set_style_pad_hor(head, 10, 0);
  if (step != Step::Language) {
    lv_obj_t *b = box(head);
    lv_obj_set_size(b, 40, 44);
    lv_obj_center(icon(b, ICON_BACK, &icons_16));
    onTap(b, [go, step] { go((Step)((int)step - 1)); });
  } else {
    lv_obj_t *globe = icon(head, ICON_GLOBE);
    lv_obj_set_style_text_color(globe, accentLight(), 0);
    lv_obj_set_width(globe, 40);
    lv_obj_set_style_text_align(globe, LV_TEXT_ALIGN_CENTER, 0);
  }
  lv_obj_t *t = label(head, T(TITLES[(int)step]), &font_title);
  lv_obj_set_flex_grow(t, 1);
  lv_label_set_long_mode(t, LV_LABEL_LONG_MODE_DOTS);
  lv_obj_set_height(t, 28);
  label(head, (String((int)step + 1) + " / " + (int)Step::COUNT).c_str(), &font_small, MUTED);

  lv_obj_t *bar = lv_bar_create(s);
  lv_obj_set_size(bar, WIDTH - 2 * MARGIN, 4);
  lv_obj_set_pos(bar, MARGIN, 50);
  lv_bar_set_range(bar, 0, (int)Step::COUNT);
  lv_obj_set_style_bg_color(bar, rgb(LINE), 0);
  lv_obj_set_style_bg_opa(bar, LV_OPA_COVER, 0);
  lv_obj_set_style_bg_color(bar, accentLight(), LV_PART_INDICATOR);
  static int shown = 0;
  lv_bar_set_value(bar, shown, LV_ANIM_OFF);
  shown = (int)step + 1;
  lv_obj_set_style_anim_duration(bar, 300, 0);
  lv_bar_set_value(bar, shown, LV_ANIM_ON);

  constexpr int TOP = 66;
  bool typing = step == Step::Name, buttonBelow = step != Step::Language;
  lv_obj_t *c = column(s, 12);
  lv_obj_set_pos(c, 0, TOP);
  lv_obj_set_size(c, WIDTH, HEIGHT - TOP - (buttonBelow ? 68 : 0) - (typing ? forms::KEYBOARD_HEIGHT : 0));
  lv_obj_set_style_pad_hor(c, step == Step::Welcome || step == Step::Done ? 28 : MARGIN, 0);
  lv_obj_add_flag(c, LV_OBJ_FLAG_SCROLLABLE);
  lv_obj_set_scroll_dir(c, LV_DIR_VER);
  lv_obj_set_scrollbar_mode(c, LV_SCROLLBAR_MODE_OFF);
  Action leave;
  setupBody(step, s, c, leave, [go, step] { go(step); });
  if (!buttonBelow) return;
  lv_obj_t *next = button(s, step == Step::Done ? ICON_CHECK : nullptr, T(step == Step::Done ? S::Start : S::Continue), Kind::Primary, [go, step, leave] {
    if (leave) leave();
    go((Step)((int)step + 1));
  });
  lv_obj_set_width(next, WIDTH - 2 * MARGIN);
  lv_obj_align(next, LV_ALIGN_BOTTOM_MID, 0, -10 - (typing ? forms::KEYBOARD_HEIGHT : 0));
}

void runSetup() {
  setupPage(Step::Language);
}

}  // namespace ui
