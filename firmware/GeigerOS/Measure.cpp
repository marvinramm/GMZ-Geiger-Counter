// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/codemarv42
//
// Measure.cpp - pulse counting, count rate, dose calculation, battery and RTC.

#include <Arduino.h>
#include <PCF8563.h>  // https://github.com/Bill2462/PCF8563-Arduino-Library

#include "Display.h"
#include "Functions.h"
#include "Measure.h"
#include "Pins.h"
#include "Settings.h"

PCF8563 rtc;

// ---------------------------------------------------------------------------
// Counter tube parameters
// ---------------------------------------------------------------------------

// Conversion factor in (uSv/h) per CPM, i.e. the inverse of the tube's
// sensitivity in CPM per uSv/h (Cs-137 / Co-60 calibration values).
static const float CONVERSION_FACTOR_INTERNAL = 0.005644f;  // J305 80 mm (internal tube)

struct ExternalTube {
  const char *name;
  unsigned int deadTimeUs;  // Pulses closer together than this are rejected
  float conversionFactor;   // (uSv/h) per CPM
  unsigned int hvLevel;     // See SetHV(): 3 = 400 V, 4 = 450 V
};

// Index = GeigerTubeModel. The dead time of the SBM-20 already has the
// 150 us buzzer pulse subtracted. Model 4 (custom) is configured at runtime.
static const ExternalTube EXTERNAL_TUBES[] = {
  { "SBM-20", 1430, 0.005732f, 3 },
  { "SBM-19/STS-6", 1650, 0.00177f, 3 },
  { "15 mm (Type B)", 30, 0.007746f, 4 },
  { "Ludlum 44-9", 30, 0.0004f, 4 },
};
static const unsigned int EXTERNAL_TUBE_COUNT = sizeof(EXTERNAL_TUBES) / sizeof(EXTERNAL_TUBES[0]);

// Dead time of the tube's own counting circuit, used for the CPM correction
// N = n / (1 - n * tau), with tau in minutes (200 us).
static const double DEAD_TIME_CORRECTION_MIN = 0.00000333;

static const unsigned int BUZZER_CLICK_US = 150;

// ---------------------------------------------------------------------------
// Variables
// ---------------------------------------------------------------------------

// RTC
unsigned int Day, Month, Year, Hour, Minute, Second;

// Counter tubes
bool SelectIntExtTube = true;  // true - internal tube, false - external tube
volatile unsigned int InternCurrentCount;
volatile unsigned int InternCumulativeCount;
volatile unsigned int ExternCurrentCount;
volatile unsigned int ExternCumulativeCount;
unsigned int DeadTimeCustom = 500;  // us
static volatile unsigned long PreviousIntMicrosExtern;

// Battery
float BATVoltage;
unsigned int BATPercent;
unsigned int BATPixelMaped;

// Count rate: ring buffers with one snapshot of the running count per second
unsigned int CPM;
unsigned int AverageSpeed = 0;  // 0 - normal (60 s), 1 - fast (5 s), 2 - slow (180 s)

static const unsigned int NORMAL_WINDOW_S = 60;
static const unsigned int FAST_WINDOW_S = 5;
static const unsigned int SLOW_WINDOW_S = 180;

static unsigned int Count[NORMAL_WINDOW_S + 1];
static unsigned int FastCount[FAST_WINDOW_S + 1];
static unsigned int SlowCount[SLOW_WINDOW_S + 1];
static unsigned int CountIndex = 0;
static unsigned int FastCountIndex = 0;
static unsigned int SlowCountIndex = 0;

// Display scaling: CPM range is 10^CPMPotency
unsigned int CPMPotency = 2;
static unsigned int PreviousCPMPotency = 2;

// Dose
bool DoseUnit = 0;  // 0 - Sievert, 1 - Rem
float DoseRate;
float TotalDose;
unsigned int GeigerTubeModel = 1;  // 0 - SBM-20, 1 - SBM-19/STS-6, 2 - 15 mm (Type B), 3 - Ludlum 44-9, 4 - custom
unsigned int DoseUnitSievert = 0;  // 0 - uSv/h, 1 - mSv/h, 2 - Sv/h
unsigned int DoseUnitRem = 0;      // 0 - mRem/h, 1 - Rem/h
unsigned int CustomZeroEffect = 30;
unsigned int CustomHVLevel = 4;

