// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "Package.h"

#include <string.h>

static bool terminated(const char *text, size_t size) {
  return memchr(text, 0, size) != nullptr && text[0] != 0;
}

PackageError checkPackage(const PackageHeader &h, const char *model, uint8_t revision, uint32_t maxSize) {
  if (memcmp(h.magic, "GMZF", 4) || h.version != 1) return PackageError::NotAPackage;
  if (!terminated(h.model, sizeof(h.model)) || !terminated(h.firmware, sizeof(h.firmware))) return PackageError::NotAPackage;
  if (strcmp(h.model, model)) return PackageError::WrongModel;
  if (revision < h.revMin || revision > h.revMax) return PackageError::WrongRevision;
  if (h.size < 64 * 1024 || h.size > maxSize) return PackageError::TooBig;
  return PackageError::None;
}

const char *errorKey(PackageError e) {
  static const char *const KEYS[] = { "", "package", "model", "revision", "size", "busy", "flash", "checksum", "card", "interrupted" };
  return (uint8_t)e < sizeof(KEYS) / sizeof(KEYS[0]) ? KEYS[(uint8_t)e] : "error";
}
