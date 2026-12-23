// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "Updater.h"

#include <esp_ota_ops.h>
#include <mbedtls/sha256.h>

#include "../core/Version.h"
#include "../hal/Board.h"
#include "../hal/Storage.h"
#include "Settings.h"

// The new version has to confirm itself (confirm()), otherwise the boot loader returns to the old one
extern "C" bool verifyRollbackLater() {
  return true;
}

namespace updater {

static SemaphoreHandle_t mutex = xSemaphoreCreateMutex();
static Status current;
static PackageHeader package;
static const esp_partition_t *target;
static esp_ota_handle_t handle;
static bool opened;
static volatile bool running;
static volatile uint32_t lastData;

static constexpr uint32_t TIMEOUT_MS = 5 * 60 * 1000;  // an interrupted transfer can be continued this long

struct Lock {
  Lock() { xSemaphoreTake(mutex, portMAX_DELAY); }
  ~Lock() { xSemaphoreGive(mutex); }
};

static void close() {
  if (opened) esp_ota_abort(handle);
  opened = false;
  running = false;
}

static PackageError fail(PackageError e) {
  close();
  current.state = State::Failed;
  current.error = e;
  return e;
}

Status status() {
  Lock lock;
  if (running && millis() - lastData > TIMEOUT_MS) fail(PackageError::Interrupted);
  return current;
}

bool active() {
  return running;
}

void clear() {
  Lock lock;
  if (!running && current.state == State::Failed) current = Status();
}

bool layoutOk() {
  const esp_partition_t *p = esp_ota_get_next_update_partition(nullptr);
  return p && p->size >= 0x500000;
}

PackageError begin(const PackageHeader &header, Source source, uint32_t &position) {
  Lock lock;
  if (running) {
    if (source == current.source && !memcmp(&header, &package, sizeof(header))) {
      lastData = millis();
      position = current.position;
      return PackageError::None;
    }
    if (millis() - lastData < 10000) return PackageError::Busy;
    close();
  }
  current = Status();
  current.source = source;
  target = esp_ota_get_next_update_partition(nullptr);
  PackageError e = checkPackage(header, GMZ_HW_MODEL, settings::get().revision, target ? target->size : 0);
  if (e != PackageError::None) return fail(e);
  strlcpy(current.version, header.firmware, sizeof(current.version));

  // Nothing has been erased up to here
  esp_err_t started = esp_ota_begin(target, OTA_WITH_SEQUENTIAL_WRITES, &handle);
  if (started != ESP_OK) {
    log_e("esp_ota_begin: %s", esp_err_to_name(started));
#ifdef GMZ_DEBUG
    Serial.printf("esp_ota_begin: %s, %u free\n", esp_err_to_name(started), (unsigned)esp_get_free_heap_size());
#endif
    return fail(PackageError::FlashError);
  }
  opened = true;
  package = header;
  current.state = State::Receiving;
  current.size = header.size;
  position = 0;
  lastData = millis();
  running = true;
  return PackageError::None;
}

PackageError write(const uint8_t *data, size_t length) {
  Lock lock;
  if (!running) return current.error == PackageError::None ? PackageError::Interrupted : current.error;
  if (length > current.size - current.position) return fail(PackageError::TooBig);
  if (esp_ota_write(handle, data, length) != ESP_OK) return fail(PackageError::FlashError);
  current.position += length;
  lastData = millis();
  return PackageError::None;
}

// Checks what is really stored, not what was received
static bool hashOfFlash(uint8_t *digest) {
  uint8_t *block = (uint8_t *)malloc(4096);
  if (!block) return false;
  mbedtls_sha256_context c;
  mbedtls_sha256_init(&c);
  mbedtls_sha256_starts(&c, 0);
  bool ok = true;
  for (uint32_t at = 0; ok && at < current.size; at += 4096) {
    size_t n = min<uint32_t>(4096, current.size - at);
    ok = esp_partition_read(target, at, block, n) == ESP_OK;
    mbedtls_sha256_update(&c, block, n);
  }
  mbedtls_sha256_finish(&c, digest);
  mbedtls_sha256_free(&c);
  free(block);
  return ok;
}

PackageError finish() {
  Lock lock;
  if (!running) return PackageError::Interrupted;
  if (current.position != current.size) return fail(PackageError::Interrupted);
  opened = false;  // esp_ota_end() releases the handle even if it fails
  uint8_t digest[32];
  if (esp_ota_end(handle) != ESP_OK || !hashOfFlash(digest) || memcmp(digest, package.sha256, 32)) return fail(PackageError::BadChecksum);
  if (esp_ota_set_boot_partition(target) != ESP_OK) return fail(PackageError::FlashError);
  running = false;
  current.state = State::Done;
  return PackageError::None;
}

void abort(PackageError reason) {
  Lock lock;
  if (running) fail(reason);
}

void restartSoon() {
  settings::saveIfNeeded(true);
  xTaskCreate([](void *) {
    delay(2500);  // so the answer still arrives and the display shows the result
    board::restart();
  }, "restart", 2048, nullptr, 5, nullptr);
}

void checkCard() {
  static const char *const FILE_NAME = "/firmware.gmz";
  static const char *const DONE_NAME = "/firmware.done";
  if (SD.exists("/RESET.txt")) {
    SD.remove("/RESET.txt");
    settings::factoryReset(false);
    restartSoon();
    return;
  }
  if (!SD.exists(FILE_NAME)) return;
  // Renamed first: with the old name the device would install it again after every start
  if (SD.exists(DONE_NAME)) SD.remove(DONE_NAME);
  if (!SD.rename(FILE_NAME, DONE_NAME)) return;
  File f = SD.open(DONE_NAME);
  PackageHeader header;
  uint32_t position;
  if (!f || f.read((uint8_t *)&header, sizeof(header)) != sizeof(header)) {
    Lock lock;
    fail(PackageError::NotAPackage);
    return;
  }
  if (begin(header, Source::Card, position) != PackageError::None) return;
  f.seek(sizeof(header) + position);
  uint8_t *buffer = (uint8_t *)malloc(4096);
  while (buffer && active()) {
    size_t n = f.read(buffer, 4096);
    if (n == 0 || n > 4096 || write(buffer, min<size_t>(n, header.size)) != PackageError::None) break;
    delay(1);
    if (status().position == header.size) break;
  }
  free(buffer);
  f.close();
  if (active() && finish() == PackageError::None) restartSoon();
}

void confirm() {
  static bool done;
  if (done) return;
  done = true;
  esp_ota_mark_app_valid_cancel_rollback();
}

}  // namespace updater
