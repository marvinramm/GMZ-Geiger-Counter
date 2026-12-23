// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "Io.h"

#include "../hal/Storage.h"
#include "../net/Ble.h"
#include "../net/Web.h"
#include "../ui/Lvgl.h"
#include "Settings.h"
#include "Tasks.h"
#include "Updater.h"

namespace io {

static QueueHandle_t queue;

// Wi-Fi needs about 50 KB and Bluetooth about 35 KB. With both, the display runs out of memory as soon as a browser
// opens the page. So Bluetooth pauses while Wi-Fi is on. Only a connected app may stay until a browser comes,
// because it shows the password and the address of the network.
static void shareMemory() {
  static constexpr uint32_t LOW_MEMORY = 12000;
  bool wifi = web::wanted() || web::active();
  bool pause = wifi && (!ble::linked() || web::visited() || esp_get_free_heap_size() < LOW_MEMORY);
  bool on = settings::get().ble && !pause;
  if (on == ble::active()) return;
  if (on) ble::begin();
  else ble::end();
  gfx::setCompact(wifi && on);
}

static void run(void *) {
  uint32_t lastPoll = 0;
  for (;;) {
    std::function<void()> *job;
    if (xQueueReceive(queue, &job, pdMS_TO_TICKS(250))) {
      (*job)();
      delete job;
    }
    if (!updater::active()) shareMemory();
    if (millis() - lastPoll > 1000) {
      lastPoll = millis();
      ble::poll();
      if (updater::active()) continue;  // nothing else may slow down an update
      if (storage::poll() && storage::state() == storage::State::Mounted) updater::checkCard();
      settings::saveIfNeeded();
      web::poll();
    }
  }
}

void begin() {
  queue = xQueueCreate(12, sizeof(std::function<void()> *));
  xTaskCreatePinnedToCore(run, "io", 6144, nullptr, tasks::PRIO_IO, nullptr, tasks::CORE_WORK);
}

bool post(std::function<void()> job) {
  if (!queue) return false;  // not running in the factory test
  auto *copy = new (std::nothrow) std::function<void()>(std::move(job));
  if (!copy) return false;
  if (xQueueSend(queue, &copy, pdMS_TO_TICKS(50))) return true;
  delete copy;
  return false;
}

}  // namespace io
