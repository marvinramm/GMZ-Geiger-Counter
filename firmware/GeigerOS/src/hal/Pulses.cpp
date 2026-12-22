// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "Pulses.h"

#include <esp_timer.h>

#include "../core/Pins.h"

namespace pulses {

struct Channel {
  volatile uint32_t count;
  volatile uint32_t last;  // time of the last counted pulse in us
  volatile uint32_t deadUs;
};

static DRAM_ATTR Channel channels[2] = { { 0, 0, 200 }, { 0, 0, 1430 } };
static DRAM_ATTR volatile uint8_t selected = 0;
static DRAM_ATTR TaskHandle_t listener = nullptr;

static void IRAM_ATTR onPulse(uint8_t input) {
  Channel &c = channels[input];
  uint32_t now = (uint32_t)esp_timer_get_time();
  if (now - c.last < c.deadUs) return;
  c.last = now;
  c.count = c.count + 1;

  if (input == selected && listener) {
    BaseType_t woken = pdFALSE;
    vTaskNotifyGiveFromISR(listener, &woken);
    if (woken) portYIELD_FROM_ISR();
  }
}

static void IRAM_ATTR onInternal() {
  onPulse(0);
}

static void IRAM_ATTR onExternal() {
  onPulse(1);
}

void begin(TaskHandle_t notify) {
  listener = notify;
  pinMode(pin::TUBE_INT, INPUT_PULLUP);
  pinMode(pin::TUBE_EXT, INPUT_PULLUP);
  attachInterrupt(pin::TUBE_INT, onInternal, FALLING);
  attachInterrupt(pin::TUBE_EXT, onExternal, FALLING);
}

void configure(uint8_t selectedInput, uint16_t internalDeadUs, uint16_t externalDeadUs) {
  channels[0].deadUs = internalDeadUs;
  channels[1].deadUs = externalDeadUs;
  selected = selectedInput;
}

uint32_t count(uint8_t input) {
  return channels[input & 1].count;
}

}  // namespace pulses
