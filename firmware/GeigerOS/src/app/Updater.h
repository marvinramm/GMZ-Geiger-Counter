// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Updater.h - installs firmware packages from the app, the web interface and the SD card.
// The running version stays untouched until the new one has been checked completely.

#pragma once

#include <Arduino.h>

#include "../core/Package.h"

namespace updater {

enum class State : uint8_t { Idle, Receiving, Done, Failed };
enum class Source : uint8_t { App, Web, Card };

struct Status {
  State state = State::Idle;
  Source source = Source::App;
  PackageError error = PackageError::None;
  uint32_t size = 0, position = 0;
  char version[16] = "";
};

Status status();
bool active();        // a transfer is running
void clear();         // after the user has read an error

// position: where to continue, after an interrupted transfer of the same package
PackageError begin(const PackageHeader &header, Source source, uint32_t &position);
PackageError write(const uint8_t *data, size_t length);
PackageError finish();  // checks the SHA-256 and selects the new version for the next start
void abort(PackageError reason = PackageError::Interrupted);
void restartSoon();

void checkCard();     // installs /firmware.gmz if there is one, called in the I/O task
void confirm();       // this version works, don't return to the previous one
bool layoutOk();      // false with the partition table of GeigerOS 1.x

}  // namespace updater
