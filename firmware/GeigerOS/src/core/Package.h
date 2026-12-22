// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Package.h - header of a firmware package (.gmz), see docs/PROTOCOL.md. No hardware access.

#pragma once

#include <stddef.h>
#include <stdint.h>

struct __attribute__((packed)) PackageHeader {
  char magic[4];        // "GMZF"
  uint16_t version;     // of the header, 1
  uint16_t minProtocol;
  char model[16];       // hardware the firmware is made for
  uint8_t revMin, revMax;
  uint16_t kind;        // 0 GeigerOS, 1 factory test
  char firmware[16];    // version
  uint32_t size;        // of the image
  uint8_t sha256[32];
  uint8_t reserved[48];
};
static_assert(sizeof(PackageHeader) == 128, "the header has 128 bytes");

enum class PackageError : uint8_t {
  None, NotAPackage, WrongModel, WrongRevision, TooBig, Busy, FlashError, BadChecksum, NoCard, Interrupted
};

// revision 0 = unknown, then only the model is checked
PackageError checkPackage(const PackageHeader &h, const char *model, uint8_t revision, uint32_t maxSize);
const char *errorKey(PackageError e);  // for the protocol
