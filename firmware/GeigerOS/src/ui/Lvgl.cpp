// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "Lvgl.h"

#include <display/lv_display_private.h>
#include <lvgl.h>

#include "../app/Tasks.h"
#include "../hal/Panel.h"

namespace gfx {

// LVGL draws into one buffer on core 1 while core 0 sends the other one to the display.
static constexpr int LINES = 16, LINES_COMPACT = 6;

enum class Job : uint8_t { Draw, ScrollArea, Scroll, Flip, Show };

struct Transfer {
  Job job;
  int16_t x, y, w, h;
  const uint16_t *pixels;
};

static lv_display_t *display;
static lv_indev_t *input;
static bool moved;
static QueueHandle_t transfers;
static void (*captureSink)(int, int, int, int, const uint16_t *);
static void (*scrollSink)(int, int, int);
static volatile bool ignoring;
static int fakeX, fakeY;
static uint32_t fakeSince, fakeUntil;
static int fakeToY;
static uint32_t frames;
static volatile int wantedLines = LINES, usedLines = LINES;

static void sender(void *) {
  Transfer t;
  for (;;) {
    xQueueReceive(transfers, &t, portMAX_DELAY);
    switch (t.job) {
      case Job::Draw:
        panel::draw(t.x, t.y, t.w, t.h, t.pixels);
        lv_display_flush_ready(display);
        break;
      case Job::ScrollArea:
        if (t.x) panel::blank(true);  // the picture in the memory has another order of rows
        panel::setScrollArea(t.y, t.h);
        break;
      case Job::Scroll: panel::setScroll(t.y); break;
      case Job::Flip:
        panel::setFlipped(t.x);
        panel::setScrollArea(t.y, t.h);
        break;
      case Job::Show: panel::blank(false); break;
    }
  }
}

// --- Scrolling --------------------------------------------------------------------

static lv_obj_t *scrolled;
static int areaTop = 0, areaHeight = panel::HEIGHT, offset = 0;
static int lastScroll;
static bool offsetChanged, blanked, replaceNext;
static lv_area_t strip;

static void send(Job job, int x, int y, int h) {
  Transfer t = { job, (int16_t)x, (int16_t)y, 0, (int16_t)h, nullptr };
  xQueueSend(transfers, &t, portMAX_DELAY);
}

static bool isArea(const lv_area_t *a) {
  return a->x1 == 0 && a->x2 == panel::WIDTH - 1 && a->y1 == areaTop && a->y2 == areaTop + areaHeight - 1;
}

// LVGL calls this right before it marks the whole object as changed
static void onScroll(lv_event_t *) {
  int now = lv_obj_get_scroll_y(scrolled);
  int dy = now - lastScroll;  // positive: the content moves up
  lastScroll = now;
  replaceNext = false;
  // With something on top of the page, moving the picture would move that too
  if (dy == 0 || abs(dy) > areaHeight / 2 || lv_obj_get_child_count(lv_layer_top()) || lv_obj_get_child_count(lv_layer_sys())) return;

  int bottom = areaTop + areaHeight - 1;
  // What had changed before and isn't drawn yet has moved as well
  for (uint32_t i = 0; i < display->inv_p; i++) {
    lv_area_t &a = display->inv_areas[i];
    if (a.y2 < areaTop || a.y1 > bottom) continue;
    if (a.y1 >= areaTop && a.y2 <= bottom) {
      a.y1 = LV_CLAMP(areaTop, a.y1 - dy, bottom);
      a.y2 = LV_CLAMP(areaTop, a.y2 - dy, bottom);
    } else {
      a.y1 = LV_MAX(0, a.y1 - abs(dy));
      a.y2 = LV_MIN(panel::HEIGHT - 1, a.y2 + abs(dy));
    }
  }
  lv_area_t bar = { panel::WIDTH - 10, areaTop, panel::WIDTH - 1, bottom };  // of the scroll bar
  lv_obj_invalidate_area(scrolled, &bar);
  strip = { 0, dy > 0 ? bottom - dy + 1 : areaTop, panel::WIDTH - 1, dy > 0 ? bottom : areaTop - dy - 1 };
  offset = ((offset + dy) % areaHeight + areaHeight) % areaHeight;
  offsetChanged = true;
  replaceNext = true;
}

static void onInvalidate(lv_event_t *e) {
  lv_area_t *a = lv_event_get_invalidated_area(e);
  if (!replaceNext || !isArea(a)) return;
  replaceNext = false;
  *a = strip;
}

void setScrollArea(lv_obj_t *object) {
  scrolled = object;
  if (!object) return;
  lv_obj_update_layout(object);
  lv_area_t a;
  lv_obj_get_coords(object, &a);
  lastScroll = lv_obj_get_scroll_y(object);
  if (!isArea(&a)) {
    if (a.x1 != 0 || a.x2 != panel::WIDTH - 1 || a.y1 < 0 || a.y2 >= panel::HEIGHT) {
      scrolled = nullptr;
      return;
    }
    areaTop = a.y1;
    areaHeight = lv_area_get_height(&a);
    blanked = offset != 0;
    offset = 0;
    offsetChanged = false;
    send(Job::ScrollArea, blanked, areaTop, areaHeight);
    if (scrollSink) scrollSink(areaTop, areaHeight, 0);
    if (blanked) lv_obj_invalidate(lv_screen_active());
  }
  lv_obj_add_event_cb(object, onScroll, LV_EVENT_SCROLL, nullptr);
}

static void flush(lv_display_t *, const lv_area_t *a, uint8_t *pixels) {
  if (offsetChanged) {
    offsetChanged = false;
    send(Job::Scroll, 0, offset, 0);
    if (scrollSink) scrollSink(areaTop, areaHeight, offset);
  }
  Transfer t = { Job::Draw, (int16_t)a->x1, (int16_t)a->y1, (int16_t)lv_area_get_width(a), (int16_t)lv_area_get_height(a), (const uint16_t *)pixels };
  if (captureSink) captureSink(t.x, t.y, t.w, t.h, t.pixels);
  bool complete = lv_display_flush_is_last(display), last = blanked && complete;
  if (complete) frames++;
  xQueueSend(transfers, &t, portMAX_DELAY);
  if (last) {
    blanked = false;
    send(Job::Show, 0, 0, 0);
  }
}

bool fingerMoved() {
  return moved;
}

static void readTouch(lv_indev_t *, lv_indev_data_t *data) {
  static int x, y;
  bool pressed = false;
  if ((int32_t)(fakeUntil - millis()) > 0) {
    x = fakeX;
    y = fakeY + (fakeToY - fakeY) * (int)(millis() - fakeSince) / (int)(fakeUntil - fakeSince);
    pressed = true;
  } else {
    pressed = panel::readTouch(x, y);
  }
  if (ignoring) {
    if (!panel::touched() && !pressed) ignoring = false;
    pressed = false;
  }
  static bool before;
  static int startX, startY;
  if (pressed && !before) {
    startX = x;
    startY = y;
    moved = false;
  } else if (pressed && abs(x - startX) + abs(y - startY) > 24) {
    moved = true;
  }
  before = pressed;
  data->point.x = x;
  data->point.y = y;
  data->state = pressed ? LV_INDEV_STATE_PRESSED : LV_INDEV_STATE_RELEASED;
}

static void createBuffers(int lines) {
  static void *a, *b;
  size_t size = panel::WIDTH * lines * 2;
  free(a);
  free(b);
  while (!(a = heap_caps_malloc(size, MALLOC_CAP_INTERNAL | MALLOC_CAP_8BIT)) && size > panel::WIDTH * 4) size /= 2;
  b = heap_caps_malloc(size, MALLOC_CAP_INTERNAL | MALLOC_CAP_8BIT);
  lv_display_set_buffers(display, a, b, size, LV_DISPLAY_RENDER_MODE_PARTIAL);
}

void setCompact(bool on) {
  wantedLines = on ? LINES_COMPACT : LINES;
  for (int i = 0; i < 100 && wantedLines != usedLines; i++) delay(10);
}

void begin() {
  lv_init();
  lv_tick_set_cb([]() -> uint32_t { return millis(); });
  display = lv_display_create(panel::WIDTH, panel::HEIGHT);
  createBuffers(LINES);
  lv_display_set_flush_cb(display, flush);
  lv_display_add_event_cb(display, onInvalidate, LV_EVENT_INVALIDATE_AREA, nullptr);
  transfers = xQueueCreate(6, sizeof(Transfer));
  xTaskCreatePinnedToCore(sender, "display", 2560, nullptr, 2, nullptr, tasks::CORE_WORK);

  input = lv_indev_create();
  lv_indev_set_type(input, LV_INDEV_TYPE_POINTER);
  lv_indev_set_read_cb(input, readTouch);
  lv_indev_set_long_press_time(input, 700);
  lv_indev_set_scroll_limit(input, 10);
  lv_indev_set_scroll_throw(input, 6);  // glides longer than the default
}

void loop() {
  if (wantedLines != usedLines) {
    while (display->flushing) delay(1);
    createBuffers(wantedLines);
    usedLines = wantedLines;
  }
  uint32_t wait = lv_timer_handler();
  delay(constrain((int)wait, 1, 10));
}

void setFlipped(bool flipped) {
  offset = 0;
  offsetChanged = false;
  send(Job::Flip, flipped, areaTop, areaHeight);
  lv_obj_invalidate(lv_screen_active());
}

void inject(int x, int y, uint32_t ms) {
  fakeX = x;
  fakeY = fakeToY = y;
  fakeSince = millis();
  fakeUntil = fakeSince + ms;
}

void injectSwipe(int fromY, int toY, uint32_t ms) {
  inject(panel::WIDTH / 2, fromY, ms);
  fakeToY = toY;
}

void trace(void (*area)(int, int, int, int, const uint16_t *), void (*scroll)(int, int, int)) {
  captureSink = area;
  scrollSink = scroll;
  if (scroll) scroll(areaTop, areaHeight, offset);
  lv_obj_invalidate(lv_screen_active());
}

uint32_t pictures() {
  return frames;
}

void capture(void (*sink)(int, int, int, int, const uint16_t *)) {
  auto before = captureSink;
  captureSink = sink;
  lv_obj_invalidate(lv_screen_active());
  lv_obj_invalidate(lv_layer_top());
  lv_refr_now(display);
  captureSink = before;
}

uint32_t idleTime() {
  return lv_display_get_inactive_time(display);
}

void swallowTouch() {
  ignoring = true;
}

}  // namespace gfx
