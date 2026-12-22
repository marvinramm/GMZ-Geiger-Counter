// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Storage.h - micro SD card. Only the I/O task uses these functions.

#pragma once

#include <Arduino.h>
#include <SD.h>

namespace storage {

enum class State : uint8_t { None, Mounted, Error };

State state();
bool inserted();     // from the card detect switch
bool poll();         // mounts a new card, forgets a removed one. True if the state has changed
uint64_t sizeMB();
uint64_t usedMB();

// Creates the next free log file, returns its path or an empty string
String createLog();
extern const char *const LOG_FOLDER;

}  // namespace storage
