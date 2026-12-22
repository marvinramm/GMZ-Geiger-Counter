// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Remote.h - commands over the USB serial port, for tests and for the pictures in the documentation.
//
//   shot         sends the picture of the display
//   tap X Y      touches the display, "hold X Y" for one second
//   api {...}    executes a command of the protocol (see docs/PROTOCOL.md)
//   stat         memory and load of the cores

#pragma once

namespace remote {
void loop();  // called in the Arduino loop
}
