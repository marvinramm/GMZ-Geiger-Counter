// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "RateMeter.h"

#include <math.h>
#include <string.h>

static constexpr uint16_t FAST_S = 5;
static constexpr uint16_t NORMAL_S = 60;

void RateMeter::reset() {
  memset(perSecond_, 0, sizeof(perSecond_));
  head_ = filled_ = window_ = cps_ = 0;
  started_ = saturated_ = false;
  cpm_ = 0;
  error_ = 1;
}

uint32_t RateMeter::sum(uint16_t seconds) const {
  uint32_t total = 0;
  for (uint16_t i = 1; i <= seconds; i++) {
    total += perSecond_[(head_ + MAX_WINDOW_S - i) % MAX_WINDOW_S];
  }
  return total;
}

float RateMeter::correct(float cpm, uint16_t deadTimeUs, bool *saturated) {
  float live = 1.0f - cpm / 60.0f * deadTimeUs * 1e-6f;
  bool tooFast = live < 0.1f;  // the tube is almost never ready, the formula is useless here
  if (saturated) *saturated = tooFast;
  return cpm / (tooFast ? 0.1f : live);
}

void RateMeter::tick(uint32_t totalCounts, Averaging mode, uint16_t deadTimeUs) {
  if (!started_) {
    started_ = true;
    last_ = totalCounts;
    return;
  }

  uint32_t pulses = totalCounts - last_;  // correct across an overflow
  last_ = totalCounts;
  cps_ = pulses > 0xFFFF ? 0xFFFF : pulses;
  perSecond_[head_] = cps_;
  head_ = (head_ + 1) % MAX_WINDOW_S;
  if (filled_ < MAX_WINDOW_S) filled_++;

  uint16_t wanted = NORMAL_S;
  if (mode == Averaging::Fast) wanted = FAST_S;
  if (mode == Averaging::Slow) wanted = MAX_WINDOW_S;
  if (mode == Averaging::Auto) {
    // A sudden change (more than 4 sigma between the last 5 s and the last minute) shortens the
    // window, so a source is noticed at once. With a steady rate it grows back to 60 s.
    uint16_t grown = window_ < NORMAL_S ? window_ + 1 : NORMAL_S;
    uint16_t base = grown < filled_ ? grown : filled_;
    if (base > 2 * FAST_S) {
      uint32_t recent = sum(FAST_S);
      float expected = (float)(sum(base) - recent) * FAST_S / (base - FAST_S);
      float sigma = sqrtf(expected + 1.0f);
      if (fabsf(recent - expected) > 4.0f * sigma + 1.0f) grown = FAST_S;
    }
    wanted = grown < FAST_S ? FAST_S : grown;
  }

  // Directly after the start the available seconds are scaled up, so the first value isn't too low
  window_ = wanted < filled_ ? wanted : filled_;
  uint32_t counts = sum(window_);
  cpm_ = correct(counts * 60.0f / window_, deadTimeUs, &saturated_);
  error_ = counts ? 1.0f / sqrtf(counts) : 1.0f;
}