// Timed count
float TimedCountCPM;
volatile unsigned int TimedCountCurrentCount = 0;
unsigned long TimedCountStartTime;

// ---------------------------------------------------------------------------
// RTC (PCF8563, not fitted on the Lite version)
// ---------------------------------------------------------------------------

bool RTCInit() {
  if (TYPE == 1) {
    return false;
  }

  rtc.init();

  // An unpopulated or unresponsive RTC reads back 85 seconds
  Time nowTime = rtc.getTime();
  return nowTime.second != 85;
}

void ReadRTC() {
  if (TYPE == 1) {
    return;
  }

  Time nowTime = rtc.getTime();

  Second = nowTime.second;
  Minute = nowTime.minute;
  Hour = nowTime.hour;
  Day = nowTime.day;
  Month = nowTime.month;
  Year = nowTime.year;
}

void SetRTC(unsigned int sec, unsigned int min, unsigned int hour, unsigned int day, unsigned int month, unsigned int year) {
  if (TYPE == 1) {
    return;
  }

  rtc.stopClock();

  rtc.setYear(year);
  rtc.setMonth(month);
  rtc.setDay(day);
  rtc.setHour(hour);
  rtc.setMinut(min);  // (sic) library API
  rtc.setSecond(sec);

  rtc.startClock();
}

// ---------------------------------------------------------------------------
// Pulse interrupts
// ---------------------------------------------------------------------------

static void IRAM_ATTR RegisterPulse(bool fromInternalTube) {
  // Only the selected tube clicks, flashes and feeds the timed count.
  // Above the alert level the buzzer is used for the alarm tone instead.
  if (fromInternalTube != SelectIntExtTube) {
    return;
  }

  if (BuzzerMode && (DoseLevel < 3)) {
    digitalWrite(BUZZER, HIGH);
    delayMicroseconds(BUZZER_CLICK_US);
    digitalWrite(BUZZER, LOW);
  }

  TriggerLedOn = true;

  if ((TimedCountPage == 2) && (PageNumber == 5)) {
    TimedCountCurrentCount++;
  }
}

void IRAM_ATTR InternTubeInterrupt() {
  InternCurrentCount++;
  InternCumulativeCount++;
  RegisterPulse(true);
}

void IRAM_ATTR ExternTubeInterrupt() {
  unsigned long now = micros();

  unsigned int deadTimeUs = DeadTimeCustom;
  if (GeigerTubeModel < EXTERNAL_TUBE_COUNT) {
    deadTimeUs = EXTERNAL_TUBES[GeigerTubeModel].deadTimeUs;
  }

  // Unsigned subtraction keeps this correct across the micros() overflow
  if ((now - PreviousIntMicrosExtern) > deadTimeUs) {
    ExternCurrentCount++;
    ExternCumulativeCount++;
    RegisterPulse(false);
  }

  PreviousIntMicrosExtern = now;
}

// ---------------------------------------------------------------------------
// Battery
// ---------------------------------------------------------------------------

