// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "Storage.h"

#include <SPI.h>

#include "../core/Pins.h"

#ifdef GMZ_DEBUG
#define MEM(s) Serial.printf("%-9s %6u free, block %u\n", s, (unsigned)esp_get_free_heap_size(), (unsigned)heap_caps_get_largest_free_block(MALLOC_CAP_8BIT))
#else
#define MEM(s)
#endif

namespace storage {

const char *const LOG_FOLDER = "/GMZ_Data/TimingCountLogs";

static volatile State current = State::None;
static uint8_t attempts;

State state() {
  return current;
}

bool inserted() {
  return digitalRead(pin::SD_DETECT) == LOW;
}

bool poll() {
  if (!inserted()) {
    attempts = 0;
    if (current == State::None) return false;
    SD.end();  // otherwise the next card isn't mounted
    current = State::None;
    return true;
  }
  // The contacts of a card that has just been inserted may bounce, so mounting is tried a few times
  if (current == State::Mounted || attempts >= 3) return false;
  attempts++;
  delay(300);
  MEM("before sd");
  // Every file that can be open at the same time occupies 4 KB, so only two. Same SPI object as the display. A second one would reconfigure the pins of the bus.
  if (SD.begin(pin::SD_SELECT, SPI, 20000000, "/sd", 2)) {
    for (const char *dir : { "/GMZ_Data", LOG_FOLDER }) {
      if (!SD.exists(dir)) SD.mkdir(dir);
    }
    current = State::Mounted;
    MEM("sd");
    return true;
  }
  SD.end();
  if (attempts < 3) return false;
  current = State::Error;
  return true;
}

uint64_t sizeMB() {
  return current == State::Mounted ? SD.totalBytes() >> 20 : 0;
}

uint64_t usedMB() {
  return current == State::Mounted ? SD.usedBytes() >> 20 : 0;
}

String createLog() {
  if (current != State::Mounted) return String();
  char path[64];
  for (uint32_t n = 1; n < 1000000; n++) {
    snprintf(path, sizeof(path), "%s/TimingCount%06u.txt", LOG_FOLDER, (unsigned)n);
    if (!SD.exists(path)) return String(path);
  }
  return String();
}

}  // namespace storage
