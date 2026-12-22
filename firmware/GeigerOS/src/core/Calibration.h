// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Calibration.h - determines the conversion factor of an external tube by comparison with the
// internal one. Both tubes have to be in the same radiation field. No hardware access.
//
//   factor(external) = factor(internal) * CPM(internal) / CPM(external)

#pragma once

#include <stdint.h>

class Calibration {
public:
  enum class State : uint8_t { Idle, Settling, Running, Done, Failed };
  enum class Error : uint8_t { None, NoInternal, NoExternal, TooFewCounts, OutOfRange };

  static constexpr uint16_t SETTLE_S = 10;      // for the high voltage after a change
  static constexpr uint32_t MIN_COUNTS = 400;   // per tube, 5 % standard deviation
  static constexpr float MIN_FACTOR = 0.00005f;
  static constexpr float MAX_FACTOR = 0.5f;

  // alternate: the tubes need different voltages and are measured in turns
  void start(uint16_t seconds, bool alternate, float internalFactor, uint16_t internalDeadUs, uint16_t externalDeadUs);
  void stop() { state_ = State::Idle; }

  // Call once per second with the pulses of the last second.
  void tick(uint16_t internalPulses, uint16_t externalPulses);

  State state() const { return state_; }
  Error error() const { return error_; }
  bool active() const { return state_ == State::Settling || state_ == State::Running; }
  bool needsInternalVoltage() const { return alternate_ && internalTurn_; }
  uint8_t progress() const;  // 0 - 100 %
  uint16_t secondsLeft() const;

  float internalCpm() const { return rate(internalCounts_, internalSeconds_, internalDeadUs_); }
  float externalCpm() const { return rate(externalCounts_, externalSeconds_, externalDeadUs_); }
  float factor() const { return factor_; }            // uSv/h per CPM
  float uncertainty() const;                          // relative, two standard deviations

private:
  static constexpr uint16_t TURN_S = 60;
  static float rate(uint32_t counts, uint16_t seconds, uint16_t deadUs);
  void finish();

  State state_ = State::Idle;
  Error error_ = Error::None;
  bool alternate_ = false;
  bool internalTurn_ = true;
  uint16_t seconds_ = 0;  // per tube
  uint16_t settle_ = 0;
  uint16_t turn_ = 0;
  uint16_t internalSeconds_ = 0, externalSeconds_ = 0;
  uint32_t internalCounts_ = 0, externalCounts_ = 0;
  uint16_t internalDeadUs_ = 0, externalDeadUs_ = 0;
  float internalFactor_ = 0;
  float factor_ = 0;
};