// Maps a raw ADC reading to the battery voltage using a measured
// calibration table (ADC value, voltage), sorted by descending ADC value.
float ADCTOBAT(float adc) {
  static const float CALIBRATION[][2] = {
    { 4095, 4.29 }, { 4015, 4.24 }, { 3700, 4.10 }, { 3600, 4.05 }, { 3526, 4.00 }, { 3460, 3.95 }, { 3380, 3.90 }, { 3300, 3.85 }, { 3240, 3.80 }, { 3175, 3.75 }, { 3120, 3.71 }, { 3060, 3.65 }, { 3010, 3.60 }, { 2955, 3.55 }, { 2890, 3.50 }, { 2845, 3.45 }, { 2795, 3.40 }, { 2745, 3.35 }, { 2690, 3.30 }, { 2640, 3.25 }, { 2575, 3.20 }
  };
  const int points = sizeof(CALIBRATION) / sizeof(CALIBRATION[0]);

  if (adc >= CALIBRATION[0][0]) {
    return CALIBRATION[0][1];
  }
  if (adc <= CALIBRATION[points - 1][0]) {
    return CALIBRATION[points - 1][1];
  }

  // Find the segment [upper, lower] that contains the reading and interpolate
  for (int i = 1; i < points; i++) {
    if (adc >= CALIBRATION[i][0]) {
      float x1 = CALIBRATION[i][0];
      float y1 = CALIBRATION[i][1];
      float x2 = CALIBRATION[i - 1][0];
      float y2 = CALIBRATION[i - 1][1];
      return y1 + (y2 - y1) * (adc - x1) / (x2 - x1);
    }
  }

  return CALIBRATION[points - 1][1];
}

void CalculateBATVoltage() {
  const int samples = 8;
  unsigned int sum = 0;

  for (int i = 0; i < samples; i++) {
    sum += analogRead(VBAT);
  }

  BATVoltage = ADCTOBAT(sum / samples) - 0.10;  // Offset of the measurement path
  BATVoltage = constrain(BATVoltage, 3.30, 4.25);

  if (BATVoltage > 4.15) {
    BATPercent = 100;
  } else if (BATVoltage < 3.40) {
    BATPercent = 0;
  } else {
    BATPercent = (BATVoltage - 3.40) * 100 / (4.15 - 3.40);
  }

  // Width of the battery symbol fill in the info bar
  BATPixelMaped = map(BATPercent, 100, 0, 292, 313);

  if ((BATPercent <= 1) && !IsCharging()) {
    DrawShutdownPage();
  }
}

bool IsCharging() {
  return digitalRead(BAT_STAT) == LOW;  // Charger status output is active low
}

// ---------------------------------------------------------------------------
// Count rate
// ---------------------------------------------------------------------------

void ResetCPMArray() {
  memset(Count, 0, sizeof(Count));
  memset(FastCount, 0, sizeof(FastCount));
  memset(SlowCount, 0, sizeof(SlowCount));

  CountIndex = 0;
  FastCountIndex = 0;
  SlowCountIndex = 0;

  InternCurrentCount = 0;
  ExternCurrentCount = 0;
}

// Called once per second. Each ring buffer holds window + 1 snapshots of the
// running count, so the oldest entry is exactly one window old and
// CPM = (count now - count one window ago) scaled to one minute.
void CalculateCPM() {
  unsigned int currentCount = SelectIntExtTube ? InternCurrentCount : ExternCurrentCount;

  Count[CountIndex] = currentCount;
  CountIndex = (CountIndex + 1) % (NORMAL_WINDOW_S + 1);

  FastCount[FastCountIndex] = currentCount;
  FastCountIndex = (FastCountIndex + 1) % (FAST_WINDOW_S + 1);

  SlowCount[SlowCountIndex] = currentCount;
  SlowCountIndex = (SlowCountIndex + 1) % (SLOW_WINDOW_S + 1);

  if (AverageSpeed == 0) {
    CPM = currentCount - Count[CountIndex];
  } else if (AverageSpeed == 1) {
    CPM = (currentCount - FastCount[FastCountIndex]) * (60 / FAST_WINDOW_S);
  } else if (AverageSpeed == 2) {
    CPM = (currentCount - SlowCount[SlowCountIndex]) / (SLOW_WINDOW_S / 60);
  }

  // Dead time correction
  double denominator = 1.0 - DEAD_TIME_CORRECTION_MIN * double(CPM);
  if (denominator > 0.1) {
    CPM = CPM / denominator;
  } else {
    CPM = CPM * 10;  // Tube saturated, the correction is no longer meaningful
  }

  if ((TimedCountPage == 2) && (PageNumber == 5)) {
    TimedCountCPM = float(TimedCountCurrentCount) / (float(millis() - TimedCountStartTime) / 60000.0f);
  }
}

