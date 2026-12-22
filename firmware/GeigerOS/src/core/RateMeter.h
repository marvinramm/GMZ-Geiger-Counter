// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// RateMeter.h - count rate and dose of one tube. No hardware access, so it can be tested on a computer.

#pragma once

#include <stdint.h>

enum class Averaging : uint8_t { Auto = 0, Fast = 1, Normal = 2, Slow = 3 };

class RateMeter {
public:
  static constexpr uint16_t MAX_WINDOW_S = 180;

  void reset();

  // Call once per second with the running pulse count of the tube.
  void tick(uint32_t totalCounts, Averaging mode, uint16_t deadTimeUs);

  float cpm() const { return cpm_; }              // corrected for the dead time
  uint16_t cps() const { return cps_; }           // pulses in the last second
  uint16_t window() const { return window_; }     // seconds used for cpm()
  float uncertainty() const { return error_; }    // relative, one standard deviation (0.1 = 10 %)
  bool saturated() const { return saturated_; }

  // True count rate for a measured one: N = n / (1 - n * tau)
  static float correct(float cpm, uint16_t deadTimeUs, bool *saturated = nullptr);

private:
  uint32_t sum(uint16_t seconds) const;

  uint16_t perSecond_[MAX_WINDOW_S] = {};
  uint16_t head_ = 0;    // index of the next entry
  uint16_t filled_ = 0;  // valid entries
  uint32_t last_ = 0;
  bool started_ = false;

  float cpm_ = 0;
  float error_ = 1;
  uint16_t cps_ = 0;
  uint16_t window_ = 0;
  bool saturated_ = false;
};
