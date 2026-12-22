// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Device.h - the measurement: count rates, dose, alarms, history, timed count and tube calibration.
// Runs once per second in its own task. Display, app and web interface read copies of the state.

#pragma once

#include <Arduino.h>

#include "../core/Calibration.h"
#include "../hal/Storage.h"

enum class Level : uint8_t { Normal, Elevated, High, Alarm, Danger };

struct Live {
  uint32_t uptime = 0;         // s
  uint8_t input = 0;
  float cpm = 0;               // of the selected tube, corrected for the dead time
  uint16_t cps = 0;
  float error = 1;             // relative standard deviation of cpm
  uint16_t window = 0;         // s
  uint32_t counts = 0;
  float otherCpm = 0;          // of the tube that isn't selected
  float rate = 0;              // uSv/h
  float dose = 0;              // uSv
  float maxRate = 0;           // uSv/h
  Level level = Level::Normal;
  bool alarm = false;          // an alarm is active
  bool silenced = false;
  uint16_t volts = 0;
  float batteryVolts = 0;
  uint8_t battery = 0;         // %
  bool charging = false;
  float cycles = 0;  // charging cycles of the battery
  storage::State sd = storage::State::None;
};

struct TimedCount {
  enum class State : uint8_t { Idle, Running, Done };
  State state = State::Idle;
  uint16_t minutes = 0;
  uint32_t seconds = 0;        // elapsed
  uint32_t counts = 0;
  float cpm = 0;
  float error = 1;             // relative, one standard deviation
  float rate = 0;              // uSv/h, average
  bool logging = false;
  char file[24] = "";
};

struct CalibrationInfo {
  Calibration::State state = Calibration::State::Idle;
  Calibration::Error error = Calibration::Error::None;
  uint8_t progress = 0;
  uint16_t secondsLeft = 0;
  float internalCpm = 0, externalCpm = 0;
  float factor = 0, uncertainty = 1;
};

namespace device {

static constexpr int SECONDS = 120;
static constexpr int MINUTES = 60;

void begin();

Live live();
TimedCount timedCount();
CalibrationInfo calibration();
int secondsHistory(float *cpm);  // CPM in each of the last SECONDS seconds, oldest first. Returns the number of values
int minutesHistory(float *cpm);  // mean CPM of the last MINUTES minutes

void resetDose();
void resetMax();
void resetCounts();

void startCount(uint16_t minutes, bool log);
void stopCount();
void clearCount();          // removes the result

void startCalibration(uint16_t minutes);
void stopCalibration();
bool applyCalibration();  // stores the factor for the selected external tube

void silenceAlarm();      // until the level falls below the limit again
void identify();          // beeps and flashes for a few seconds
void setQuiet(bool on);   // no clicks, for the factory test

const char *tubeName(uint8_t input);

}  // namespace device
