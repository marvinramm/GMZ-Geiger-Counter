// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/codemarv42

#ifndef FUNCTIONS_H
#define FUNCTIONS_H

#include <Arduino.h>

// Display timeout value that means "never switch the backlight off" (61 min)
#define DISPLAY_TIMEOUT_OFF_MS 3660000UL

extern void HardwareInit();
extern void SerialLog();

extern bool BuzzerMode;
extern bool LEDMode;

extern void SetHV(unsigned int level);
extern unsigned int HVLevel;

extern unsigned int DoseLevel;
extern void SetFullDoseLevel();
extern void SetDoseLevel();
extern unsigned int TotalDoseAlertRate;
extern unsigned int DoseAlertRate;
extern unsigned int TotalDoseLevel;

extern void SetMaxDoseRate();
extern unsigned int MaxDoseUnit;
extern float MaxDoseRate;

extern volatile bool TriggerLedOn;
extern void Task1code(void *pvParameters);

extern unsigned int BuzzerCh;
extern void ESPTone(unsigned int frequency, unsigned long duration);
extern void ESPNoTone();

extern void SetDisplayBrightness(unsigned int brightness);
extern unsigned int DBright;
extern unsigned int DTimeout;

extern void writeUnsignedIntIntoEEPROM(int address, unsigned int number);
extern unsigned int readUnsignedIntFromEEPROM(int address);
extern void EepromLoad();
extern void EepromSave();
extern bool EEPROMValid;
extern void ResetEEPROM();

extern unsigned int GetSerialNumber();

extern bool FirstBoot;

#endif
