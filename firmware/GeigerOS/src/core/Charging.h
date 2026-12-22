// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Charging.h - everything about charging: a calm signal for the display and the number of cycles.
//
// With an almost full battery the charger stops and starts
// again and again, because the running device keeps discharging the battery a little.

#pragma once

#include <stdint.h>

// Calms the signal of the charger
class ChargingFilter {
public:
  // To be called once per second. Returns the state for the display.
  bool update(bool signal, bool nearlyFull) {
    if (!started) {
      started = true;
      last = shown = signal;
      return shown;
    }
    if (signal != last) {
      // After a long quiet time it is most likely the cable, otherwise the charger that toggles
      calm = same >= QUIET || !nearlyFull;
      last = signal;
      same = 0;
    }
    if (same < QUIET) same++;
    if (signal != shown && same >= (calm ? FAST : SLOW)) shown = signal;
    return shown;
  }

private:
  static constexpr uint16_t QUIET = 300, FAST = 3, SLOW = 120;  // seconds
  bool started = false, last = false, shown = false, calm = true;
  uint16_t same = QUIET;
};

// Counts charging cycles. The device can't measure the current, so it adds up how much the battery level has
// risen: charging twice by 50 % is one cycle. Only levels without the charger are compared, because the voltage is
// higher while charging. This way charging with the device switched off counts as well.
class ChargeCounter {
public:
  uint8_t level = NO_LEVEL;  // the last level without the charger, both values have to be stored
  uint32_t charged = 0;      // sum in percent of the battery

  static constexpr uint8_t NO_LEVEL = 255;

  // To be called once per second. Returns true if the values should be stored.
  bool update(uint8_t percent, bool charging) {
    if (charging != before) {
      before = charging;
      quiet = 0;
    }
    if (quiet < SETTLE_S) {
      quiet++;
      return false;
    }
    if (charging) return false;
    if (level == NO_LEVEL) {
      stored = level = percent;
      return true;
    }
    bool more = percent >= level + NOISE;
    if (more) charged += percent - level;
    if (more || percent < level) level = percent;
    if (!more && stored < level + 5) return false;
    stored = level;
    return true;
  }

  float cycles() const { return charged / 100.0f; }
  void restored() { stored = level; }

private:
  static constexpr uint16_t SETTLE_S = 120;
  static constexpr uint8_t NOISE = 5;  // percent, the voltage rises a little after a load as well
  bool before = false;
  uint16_t quiet = 0;
  int stored = 0;
};
