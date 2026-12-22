// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// GeigerOS - firmware of the Geiger counter GMZ-06. An overview of the source code is in README.md.

#include "src/app/Device.h"
#include "src/app/Io.h"
#include "src/app/Settings.h"
#include "src/app/Updater.h"
#include "src/core/Version.h"
#include "src/hal/Board.h"
#include "src/hal/Clock.h"
#include "src/hal/Panel.h"
#include "src/net/Ble.h"
#include "src/ui/Lvgl.h"
#include "src/ui/Remote.h"
#include "src/ui/Ui.h"
#if GMZ_FACTORY_TEST
#include "src/factory/Factory.h"
#endif

static void memory(const char *stage) {
#ifdef GMZ_DEBUG
  Serial.printf("%-9s %6u free, largest block %u\n", stage, (unsigned)esp_get_free_heap_size(), (unsigned)heap_caps_get_largest_free_block(MALLOC_CAP_8BIT));
#endif
}

SET_LOOP_TASK_STACK_SIZE(10 * 1024);  // LVGL draws in this task

void setup() {
  board::begin();  // first of all: keeps the supply on
  Serial.begin(115200);
  memory("start");
  settings::begin();
  Settings s = settings::get();
  panel::begin();
  if (s.touch.valid()) panel::setCalibration(s.touch);
  rtc::begin();
  gfx::begin();
  memory("display");
#if GMZ_FACTORY_TEST
  factory::begin();
#else
  device::begin();
  memory("device");
  io::begin();
  memory("io");
  ui::begin();
  memory("ui");
  io::post([] {  // takes a moment, so it runs on the other core during the start animation
    ble::begin();
    memory("ble");
  });
  board::enableResetButton(true);
  Serial.printf("\nGeigerOS %s, %s, %u\n", GEIGEROS_VERSION, GMZ_HW_MODEL, (unsigned)board::serialNumber());
#endif
}

void loop() {
#if GMZ_FACTORY_TEST
  factory::loop();
#else
  ui::loop();
  remote::loop();
  // After an update the previous version comes back if this one doesn't run stably
  static bool confirmed = false;
  if (!confirmed && millis() > 15000) {
    confirmed = true;
    updater::confirm();
  }
#endif
}