void UpdateCPMPotency() {
  unsigned int potency = 2;
  unsigned long limit = 100;

  while ((CPM > limit) && (potency < 9)) {
    limit *= 10;
    potency++;
  }

  CPMPotency = potency;

  if (CPMPotency != PreviousCPMPotency) {
    GraphUpdate = true;
    MeterUpdate = true;
  }
  PreviousCPMPotency = CPMPotency;
}

// ---------------------------------------------------------------------------
// Dose
// ---------------------------------------------------------------------------

// Converts the count rate to the ambient dose equivalent rate and the
// cumulative count to the total dose, then picks a readable unit.
// Units: Sievert mode -> uSv/h (uSv), Rem mode -> mRem/h (mRem).
void CalculateDose() {
  float conversionFactor;
  unsigned int cumulativeCount;

  if (SelectIntExtTube) {
    HVLevel = 4;
    conversionFactor = CONVERSION_FACTOR_INTERNAL;
    cumulativeCount = InternCumulativeCount;
  } else {
    if (GeigerTubeModel < EXTERNAL_TUBE_COUNT) {
      HVLevel = EXTERNAL_TUBES[GeigerTubeModel].hvLevel;
      conversionFactor = EXTERNAL_TUBES[GeigerTubeModel].conversionFactor;
    } else {
      // Custom tube: scaled from the background count rate (CPM) entered
      // in Settings > Custom tube > Background.
      conversionFactor = 1.20 / float(CustomZeroEffect);
    }
    cumulativeCount = ExternCumulativeCount;
  }

  DoseRate = CPM * conversionFactor;
  TotalDose = cumulativeCount / (60 / conversionFactor);

  if (DoseUnit == 1) {  // 1 mRem = 10 uSv
    DoseRate = DoseRate * 0.1;
    TotalDose = TotalDose * 0.1;
  }

  if (DoseUnit == 0) {
    DoseUnitSievert = 0;
    if (DoseRate >= 1000.00) {  // uSv/h -> mSv/h
      DoseUnitSievert = 1;
      DoseRate = DoseRate / 1000.00;
      if (DoseRate >= 1000.00) {  // mSv/h -> Sv/h
        DoseUnitSievert = 2;
        DoseRate = DoseRate / 1000.00;
      }
    }
  } else {
    DoseUnitRem = 0;
    if (DoseRate >= 1000.00) {  // mRem/h -> Rem/h
      DoseUnitRem = 1;
      DoseRate = DoseRate / 1000.00;
    }
  }
}

// Effective dose E = H * wT for a single organ or tissue.
// Index 0-14: ICRP 103 tissue weighting factors, 15-17: body regions.
float EffectiveDose(int WT) {
  static const float WEIGHTING_FACTORS[] = {
    0.12,  //  0 - Red bone marrow
    0.12,  //  1 - Colon
    0.12,  //  2 - Lungs
    0.12,  //  3 - Stomach
    0.12,  //  4 - Breast
    0.08,  //  5 - Gonads
    0.04,  //  6 - Bladder
    0.04,  //  7 - Oesophagus
    0.04,  //  8 - Liver
    0.04,  //  9 - Thyroid
    0.01,  // 10 - Skin
    0.01,  // 11 - Bone surface
    0.01,  // 12 - Brain
    0.01,  // 13 - Salivary glands
    0.12,  // 14 - Remainder tissues
    0.24,  // 15 - Head
    0.33,  // 16 - Upper body
    0.43,  // 17 - Lower body
  };
  const int count = sizeof(WEIGHTING_FACTORS) / sizeof(WEIGHTING_FACTORS[0]);

  if ((WT < 0) || (WT >= count)) {
    return 0;
  }
  return TotalDose * WEIGHTING_FACTORS[WT];
}

// ---------------------------------------------------------------------------
// Touch
// ---------------------------------------------------------------------------

bool DisplayPressed() {
  return digitalRead(T_IRQ) == LOW;  // XPT2046 PENIRQ is active low
}
