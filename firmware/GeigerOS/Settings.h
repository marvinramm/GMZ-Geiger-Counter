// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/codemarv42
//
// Build configuration. Adjust these before compiling.

#ifndef SETTINGS_H
#define SETTINGS_H

#define GEIGEROS_VERSION "1.5.0"
#define GMZ_MODEL_NR     6

// Hardware variant
//   0 - PRO   (internal J305 tube + external BNC input, RTC, SD)
//   1 - Lite  (internal tube only, no RTC, SD card or USB-serial converter)
//   2 - Lite+ (external BNC input only)
#ifndef TYPE
#define TYPE 0  // can be overridden with -DTYPE=n
#endif

// Optional logos on the boot screen (see Bitmap.cpp, CustomLogoSmall1/2)
//   0 - none, 1 - one logo, 2 - two logos
#define BITMAP_MODE 0

// Serial output: 0 - off, 1 - status messages, 2 - status + measurement log every second
#define LOG           1
#define SERIAL_OUTPUT 1  // 0 - Serial not started, 1 - 115200 baud

// Restricted mode locks touch calibration, date/time, update and factory reset
// (e.g. for classroom use) until a file /ADMIN.txt is found on the SD card
#define RESTRICTED_MODE 0

// Factory defaults
#define STD_LANGUAGE     1       // 0 - German, 1 - English
#define STD_TIME_FORMAT  0       // 0 - 24 h, 1 - 12 h
#define STD_ACCENT_COLOR 0x3B8F  // RGB565

#endif
