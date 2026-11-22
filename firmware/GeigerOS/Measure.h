// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/codemarv42

#ifndef MEASURE_H
#define MEASURE_H

#include <Arduino.h>

// Counter tubes
extern bool SelectIntExtTube;
extern void InternTubeInterrupt();
extern void ExternTubeInterrupt();
extern volatile unsigned int InternCurrentCount;
extern volatile unsigned int InternCumulativeCount;
extern volatile unsigned int ExternCurrentCount;
extern volatile unsigned int ExternCumulativeCount;
extern unsigned int GeigerTubeModel;
extern unsigned int DeadTimeCustom;

// Battery
extern float BATVoltage;
extern unsigned int BATPercent;
extern unsigned int BATPixelMaped;
extern void CalculateBATVoltage();
extern bool IsCharging();
extern float ADCTOBAT(float adc);

// Count rate
extern unsigned int CPM;
extern unsigned int AverageSpeed;
extern void CalculateCPM();
extern void UpdateCPMPotency();
extern unsigned int CPMPotency;
extern void ResetCPMArray();

// Real-time clock
extern unsigned int Day, Month, Year, Hour, Minute, Second;
extern void ReadRTC();
extern void SetRTC(unsigned int sec, unsigned int min, unsigned int hour, unsigned int day, unsigned int month, unsigned int year);
extern bool RTCInit();

// Dose
extern void CalculateDose();
extern bool DoseUnit;
extern float DoseRate;
extern float TotalDose;
extern unsigned int DoseUnitSievert;
extern unsigned int DoseUnitRem;
extern unsigned int CustomZeroEffect;
extern float EffectiveDose(int WT);
extern unsigned int CustomHVLevel;

// Touch
extern bool DisplayPressed();

// Timed count
extern float TimedCountCPM;
extern volatile unsigned int TimedCountCurrentCount;
extern unsigned long TimedCountStartTime;

#endif
