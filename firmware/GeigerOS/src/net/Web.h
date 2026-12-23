// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Web.h - Wi-Fi and the web interface, see docs/PROTOCOL.md.

#pragma once

#include <Arduino.h>

namespace web {

void poll();        // starts and stops Wi-Fi according to the settings, called once per second
void suspend();     // frees the memory of Wi-Fi until the next poll(), only from the I/O task
String apName();
String address();   // IP address, empty if there is no connection
String url();
bool wanted();   // according to the settings
bool active();   // Wi-Fi is on
bool visited();  // a browser has opened a connection since then
bool running();
int clients();      // logged-in browsers
uint32_t pin();     // to be shown when a browser wants to log in, 0 = nobody is waiting
uint32_t currentPin();
void hidePin();
void logoutAll();

void broadcast(const String &json);

}  // namespace web
