// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

// Boot.cpp - the animation at the start. Meanwhile Bluetooth and the SD card start on the other core.

#include <math.h>

#include "../app/Settings.h"
#include "../core/Version.h"
#include "../hal/Board.h"
#include "Ui.h"

using namespace theme;

namespace ui {

static lv_obj_t *screen;
static std::function<void()> finished;
static lv_timer_t *particles, *ending;
static constexpr int LOGO = 132, CENTER_Y = 190;

// The radiation symbol. User data: progress of the animation, 0 to 1000
static void drawLogo(lv_event_t *e) {
  lv_obj_t *o = lv_event_get_target_obj(e);
  int progress = (intptr_t)lv_obj_get_user_data(o);
  lv_layer_t *layer = lv_event_get_layer(e);
  lv_area_t a;
  lv_obj_get_coords(o, &a);
  lv_draw_arc_dsc_t arc;
  lv_draw_arc_dsc_init(&arc);
  arc.center.x = (a.x1 + a.x2) / 2;
  arc.center.y = (a.y1 + a.y2) / 2;
  arc.opa = LV_MIN(255, progress / 2);
  // A ring that closes, and three blades that open while they turn into position
  arc.radius = LOGO / 2 - 1;
  arc.width = 4;
  arc.rounded = 1;
  arc.color = accent();
  arc.start_angle = 270;
  arc.end_angle = 270 + 360 * progress / 1000;
  if (progress < 1000) lv_draw_arc(layer, &arc);
  else {
    arc.start_angle = 0;
    arc.end_angle = 360;
    lv_draw_arc(layer, &arc);
  }
  arc.rounded = 0;
  arc.color = accentLight();
  arc.radius = 17 + 35 * progress / 1000;
  arc.width = arc.radius - 16;
  int turn = 240 * (1000 - progress) / 1000, half = 5 + 25 * progress / 1000;
  for (int blade = 0; blade < 3; blade++) {
    int middle = 270 + 60 + blade * 120 - turn;
    arc.start_angle = (middle - half + 720) % 360;
    arc.end_angle = (middle + half + 720) % 360;
    lv_draw_arc(layer, &arc);
  }
  arc.radius = arc.width = 10;
  arc.start_angle = 0;
  arc.end_angle = 360;
  lv_draw_arc(layer, &arc);
}

static void animate(lv_obj_t *o, int from, int to, int delay, int duration, lv_anim_exec_xcb_t set, lv_anim_path_cb_t path = lv_anim_path_ease_out, bool deleteAfter = false) {
  lv_anim_t a;
  lv_anim_init(&a);
  lv_anim_set_var(&a, o);
  lv_anim_set_values(&a, from, to);
  lv_anim_set_delay(&a, delay);
  lv_anim_set_duration(&a, duration);
  lv_anim_set_path_cb(&a, path);
  lv_anim_set_exec_cb(&a, set);
  if (deleteAfter) lv_anim_set_completed_cb(&a, [](lv_anim_t *x) { lv_obj_delete_async((lv_obj_t *)x->var); });
  lv_anim_start(&a);
}

static void setOpacity(void *o, int32_t v) {
  lv_obj_set_style_opa((lv_obj_t *)o, v, 0);
}

// A ring that spreads out from the symbol like a wave
static void wave(int delay) {
  lv_obj_t *w = box(screen);
  lv_obj_set_style_radius(w, LV_RADIUS_CIRCLE, 0);
  lv_obj_set_style_border_width(w, 2, 0);
  lv_obj_set_style_border_color(w, accentLight(), 0);
  lv_obj_set_style_border_opa(w, 0, 0);
  animate(w, 0, 1000, delay, 900, [](void *o, int32_t v) {
    lv_obj_t *w = (lv_obj_t *)o;
    int size = LOGO + 130 * v / 1000;
    lv_obj_set_size(w, size, size);
    lv_obj_align(w, LV_ALIGN_TOP_MID, 0, CENTER_Y - size / 2);
    lv_obj_set_style_border_opa(w, 170 * (1000 - v) / 1000, 0);
  }, lv_anim_path_ease_out, true);
}

// A particle that leaves the symbol, with the click of the counter
static void particle(lv_timer_t *t) {
  if (!screen) return;
  Settings s = settings::get();
  if (s.sound) board::click();
  float angle = esp_random() % 628 / 100.0f;
  lv_obj_t *p = box(screen);
  lv_obj_set_size(p, 5, 5);
  lv_obj_set_style_radius(p, 3, 0);
  lv_obj_set_style_bg_opa(p, LV_OPA_COVER, 0);
  lv_obj_set_style_bg_color(p, rgb(0xFDE68A), 0);
  int data = (int)(cosf(angle) * 100 + 200) << 16 | (int)(sinf(angle) * 100 + 200);
  lv_obj_set_user_data(p, (void *)(intptr_t)data);
  animate(p, 12, 170, 0, 520, [](void *o, int32_t v) {
    intptr_t d = (intptr_t)lv_obj_get_user_data((lv_obj_t *)o);
    lv_obj_set_pos((lv_obj_t *)o, WIDTH / 2 - 2 + ((d >> 16) - 200) * v / 100, CENTER_Y - 2 + ((d & 0xFFFF) - 200) * v / 100);
  }, lv_anim_path_linear, true);
  lv_timer_set_period(t, 60 + esp_random() % 260);  // at random times, like real decays
}

static void fadeIn(lv_obj_t *o, int delay) {
  lv_obj_set_style_opa(o, 0, 0);
  animate(o, 0, 255, delay, 450, setOpacity);
  animate(o, 14, 0, delay, 450, [](void *l, int32_t v) { lv_obj_set_style_translate_y((lv_obj_t *)l, v, 0); });
}

void showBoot(std::function<void()> done) {
  finished = std::move(done);
  Settings s = settings::get();
  screen = box(lv_layer_top());
  lv_obj_set_size(screen, WIDTH, HEIGHT);
  lv_obj_set_style_bg_color(screen, rgb(BACKGROUND), 0);
  lv_obj_set_style_bg_opa(screen, LV_OPA_COVER, 0);
  lv_obj_add_flag(screen, LV_OBJ_FLAG_CLICKABLE);

  lv_obj_t *logo = box(screen);
  lv_obj_set_size(logo, LOGO, LOGO);
  lv_obj_align(logo, LV_ALIGN_TOP_MID, 0, CENTER_Y - LOGO / 2);
  lv_obj_add_event_cb(logo, drawLogo, LV_EVENT_DRAW_MAIN, nullptr);
  animate(logo, 0, 1000, 100, 1100, [](void *o, int32_t v) {
    lv_obj_set_user_data((lv_obj_t *)o, (void *)(intptr_t)v);
    lv_obj_invalidate((lv_obj_t *)o);
  });
  for (int delay : { 1050, 1450 }) wave(delay);
  particles = lv_timer_create(particle, 1000, nullptr);

  lv_obj_t *name = label(screen, "GeigerOS", &font_title);
  lv_obj_set_style_text_letter_space(name, 3, 0);
  lv_obj_align(name, LV_ALIGN_TOP_MID, 0, 330);
  fadeIn(name, 700);
  lv_obj_t *own = label(screen, s.name.c_str(), &font_text, MUTED);
  lv_obj_align(own, LV_ALIGN_TOP_MID, 0, 364);
  fadeIn(own, 900);
  lv_obj_t *version = label(screen, GMZ_HW_MODEL "  -  " GEIGEROS_VERSION, &font_small, MUTED);
  lv_obj_align(version, LV_ALIGN_BOTTOM_MID, 0, -20);
  fadeIn(version, 1100);

  animate(screen, 0, s.brightness, 60, 500, [](void *, int32_t v) { board::backlight(v); });
  ending = lv_timer_create([](lv_timer_t *) {
    lv_timer_delete(particles);
    lv_obj_delete(screen);
    screen = nullptr;
    auto next = std::move(finished);
    finished = nullptr;
    if (next) next();
  }, 2600, nullptr);
  lv_timer_set_repeat_count(ending, 1);
  onTap(screen, [] { lv_timer_ready(ending); });  // for those in a hurry
}

}  // namespace ui
