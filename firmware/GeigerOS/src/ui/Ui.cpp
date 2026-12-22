// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "Ui.h"

#include <vector>

#include "../app/Settings.h"
#include "../app/Tasks.h"
#include "../app/Updater.h"
#include "../core/Version.h"
#include "../hal/Board.h"
#include "../hal/Clock.h"
#include "../hal/Panel.h"
#include "../net/Ble.h"
#include "../net/Web.h"
#include "Format.h"
#include "Lvgl.h"

using namespace theme;

#ifdef GMZ_DEBUG
#define MEM(s) Serial.printf("%-9s %6u free, block %u\n", s, (unsigned)esp_get_free_heap_size(), (unsigned)heap_caps_get_largest_free_block(MALLOC_CAP_8BIT))
#else
#define MEM(s)
#endif

namespace ui {

struct Page {
  String title;  // empty: one of the main pages
  S key;
  bool translated;
  Build build;
  Update update;
  int scroll = 0;
};

static lv_obj_t *statusBar, *content, *tabs;
static lv_obj_t *stTime, *stIcons, *stBattery, *stPercent;
static std::vector<Page> stack;
static int tab;
static uint32_t seenSettings;
static Settings applied;
static bool screenOff, locked;
static bool wantRebuild;

// Things on top
static lv_obj_t *quick, *alarmBox, *alarmValue, *codeBox, *updateBox, *updateBar, *updateText, *lockBox, *toastBox;
static uint32_t shownCode;
static uint32_t toastUntil;
static updater::State shownUpdate = updater::State::Idle;

// --- Layout --------------------------------------------------------------------

static void buildFrame() {
  lv_obj_t *screen = lv_screen_active();
  lv_obj_remove_style_all(screen);
  lv_obj_set_style_bg_color(screen, rgb(BACKGROUND), 0);
  lv_obj_set_style_bg_opa(screen, LV_OPA_COVER, 0);
  lv_obj_remove_flag(screen, LV_OBJ_FLAG_SCROLLABLE);

  statusBar = row(screen, 8);
  lv_obj_set_size(statusBar, WIDTH, STATUS_HEIGHT);
  lv_obj_set_style_pad_hor(statusBar, 14, 0);
  lv_obj_set_ext_click_area(statusBar, 6);
  stTime = label(statusBar, "", &font_small);
  lv_obj_set_flex_grow(stTime, 1);
  stIcons = icon(statusBar, "", &icons_16);
  lv_obj_set_style_text_letter_space(stIcons, 6, 0);
  lv_obj_set_style_text_color(stIcons, rgb(MUTED), 0);
  stPercent = label(statusBar, "", &font_small);
  stBattery = icon(statusBar, ICON_BAT_FULL, &icons_16);

  content = box(screen);
  lv_obj_set_pos(content, 0, STATUS_HEIGHT);

  tabs = row(screen, 0);
  lv_obj_set_size(tabs, WIDTH, TABS_HEIGHT);
  lv_obj_set_pos(tabs, 0, HEIGHT - TABS_HEIGHT);
  static const char *const ICONS[] = { ICON_GAUGE, ICON_CHART, ICON_PERSON, ICON_STOPWATCH, ICON_SLIDERS };
  for (int i = 0; i < 5; i++) {
    lv_obj_t *t = box(tabs);
    lv_obj_set_size(t, WIDTH / 5, TABS_HEIGHT);
    lv_obj_t *pill = box(t);
    lv_obj_set_size(pill, 54, 38);
    lv_obj_set_style_radius(pill, 19, 0);
    lv_obj_center(pill);
    lv_obj_t *symbol = icon(pill, ICONS[i]);
    lv_obj_center(symbol);
    onTap(t, [i] {
      if (stack.size() == 1 && tab == i) return;
      tab = i;
      home();
    });
  }
}

static void colorTabs() {
  for (int i = 0; i < 5; i++) {
    lv_obj_t *pill = lv_obj_get_child(lv_obj_get_child(tabs, i), 0);
    bool on = i == tab;
    lv_obj_set_style_bg_color(pill, accent(), 0);
    lv_obj_set_style_bg_opa(pill, on ? LV_OPA_COVER : LV_OPA_TRANSP, 0);
    lv_obj_set_style_text_color(lv_obj_get_child(pill, 0), on ? lv_color_white() : rgb(MUTED), 0);
  }
}

static void showPage() {
  Page &p = stack.back();
  bool main = stack.size() == 1;
  gfx::setScrollArea(nullptr);
  lv_obj_clean(content);
  lv_obj_set_size(content, WIDTH, main ? PAGE_HEIGHT : HEIGHT - STATUS_HEIGHT);
  show(tabs, main);
  colorTabs();
  p.update = nullptr;
  if (main) {
    p.build(content);
    lv_obj_t *list = lv_obj_get_child(content, 0);
    if (p.scroll && list) {
      lv_obj_update_layout(list);
      lv_obj_scroll_to_y(list, p.scroll, LV_ANIM_OFF);
    }
    return;
  }

  lv_obj_t *head = row(content, 4);
  lv_obj_set_size(head, WIDTH, 46);
  lv_obj_set_style_pad_hor(head, 6, 0);
  lv_obj_t *b = box(head);
  lv_obj_set_size(b, 44, 44);
  lv_obj_set_style_radius(b, 22, 0);
  lv_obj_set_style_bg_color(b, rgb(RAISED), LV_STATE_PRESSED);
  lv_obj_set_style_bg_opa(b, LV_OPA_COVER, LV_STATE_PRESSED);
  lv_obj_center(icon(b, ICON_BACK, &icons_16));
  onTap(b, back);
  lv_obj_t *t = label(head, p.translated ? T(p.key) : p.title.c_str(), &font_title);
  lv_obj_set_flex_grow(t, 1);
  lv_label_set_long_mode(t, LV_LABEL_LONG_MODE_DOTS);
  lv_obj_set_height(t, 28);

  lv_obj_t *body = column(content, 12);
  lv_obj_set_pos(body, 0, 46);
  lv_obj_set_size(body, WIDTH, HEIGHT - STATUS_HEIGHT - 46);
  lv_obj_set_style_pad_hor(body, MARGIN, 0);
  lv_obj_set_style_pad_top(body, 4, 0);
  lv_obj_set_style_pad_bottom(body, 20, 0);
  lv_obj_add_flag(body, LV_OBJ_FLAG_SCROLLABLE);
  lv_obj_add_flag(body, LV_OBJ_FLAG_CLICKABLE);
  lv_obj_set_scroll_dir(body, LV_DIR_VER);
  lv_obj_set_scrollbar_mode(body, LV_SCROLLBAR_MODE_ACTIVE);
  lv_obj_set_style_width(body, 4, LV_PART_SCROLLBAR);
  lv_obj_set_style_bg_color(body, rgb(LINE), LV_PART_SCROLLBAR);
  lv_obj_set_style_bg_opa(body, LV_OPA_COVER, LV_PART_SCROLLBAR);
  p.build(body);
  if (p.scroll) {
    lv_obj_update_layout(body);
    lv_obj_scroll_to_y(body, p.scroll, LV_ANIM_OFF);
  }
  gfx::setScrollArea(body);
}

static void rememberScroll() {
  // The main pages consist of one object, all others of the title and the scrolling part
  lv_obj_t *part = lv_obj_get_child(content, stack.size() > 1 ? 1 : 0);
  if (part && lv_obj_has_flag(part, LV_OBJ_FLAG_SCROLLABLE)) stack.back().scroll = lv_obj_get_scroll_y(part);
}

static void push(Page p) {
  rememberScroll();
  stack.push_back(std::move(p));
  showPage();
}

void open(S title, Build build, Update update) {
  push({ "", title, true, std::move(build), std::move(update) });
}

void openTitled(String title, Build build, Update update) {
  push({ std::move(title), S::Ok, false, std::move(build), std::move(update) });
}

void setUpdate(Update update) {
  stack.back().update = std::move(update);
  if (stack.back().update) stack.back().update();
}

void back() {
  if (stack.size() <= 1) return;
  stack.pop_back();
  showPage();
}

void rebuild() {
  wantRebuild = true;  // not at once: the caller usually is an event of an object on this page
}

void home() {
  static const Build PAGES[] = { buildMeasure, buildHistory, buildDosimeter, buildCount, buildMenu };
  stack.clear();
  stack.push_back({ "", S::Ok, false, PAGES[tab], nullptr });
  showPage();
}

// --- Dialogs -------------------------------------------------------------------

static lv_obj_t *shade(lv_obj_t *parent) {  // darkens the page and catches all touches
  lv_obj_t *o = box(parent);
  lv_obj_set_size(o, WIDTH, HEIGHT);
  lv_obj_set_style_bg_color(o, lv_color_black(), 0);
  lv_obj_set_style_bg_opa(o, LV_OPA_80, 0);
  lv_obj_add_flag(o, LV_OBJ_FLAG_CLICKABLE);
  return o;
}

static lv_obj_t *dialog(lv_obj_t *parent) {
  lv_obj_t *c = card(parent);
  lv_obj_set_width(c, WIDTH - 32);
  lv_obj_set_style_pad_all(c, 20, 0);
  lv_obj_set_style_pad_row(c, 14, 0);
  lv_obj_set_style_bg_color(c, rgb(RAISED), 0);
  lv_obj_set_style_radius(c, 24, 0);
  lv_obj_center(c);
  return c;
}

static lv_obj_t *buttonsOf(lv_obj_t *d) {
  lv_obj_t *r = row(d, 10);
  lv_obj_set_width(r, lv_pct(100));
  return r;
}

static void grow(lv_obj_t *b) {
  lv_obj_set_flex_grow(b, 1);
  lv_obj_set_style_pad_hor(b, 6, 0);
}

void ask(S title, S text, S confirm, Kind kind, Action action) {
  lv_obj_t *s = shade(lv_layer_top());
  lv_obj_t *d = dialog(s);
  heading(d, T(title));
  paragraph(d, T(text));
  lv_obj_t *r = buttonsOf(d);
  lv_obj_t *no = button(r, nullptr, T(S::Cancel), Kind::Plain, [s] { lv_obj_delete_async(s); });
  lv_obj_set_style_bg_color(no, rgb(LINE), 0);
  grow(no);
  grow(button(r, nullptr, T(confirm), kind, [s, action] {
    lv_obj_delete_async(s);
    action();
  }));
}

void info(S title, S text) {
  lv_obj_t *s = shade(lv_layer_top());
  lv_obj_t *d = dialog(s);
  heading(d, T(title));
  paragraph(d, T(text));
  grow(button(buttonsOf(d), nullptr, T(S::Ok), Kind::Primary, [s] { lv_obj_delete_async(s); }));
}

void toast(const char *text) {
  if (toastBox) lv_obj_delete(toastBox);
  toastBox = box(lv_layer_top());
  lv_obj_set_style_bg_color(toastBox, rgb(LINE), 0);
  lv_obj_set_style_bg_opa(toastBox, LV_OPA_COVER, 0);
  lv_obj_set_style_radius(toastBox, 18, 0);
  lv_obj_set_style_pad_hor(toastBox, 18, 0);
  lv_obj_set_style_pad_ver(toastBox, 9, 0);
  label(toastBox, text, &font_small);
  lv_obj_align(toastBox, LV_ALIGN_BOTTOM_MID, 0, -76);
  toastUntil = millis() + 2200;
}

// --- Quick panel -----------------------------------------------------------------

void closeQuickPanel() {
  if (quick) lv_obj_delete_async(quick);
  quick = nullptr;
}

static void setBool(const char *key, bool v) {
  JsonDocument d;
  d.set(v);
  settings::set(key, d.as<JsonVariantConst>());
}

static void setNumber(const char *key, float v) {
  JsonDocument d;
  d.set(v);
  settings::set(key, d.as<JsonVariantConst>());
}

static void tile(lv_obj_t *parent, const char *symbol, const char *name, bool on, bool toggles, std::function<void(bool)> change) {
  lv_obj_t *c = column(parent, 4);
  lv_obj_set_size(c, 68, 76);
  lv_obj_set_flex_align(c, LV_FLEX_ALIGN_START, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
  lv_obj_t *b = box(c);
  lv_obj_set_size(b, 52, 52);
  lv_obj_set_style_radius(b, 26, 0);
  lv_obj_set_style_bg_opa(b, LV_OPA_COVER, 0);
  lv_obj_set_style_bg_color(b, rgb(LINE), 0);
  lv_obj_set_style_bg_color(b, accent(), LV_STATE_CHECKED);
  lv_obj_set_style_bg_color(b, accentLight(), LV_STATE_PRESSED);
  lv_obj_set_state(b, LV_STATE_CHECKED, on);
  lv_obj_center(icon(b, symbol));
  lv_obj_t *l = label(c, name, &font_small, MUTED);
  lv_label_set_long_mode(l, LV_LABEL_LONG_MODE_CLIP);
  lv_obj_set_style_max_width(l, 72, 0);
  onTap(b, [b, toggles, change] {
    bool now = !lv_obj_has_state(b, LV_STATE_CHECKED);
    if (toggles) lv_obj_set_state(b, LV_STATE_CHECKED, now);
    change(now);
  });
}

static void openQuickPanel() {
  if (quick || locked) return;
  Settings s = settings::get();
  quick = shade(lv_layer_top());
  onTap(quick, closeQuickPanel);
  lv_obj_t *p = card(quick);
  lv_obj_set_width(p, WIDTH - 12);
  lv_obj_align(p, LV_ALIGN_TOP_MID, 0, 6);
  lv_obj_set_style_bg_color(p, rgb(RAISED), 0);
  lv_obj_set_style_radius(p, 26, 0);
  lv_obj_set_style_pad_all(p, 14, 0);
  lv_obj_set_style_pad_row(p, 6, 0);
  lv_obj_add_flag(p, LV_OBJ_FLAG_CLICKABLE);

  lv_obj_t *head = row(p, 8);
  lv_obj_set_width(head, lv_pct(100));
  lv_obj_set_style_pad_bottom(head, 6, 0);
  lv_obj_t *name = label(head, s.name.c_str());
  lv_obj_set_flex_grow(name, 1);
  lv_label_set_long_mode(name, LV_LABEL_LONG_MODE_DOTS);
  lv_obj_set_height(name, 22);
  if (rtc::valid()) label(head, rtc::format(rtc::now(), "%d.%m.%Y").c_str(), &font_small, MUTED);

  lv_obj_t *g = row(p, 2);
  lv_obj_set_width(g, lv_pct(100));
  lv_obj_set_flex_flow(g, LV_FLEX_FLOW_ROW_WRAP);
  lv_obj_set_style_pad_row(g, 8, 0);
  tile(g, ICON_VOLUME, T(S::Sound), s.sound, true, [](bool on) { setBool("sound", on); });
  tile(g, ICON_BULB, T(S::Light), s.led, true, [](bool on) { setBool("led", on); });
  tile(g, ICON_BLUETOOTH, "BT", s.ble, true, [](bool on) { setBool("ble", on); });
  tile(g, ICON_WIFI, T(S::Wifi), s.wifi != 0, true, [](bool on) {
    settings::edit([on](Settings &x) { x.wifi = on ? (x.ssid.length() ? 2 : 1) : 0; });
    if (on) {
      closeQuickPanel();
      openWifi();
    }
  });
  tile(g, ICON_ATOM, T(s.input ? S::External : S::Internal), s.input, true, [](bool on) {
    setNumber("input", on);
    closeQuickPanel();
    toast(T(on ? S::External : S::Internal));
  });
  tile(g, ICON_LEAF, "Eco", s.powerSave, true, [](bool on) { setBool("save", on); });
  tile(g, ICON_ROTATE, T(S::Rotate), s.flipped, true, [](bool on) {
    setBool("flip", on);
    closeQuickPanel();
  });
  tile(g, ICON_LOCK, T(S::Lock), false, false, [](bool) {
    closeQuickPanel();
    lock(true);
  });

  lv_obj_t *slider = sliderRow(p, T(S::Brightness), 5, 100, s.brightness, [](int v) { return String(v) + " %"; },
                               [](int v, bool done) {
                                 board::backlight(v);
                                 if (done) setNumber("bright", v);
                               });
  (void)slider;

  lv_obj_t *r = buttonsOf(p);
  auto power = [&](const char *symbol, Kind kind, Action a) {
    grow(button(r, symbol, nullptr, kind, a));
  };
  power(ICON_MOON, Kind::Plain, [] {
    closeQuickPanel();
    ask(S::Standby, S::StandbyAsk, S::Standby, Kind::Primary, standby);
  });
  power(ICON_RESTART, Kind::Plain, [] {
    settings::saveIfNeeded(true);
    board::restart();
  });
  power(ICON_POWER, Kind::Danger, [] {
    closeQuickPanel();
    ask(S::PowerOff, S::PowerOffAsk, S::PowerOff, Kind::Danger, powerOff);
  });
  for (int i = 0; i < 2; i++) lv_obj_set_style_bg_color(lv_obj_get_child(r, i), rgb(LINE), 0);
}

// --- Power -------------------------------------------------------------------------

static void farewell(const char *text) {
  lv_obj_t *s = shade(lv_layer_sys());
  lv_obj_set_style_bg_opa(s, LV_OPA_COVER, 0);
  lv_obj_t *c = column(s, 18);
  lv_obj_set_flex_align(c, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
  lv_obj_set_style_text_color(icon(c, ICON_RADIATION, &icons_48), accentLight(), 0);
  label(c, "GeigerOS", &font_title);
  if (text) {
    lv_obj_t *t = paragraph(c, text);
    lv_obj_set_width(t, 240);
    lv_obj_set_style_text_align(t, LV_TEXT_ALIGN_CENTER, 0);
  }
  lv_obj_center(c);
  lv_refr_now(nullptr);
}

void powerOff() {
  bool usb = board::charging();
  farewell(usb ? T(S::Unplug) : nullptr);
  settings::saveIfNeeded(true);
  delay(usb ? 3500 : 900);
  board::powerOff();
}

void standby() {
  farewell(T(S::Standby));
  settings::saveIfNeeded(true);
  delay(700);
  board::standby();
}

void lock(bool on) {
  locked = on;
  if (!on) {
    if (lockBox) lv_obj_delete_async(lockBox);
    lockBox = nullptr;
    return;
  }
  if (lockBox) return;
  lockBox = box(lv_layer_top());
  lv_obj_set_size(lockBox, WIDTH, HEIGHT);
  lv_obj_add_flag(lockBox, LV_OBJ_FLAG_CLICKABLE);
  lv_obj_t *b = row(lockBox, 10);
  lv_obj_set_size(b, WIDTH - 24, 50);
  lv_obj_align(b, LV_ALIGN_BOTTOM_MID, 0, -6);
  lv_obj_set_style_radius(b, 25, 0);
  lv_obj_set_style_bg_color(b, rgb(RAISED), 0);
  lv_obj_set_style_bg_opa(b, LV_OPA_COVER, 0);
  lv_obj_set_style_bg_color(b, accent(), LV_STATE_PRESSED);
  lv_obj_set_flex_align(b, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
  icon(b, ICON_LOCK, &icons_16);
  label(b, T(S::HoldToUnlock));
  onHold(b, [] { lock(false); });
}

// --- Periodic work -------------------------------------------------------------------

static void updateStatus(const Live &l) {
  setText(stTime, rtc::valid() ? rtc::format(rtc::now(), applied.time12 ? "%I:%M %p" : "%H:%M") : String("--:--"));

  String icons;
  if (l.alarm) icons += ICON_BELL;
  if (!applied.sound) icons += ICON_MUTE;
  if (l.sd == storage::State::Mounted) icons += ICON_SDCARD;
  if (web::running()) icons += ICON_WIFI;
  if (ble::connected()) icons += ICON_BLUETOOTH;
  setText(stIcons, icons);
  setColor(stIcons, l.alarm ? rgb(BAD) : ble::connected() || web::clients() ? accentLight() : rgb(MUTED));

  const char *b = l.charging ? ICON_BOLT : l.battery > 85 ? ICON_BAT_FULL : l.battery > 60 ? ICON_BAT_3 : l.battery > 35 ? ICON_BAT_2 : l.battery > 12 ? ICON_BAT_1 : ICON_BAT_0;
  setText(stBattery, b);
  setColor(stBattery, l.charging ? rgb(GOOD) : l.battery <= 12 ? rgb(BAD) : rgb(TEXT));
  setText(stPercent, String(l.battery) + " %");
}

static void updateAlarm(const Live &l) {
  bool wanted = l.alarm && !l.silenced;
  if (!wanted) {
    if (alarmBox) lv_obj_delete(alarmBox);
    alarmBox = nullptr;
    return;
  }
  if (!alarmBox) {
    alarmBox = row(lv_layer_top(), 12);
    lv_obj_set_size(alarmBox, WIDTH - 12, 76);
    lv_obj_align(alarmBox, LV_ALIGN_TOP_MID, 0, 6);
    lv_obj_set_style_bg_color(alarmBox, rgb(0xC4283C), 0);
    lv_obj_set_style_bg_opa(alarmBox, LV_OPA_COVER, 0);
    lv_obj_set_style_radius(alarmBox, 24, 0);
    lv_obj_set_style_pad_hor(alarmBox, 14, 0);
    lv_obj_add_flag(alarmBox, LV_OBJ_FLAG_CLICKABLE);
    icon(alarmBox, ICON_RADIATION);
    lv_obj_t *c = column(alarmBox, 2);
    lv_obj_set_flex_grow(c, 1);
    lv_obj_t *t = label(c, T(S::AlarmTitle));
    lv_label_set_long_mode(t, LV_LABEL_LONG_MODE_DOTS);
    lv_obj_set_size(t, lv_pct(100), 22);
    alarmValue = label(c, "", &font_small);
    lv_label_set_long_mode(alarmValue, LV_LABEL_LONG_MODE_DOTS);
    lv_obj_set_size(alarmValue, lv_pct(100), 18);
    lv_obj_t *b = button(alarmBox, ICON_BELL_OFF, nullptr, Kind::Plain, device::silenceAlarm);
    lv_obj_set_style_bg_color(b, rgb(0x7A1523), 0);
  }
  setText(alarmValue, l.level >= Level::Alarm ? format::withUnit(format::rate(l.rate)) : String(T(S::AlarmDoseText)));
}

static void updateCode() {
  uint32_t pairing = ble::pairingCode();
  uint32_t code = pairing ? pairing : web::pin();
  if (code == shownCode) return;
  shownCode = code;
  if (codeBox) lv_obj_delete(codeBox);
  codeBox = nullptr;
  if (!code) return;
  closeQuickPanel();
  codeBox = shade(lv_layer_top());
  lv_obj_t *d = dialog(codeBox);
  lv_obj_set_flex_align(d, LV_FLEX_ALIGN_START, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
  lv_obj_set_style_text_color(icon(d, pairing ? ICON_BLUETOOTH : ICON_WIFI), accentLight(), 0);
  lv_obj_t *t = paragraph(d, T(pairing ? S::PairingCode : S::WebPin), TEXT);
  lv_obj_set_style_text_align(t, LV_TEXT_ALIGN_CENTER, 0);
  char text[12];
  snprintf(text, sizeof(text), "%03u %03u", (unsigned)(code / 1000), (unsigned)(code % 1000));
  label(d, text, &font_huge);
  grow(button(buttonsOf(d), nullptr, T(S::Cancel), Kind::Plain, [pairing] {
    if (pairing) ble::cancelPairing();
    else web::hidePin();
  }));
  lv_obj_set_style_bg_color(lv_obj_get_child(lv_obj_get_child(d, -1), 0), rgb(LINE), 0);
}

static void updateProgress() {
  updater::Status u = updater::status();
  if (u.state != shownUpdate) {
    shownUpdate = u.state;
    if (updateBox) lv_obj_delete(updateBox);
    updateBox = nullptr;
    if (u.state == updater::State::Idle) return;
    closeQuickPanel();
    updateBox = shade(lv_layer_top());
    lv_obj_t *d = dialog(updateBox);
    bool failed = u.state == updater::State::Failed;
    heading(d, T(failed ? S::UpdateFailed : S::Updating));
    if (failed) {
      S why = u.error == PackageError::NotAPackage ? S::ErrPackage : u.error == PackageError::WrongModel ? S::ErrModel
              : u.error == PackageError::WrongRevision ? S::ErrRevision : u.error == PackageError::TooBig ? (updater::layoutOk() ? S::ErrPackage : S::ErrLayout)
              : u.error == PackageError::BadChecksum ? S::ErrChecksum : S::ErrTransfer;
      paragraph(d, T(why));
      grow(button(buttonsOf(d), nullptr, T(S::Ok), Kind::Primary, updater::clear));
      return;
    }
    label(d, (String("GeigerOS ") + u.version).c_str(), &font_text, MUTED);
    updateBar = lv_bar_create(d);
    lv_obj_set_size(updateBar, lv_pct(100), 10);
    lv_bar_set_range(updateBar, 0, 1000);
    lv_obj_set_style_bg_color(updateBar, rgb(LINE), 0);
    lv_obj_set_style_bg_opa(updateBar, LV_OPA_COVER, 0);
    lv_obj_set_style_bg_color(updateBar, accentLight(), LV_PART_INDICATOR);
    updateText = label(d, "", &font_number);
    paragraph(d, T(u.state == updater::State::Done ? S::UpdateDone : S::DontSwitchOff));
  }
  if (updateBox && u.size && u.state != updater::State::Failed) {
    int promille = (uint64_t)u.position * 1000 / u.size;
    if (lv_bar_get_value(updateBar) != promille) lv_bar_set_value(updateBar, promille, LV_ANIM_OFF);
    setText(updateText, String(promille / 10) + " %");
  }
}

static void applySettings() {
  uint32_t v = settings::version();
  if (v == seenSettings) return;
  bool first = seenSettings == 0;
  seenSettings = v;
  Settings s = settings::get();
  setLanguage(s.language);
  setAccent(s.accent);
  format::configure(s.unit, s.language);
  if (first || s.flipped != applied.flipped) gfx::setFlipped(s.flipped);
  if (first || s.powerSave != applied.powerSave) setCpuFrequencyMhz(s.powerSave ? 160 : 240);
  if (!first && (s.language != applied.language || s.accent != applied.accent || s.unit != applied.unit || s.view != applied.view || s.input != applied.input || s.tube != applied.tube)) rebuild();
  applied = s;
}

static void updateBacklight() {
  uint32_t timeout = applied.timeout * 60000UL;
  if (applied.powerSave && (timeout == 0 || timeout > 60000)) timeout = 60000;
  bool important = shownCode || shownUpdate != updater::State::Idle || alarmBox;
  bool off = timeout && gfx::idleTime() > timeout && !important;
  if (off != screenOff) {
    screenOff = off;
    if (!off) gfx::swallowTouch();  // the first touch only wakes the display
    if (off) closeQuickPanel();
  }
  static int shown = -1;
  int level = off ? 0 : applied.powerSave ? min<int>(applied.brightness, 40) : applied.brightness;
  if (level != shown && !quick) {
    shown = level;
    board::backlight(level);
  }
}

static void refresh(lv_timer_t *) {
  applySettings();
  if (toastBox && (int32_t)(millis() - toastUntil) > 0) {
    lv_obj_delete(toastBox);
    toastBox = nullptr;
  }
  updateBacklight();
  updateCode();
  updateProgress();
  if (screenOff) return;  // saves power, nobody sees it
  if (wantRebuild) {
    wantRebuild = false;
    rememberScroll();
    showPage();
  }
  Live l = device::live();
  updateStatus(l);
  updateAlarm(l);
  if (!stack.empty() && stack.back().update) {
    Update u = stack.back().update;  // the page may be replaced meanwhile
    u();
  }
}

static void start() {
  MEM("boot end");
  buildFrame();
  MEM("frame");
  onTap(statusBar, openQuickPanel);
  home();
  MEM("page");
  lv_timer_create(refresh, 200, nullptr);
  refresh(nullptr);
  if (!settings::get().touch.valid()) runTouchCalibration([] { runSetup(); });
  else if (!settings::get().setupDone) runSetup();
  if (!updater::layoutOk()) info(S::Update, S::ErrLayout);
}

void begin() {
  applySettings();
  theme::begin();
  lv_obj_set_style_bg_color(lv_screen_active(), rgb(BACKGROUND), 0);
  showBoot(start);
}

void loop() {
  gfx::loop();
}

}  // namespace ui
