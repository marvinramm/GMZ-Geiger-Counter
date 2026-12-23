// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Ble.h - Bluetooth LE server for the app GMZ Connect, see docs/PROTOCOL.md.

#pragma once

#include <Arduino.h>

#include "../core/Package.h"

namespace ble {

static constexpr uint32_t UPDATE_WINDOW = 12288;  // bytes the app may send ahead

// Only from the I/O task. Bluetooth and Wi-Fi together leave too little memory for the display, see Io.cpp.
void begin();
void end();              // disconnects the app and returns the memory
bool active();
bool linked();           // any connection, also during the pairing
void poll();             // switches Bluetooth on or off according to the settings, called once per second
bool connected();        // an authenticated app is connected
uint32_t pairingCode();  // to be shown on the display, 0 = no pairing in progress
void cancelPairing();
int bonds();
void forgetAll();        // removes all paired phones
int8_t rssi();           // of the connection, 0 if there is none

void send(const String &json);  // called in the I/O task
void sendLive(const uint8_t *data, size_t length);

// Only from the I/O task
PackageError beginUpdate(const PackageHeader &header, uint32_t &position);
uint32_t updateWindow();  // so many bytes may be on the way
void endUpdate();

}  // namespace ble
