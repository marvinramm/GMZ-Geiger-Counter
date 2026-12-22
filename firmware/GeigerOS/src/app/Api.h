// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Api.h - the commands of the app and the web interface, see docs/PROTOCOL.md.

#pragma once

#include <Arduino.h>
#include <ArduinoJson.h>
#include <functional>

namespace api {

using Reply = std::function<void(const String &)>;
enum class Channel : uint8_t { App, Web };

void identity(JsonObject out);

// Executes a command in the I/O task and sends the answer through reply
void handle(const char *json, size_t length, Channel channel, Reply reply);

// Sends an event to everything that is connected
void event(const char *name, std::function<void(JsonObject)> fill);
void live();  // the current values, once per second

}  // namespace api
