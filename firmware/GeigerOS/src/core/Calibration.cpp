// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "Calibration.h"

#include <math.h>

#include "RateMeter.h"

void Calibration::start(uint16_t seconds, bool alternate, float internalFactor, uint16_t internalDeadUs, uint16_t externalDeadUs) {
  *this = Calibration();
  seconds_ = seconds;
  alternate_ = alternate;
  internalFactor_ = internalFactor;
  internalDeadUs_ = internalDeadUs;
  externalDeadUs_ = externalDeadUs;
  settle_ = SETTLE_S;
  state_ = State::Settling;
}

float Calibration::rate(uint32_t counts, uint16_t seconds, uint16_t deadUs) {
  return seconds ? RateMeter::correct(counts * 60.0f / seconds, deadUs) : 0;
}

void Calibration::tick(uint16_t internalPulses, uint16_t externalPulses) {
  if (state_ == State::Settling) {
    if (--settle_ == 0) state_ = State::Running;
    return;
  }
  if (state_ != State::Running) return;

  if (!alternate_ || internalTurn_) {
    internalCounts_ += internalPulses;
    internalSeconds_++;
  }
  if (!alternate_ || !internalTurn_) {
    externalCounts_ += externalPulses;
    externalSeconds_++;
  }

  if (internalSeconds_ >= seconds_ && externalSeconds_ >= seconds_) {
    finish();
    return;
  }

  // Taking turns also cancels a slow change of the radiation field
  if (alternate_) {
    uint16_t done = internalTurn_ ? internalSeconds_ : externalSeconds_;
    if (++turn_ >= TURN_S || done >= seconds_) {
      turn_ = 0;
      internalTurn_ = !internalTurn_;
      settle_ = SETTLE_S;
      state_ = State::Settling;
    }
  }
}

void Calibration::finish() {
  factor_ = externalCounts_ ? internalFactor_ * internalCpm() / externalCpm() : 0;

  if (internalCounts_ == 0) error_ = Error::NoInternal;
  else if (externalCounts_ == 0) error_ = Error::NoExternal;
  else if (internalCounts_ < MIN_COUNTS || externalCounts_ < MIN_COUNTS) error_ = Error::TooFewCounts;
  else if (factor_ < MIN_FACTOR || factor_ > MAX_FACTOR) error_ = Error::OutOfRange;

  state_ = error_ == Error::None ? State::Done : State::Failed;
}

float Calibration::uncertainty() const {
  if (!internalCounts_ || !externalCounts_) return 1;
  return 2.0f * sqrtf(1.0f / internalCounts_ + 1.0f / externalCounts_);
}

uint8_t Calibration::progress() const {
  if (state_ == State::Done || state_ == State::Failed) return 100;
  return seconds_ ? (uint32_t)(internalSeconds_ + externalSeconds_) * 50 / seconds_ : 0;
}

uint16_t Calibration::secondsLeft() const {
  if (!active()) return 0;
  uint16_t left = alternate_ ? 2 * seconds_ - internalSeconds_ - externalSeconds_ : seconds_ - internalSeconds_;
  // Every remaining change of the voltage costs settling time
  uint16_t changes = alternate_ ? left / TURN_S : 0;
  return left + settle_ + changes * SETTLE_S;
}
