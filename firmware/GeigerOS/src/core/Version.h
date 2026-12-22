// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Identity of this firmware. Updates are only accepted if GMZ_HW_MODEL is identical.

#pragma once

#define GEIGEROS_VERSION "2.0.0"
#define GMZ_HW_MODEL     "GMZ-06"
#define GMZ_PROTOCOL     1
#define GMZ_REV_MIN      0  // 0 = revision not set by the factory test
#define GMZ_REV_MAX      255

// 1 - builds the factory test instead of GeigerOS
#ifndef GMZ_FACTORY_TEST
#define GMZ_FACTORY_TEST 0
#endif
