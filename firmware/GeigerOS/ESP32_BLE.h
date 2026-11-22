// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/codemarv42

#ifndef ESP32_BLE_H
#define ESP32_BLE_H

extern unsigned int BLEStat;  // 0 - off, 1 - advertising, 2 - connected

extern void BLELoop();
extern void StartBLE();
extern void StopBLE();

#endif
