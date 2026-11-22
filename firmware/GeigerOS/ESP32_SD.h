// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/codemarv42

#ifndef ESP32_SD_H
#define ESP32_SD_H

#include <Arduino.h>

extern unsigned int SDStat;
extern uint8_t cardType;
extern bool TimedCountSDLoggingStatus;
extern bool RestrictedModeStat;

extern void SDInit();
extern void UpdateSDStat();
extern void TimingCountSDLog();
extern void SearchForFirmware();
extern void progressCallBack(size_t currSize, size_t totalSize);

#endif
