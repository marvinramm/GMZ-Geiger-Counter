// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "Remote.h"

#include <Arduino.h>
#include <lvgl.h>

#include "../app/Api.h"
#include "../app/Tasks.h"
#include "../net/Ble.h"
#include "../net/Web.h"
#include "Lvgl.h"

namespace remote {

static void sendArea(int x, int y, int w, int h, const uint16_t *pixels) {
  int16_t head[4] = { (int16_t)x, (int16_t)y, (int16_t)w, (int16_t)h };
  Serial.write("AREA");
  Serial.write((const uint8_t *)head, sizeof(head));
  // Run-length encoding: number of equal pixels, colour
  uint8_t out[3 * 64];
  size_t used = 0;
  for (int i = 0, n = w * h; i < n;) {
    int run = 1;
    while (i + run < n && run < 255 && pixels[i + run] == pixels[i]) run++;
    out[used++] = run;
    out[used++] = pixels[i] & 0xFF;
    out[used++] = pixels[i] >> 8;
    i += run;
    if (used == sizeof(out)) {
      Serial.write(out, used);
      used = 0;
    }
  }
  Serial.write(out, used);
}

#ifdef GMZ_DEBUG
// Reports everything that is drawn, so a program on the PC can rebuild the picture and check it
static void sendScroll(int top, int height, int offset) {
  int16_t head[4] = { (int16_t)top, (int16_t)height, (int16_t)offset, 0 };
  Serial.write("SCRL");
  Serial.write((const uint8_t *)head, sizeof(head));
}
#endif

static void execute(const String &line) {
  int x, y;
#ifdef GMZ_DEBUG
  int fromY, toY, ms;
  if (line == "trace") gfx::trace(sendArea, sendScroll);
  if (line == "trace off") gfx::trace(nullptr, nullptr);
  if (line == "code") Serial.printf("code %06u pin %06u\n", (unsigned)ble::pairingCode(), (unsigned)web::pin());
  if (sscanf(line.c_str(), "swipe %d %d %d", &fromY, &toY, &ms) == 3) {
    gfx::injectSwipe(fromY, toY, ms);
    Serial.println("ok");
  }
  if (line == "fps") Serial.printf("%u pictures\n", (unsigned)gfx::pictures());
#endif
  if (line == "shot") {
    gfx::capture(sendArea);
    Serial.println("\nSHOT END");
  } else if (sscanf(line.c_str(), "tap %d %d", &x, &y) == 2) {
    gfx::inject(x, y, 120);
    Serial.println("ok");
  } else if (sscanf(line.c_str(), "hold %d %d", &x, &y) == 2) {
    gfx::inject(x, y, 1200);
    Serial.println("ok");
  } else if (line.startsWith("api ")) {
    api::handle(line.c_str() + 4, line.length() - 4, api::Channel::App, [](const String &answer) { Serial.println(answer); });
  } else if (line == "stat") {
    tasks::Load l = tasks::load();
    Serial.printf("heap %u min %u block %u load %u/%u %%\n", (unsigned)esp_get_free_heap_size(), (unsigned)esp_get_minimum_free_heap_size(),
                  (unsigned)heap_caps_get_largest_free_block(MALLOC_CAP_8BIT), l.core0, l.core1);
    for (const char *name : { "loopTask", "io", "measure", "feedback", "display", "httpd", "nimble_host" }) {
      if (TaskHandle_t t = xTaskGetHandle(name)) Serial.printf("  %s: %u bytes of stack never used\n", name, (unsigned)uxTaskGetStackHighWaterMark(t));
    }
  }
}

void loop() {
  static String line;
  while (Serial.available()) {
    char c = Serial.read();
    if (c == '\n') {
      line.trim();
      execute(line);
      line = "";
    } else if (line.length() < 600) line += c;
  }
}

}  // namespace remote
