// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "Io.h"

#include "../hal/Storage.h"
#include "../net/Ble.h"
#include "../net/Web.h"
#include "Settings.h"
#include "Tasks.h"
#include "Updater.h"

namespace io {

static QueueHandle_t queue;

static void run(void *) {
  uint32_t lastPoll = 0;
  for (;;) {
    std::function<void()> *job;
    if (xQueueReceive(queue, &job, pdMS_TO_TICKS(250))) {
      (*job)();
      delete job;
    }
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
