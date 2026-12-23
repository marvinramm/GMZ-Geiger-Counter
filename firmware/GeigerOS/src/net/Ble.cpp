// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "Ble.h"

#include <NimBLEDevice.h>
#include <Preferences.h>
#include <freertos/stream_buffer.h>

#include "../app/Api.h"
#include "../app/Io.h"
#include "../app/Settings.h"
#include "../app/Updater.h"
#include "../hal/Board.h"
#include "Web.h"

// Tells the Arduino core not to release the memory of the Bluetooth controller at the start
extern "C" bool bleInUse(void) {
  return true;
}

namespace ble {

#define GMZ_UUID(n) "7a0b000" n "-6d5a-4e0c-9a1e-474d5a303600"

static constexpr size_t MAX_MESSAGE = 2048;
static constexpr uint16_t NONE = BLE_HS_CONN_HANDLE_NONE;
static constexpr uint32_t PAIRING_TIME_MS = 60000;

static SemaphoreHandle_t mutex = xSemaphoreCreateMutex();  // held while other tasks use the stack, so end() can't remove it
static volatile bool running;
static volatile int bonded;                   // the display also shows it while Bluetooth is paused
static NimBLEServer *server;
static NimBLECharacteristic *chInfo, *chLive, *chCommand, *chResponse, *chData;
static volatile uint16_t client = NONE;       // the authenticated connection
static volatile uint16_t link = NONE;         // any connection, also during the pairing
static volatile uint32_t code;
static volatile uint32_t codeSince;
static bool advertising;
static String incoming;

// Update: the Bluetooth task only fills the buffer, the I/O task writes to the flash
static StreamBufferHandle_t stream;
static volatile uint32_t expected;            // next position
static volatile bool draining;
static uint32_t window;

struct Lock {
  Lock() { xSemaphoreTake(mutex, portMAX_DELAY); }
  ~Lock() { xSemaphoreGive(mutex); }
};

static void startAdvertising() {
  if (running && settings::get().ble) advertising = NimBLEDevice::getAdvertising()->start();
}

static String identityText() {
  JsonDocument d;
  api::identity(d.to<JsonObject>());
  String text;
  serializeJson(d, text);
  return text;
}

struct ServerEvents : NimBLEServerCallbacks {
  void onConnect(NimBLEServer *s, NimBLEConnInfo &c) override {
    link = c.getConnHandle();
    advertising = false;  // one app at a time
    incoming = "";
    s->setDataLen(c.getConnHandle(), 251);
  }

  void onDisconnect(NimBLEServer *, NimBLEConnInfo &, int) override {
    client = link = NONE;
    code = 0;
    incoming = "";
    startAdvertising();
  }

  uint32_t onPassKeyDisplay() override {
    uint32_t value;
    do {
      value = esp_random() % 1000000;
    } while (value < 100000 || value == 123456);  // always six digits
    codeSince = millis();
    code = value;
    return value;
  }

  void onAuthenticationComplete(NimBLEConnInfo &c) override {
    code = 0;
    if (c.isEncrypted() && c.isAuthenticated()) {
      client = c.getConnHandle();
      bonded = NimBLEDevice::getNumBonds();
    } else {
      server->disconnect(c.getConnHandle());
    }
  }
};

struct InfoEvents : NimBLECharacteristicCallbacks {
  void onRead(NimBLECharacteristic *c, NimBLEConnInfo &) override {
    c->setValue(identityText().c_str());
  }
};

struct CommandEvents : NimBLECharacteristicCallbacks {
  void onWrite(NimBLECharacteristic *c, NimBLEConnInfo &info) override {
    if (!info.isAuthenticated()) return;
    client = info.getConnHandle();  // a known phone may be encrypted without a new authentication event
    NimBLEAttValue v = c->getValue();
    if (v.length() < 1) return;
    if (incoming.length() + v.length() > MAX_MESSAGE) {
      incoming = "";
      return;
    }
    incoming.concat((const char *)v.data() + 1, v.length() - 1);
    if (v.data()[0] == 1) return;  // more packets follow
    String text = std::move(incoming);
    incoming = "";
    auto run = [text] { api::handle(text.c_str(), text.length(), api::Channel::App, [](const String &answer) { send(answer); }); };
    // The start of an update may have to switch off Wi-Fi first. That doesn't work inside of the Bluetooth task.
    if (text.indexOf("\"fw.begin\"") < 0 || !io::post(run)) run();
  }
};

static void drain() {
  draining = false;
  if (!stream) return;
  uint8_t *block = (uint8_t *)malloc(4096);
  if (!block) return;
  uint32_t reported = updater::status().position;
  while (updater::active()) {
    size_t n = xStreamBufferReceive(stream, block, 4096, pdMS_TO_TICKS(40));
    if (n && updater::write(block, n) != PackageError::None) break;
    uint32_t position = updater::status().position;
    bool complete = position == updater::status().size;
    if (position - reported >= 4096 || (position != reported && (complete || n == 0))) {
      reported = position;
      send("{\"ev\":\"fw\",\"pos\":" + String(position) + "}");
    }
    if (n == 0 || complete) break;
  }
  free(block);
}

static void requestDrain() {
  if (draining) return;
  draining = true;
  if (!io::post(drain)) draining = false;
}

struct DataEvents : NimBLECharacteristicCallbacks {
  void onWrite(NimBLECharacteristic *c, NimBLEConnInfo &info) override {
    if (!info.isAuthenticated() || !stream || !updater::active()) return;
    NimBLEAttValue v = c->getValue();
    if (v.length() < 5) return;
    uint32_t position;
    memcpy(&position, v.data(), 4);
    size_t n = v.length() - 4;
    // Anything out of order is dropped. The app then continues from the last reported position.
    if (position != expected || xStreamBufferSpacesAvailable(stream) < n) return;
    xStreamBufferSend(stream, v.data() + 4, n, 0);
    expected = position + n;
    if (xStreamBufferBytesAvailable(stream) >= 2048 || expected >= updater::status().size) requestDrain();
  }
};

void begin() {
  if (running) return;
  if (!NimBLEDevice::init(board::deviceName().c_str())) {
    NimBLEDevice::deinit(true);
    return;  // the I/O task tries it again
  }
  static ServerEvents serverEvents;
  static InfoEvents infoEvents;
  static CommandEvents commandEvents;
  static DataEvents dataEvents;
  NimBLEDevice::setMTU(512);
  NimBLEDevice::setSecurityAuth(true, true, true);  // bonding, protection against man in the middle, LE Secure Connections
  NimBLEDevice::setSecurityIOCap(BLE_HS_IO_DISPLAY_ONLY);
  NimBLEDevice::setSecurityInitKey(BLE_SM_PAIR_KEY_DIST_ENC | BLE_SM_PAIR_KEY_DIST_ID);
  NimBLEDevice::setSecurityRespKey(BLE_SM_PAIR_KEY_DIST_ENC | BLE_SM_PAIR_KEY_DIST_ID);

  server = NimBLEDevice::createServer();
  server->setCallbacks(&serverEvents, false);
  server->advertiseOnDisconnect(false);
  NimBLEService *service = server->createService(GMZ_UUID("1"));
  using P = NIMBLE_PROPERTY;
  chInfo = service->createCharacteristic(GMZ_UUID("2"), P::READ, 256);
  chLive = service->createCharacteristic(GMZ_UUID("3"), P::NOTIFY, 32);
  chCommand = service->createCharacteristic(GMZ_UUID("4"), P::WRITE | P::WRITE_ENC | P::WRITE_AUTHEN, 512);
  chResponse = service->createCharacteristic(GMZ_UUID("5"), P::NOTIFY, 512);
  chData = service->createCharacteristic(GMZ_UUID("6"), P::WRITE_NR | P::WRITE_ENC | P::WRITE_AUTHEN, 512);
  chInfo->setCallbacks(&infoEvents);
  chCommand->setCallbacks(&commandEvents);
  chData->setCallbacks(&dataEvents);
  service->start();
  server->start();

  NimBLEAdvertising *a = NimBLEDevice::getAdvertising();
  a->addServiceUUID(GMZ_UUID("1"));
  a->enableScanResponse(true);
  a->setName(board::deviceName().c_str());
  bonded = NimBLEDevice::getNumBonds();
  running = true;
  startAdvertising();
}

void end() {
  if (!running) return;
  running = false;
  if (link != NONE) server->disconnect(link);
  for (int i = 0; i < 50 && link != NONE; i++) delay(10);
  Lock lock;
  NimBLEDevice::deinit(true);
  server = nullptr;
  chInfo = chLive = chCommand = chResponse = chData = nullptr;
  client = link = NONE;
  code = 0;
  advertising = false;
  incoming = String();
}

bool active() {
  return running;
}

void poll() {
  if (!running) return;
  bool on = settings::get().ble;
  if (code && millis() - codeSince > PAIRING_TIME_MS) cancelPairing();
  if (on && !advertising && link == NONE) startAdvertising();
  if (!on && advertising) {
    NimBLEDevice::getAdvertising()->stop();
    advertising = false;
  }
  if (!on && link != NONE) server->disconnect(link);
  // The rest of an interrupted packet group
  if (stream && updater::active() && xStreamBufferBytesAvailable(stream)) requestDrain();
  if (stream && !updater::active()) endUpdate();
}

bool linked() {
  return link != NONE;
}

bool connected() {
  return client != NONE;
}

uint32_t pairingCode() {
  return code;
}

void cancelPairing() {
  code = 0;
  Lock lock;
  if (running && link != NONE && client == NONE) server->disconnect(link);
}

int bonds() {
  return bonded;
}

void forgetAll() {
  bonded = 0;
  if (!running) {  // begin() reads the phones from there
    Preferences p;
    if (p.begin("nimble_bond", false)) p.clear();
    p.end();
    return;
  }
  if (link != NONE) server->disconnect(link);
  delay(200);
  NimBLEDevice::deleteAllBonds();
}

int8_t rssi() {
  int8_t value = 0;
  Lock lock;
  if (!running || link == NONE || ble_gap_conn_rssi(link, &value)) return 0;
  return value;
}

void send(const String &json) {
  uint16_t handle = client;
  if (!running || handle == NONE) return;
  uint16_t mtu = server->getPeerMTU(handle);
  size_t part = constrain((int)mtu - 4, 19, 500);  // 3 bytes ATT header, 1 byte for our framing
  uint8_t packet[501];
  for (size_t pos = 0; pos < json.length();) {
    size_t n = min(part, json.length() - pos);
    packet[0] = pos + n < json.length();
    memcpy(packet + 1, json.c_str() + pos, n);
    // The stack has few buffers. When they are full, a short wait is enough.
    int tries = 0;
    while (!chResponse->notify(packet, n + 1, handle)) {
      if (++tries > 100 || client != handle) return;
      delay(10);
    }
    pos += n;
  }
}

void sendLive(const uint8_t *data, size_t length) {
  Lock lock;
  uint16_t handle = client;
  if (running && handle != NONE && !updater::active()) chLive->notify(data, length, handle);
}

PackageError beginUpdate(const PackageHeader &header, uint32_t &position) {
  PackageError e = updater::begin(header, updater::Source::App, position);
  if (e != PackageError::None) return e;
  // Wi-Fi and the buffer don't fit into the memory together. Wi-Fi returns when the update is over,
  // because the I/O task calls web::poll() again then.
  if (!stream) web::suspend();
  // Wi-Fi returns its memory with a short delay. A smaller buffer is only slower.
  for (int tries = 0; !stream && tries < 60; tries++) {
    if (tries) delay(20);
    window = tries < 30 ? UPDATE_WINDOW : tries < 45 ? UPDATE_WINDOW / 2 : UPDATE_WINDOW / 4;
    stream = xStreamBufferCreate(window + 2048, 1);
  }
  if (!stream) {
    updater::abort(PackageError::FlashError);
    return PackageError::FlashError;
  }
  xStreamBufferReset(stream);
  expected = position;
  draining = false;
  if (client != NONE) server->updateConnParams(client, 6, 12, 0, 500);  // short interval for the transfer
  return PackageError::None;
}

uint32_t updateWindow() {
  return window;
}

void endUpdate() {
  if (!stream) return;
  StreamBufferHandle_t old = stream;
  stream = nullptr;
  delay(20);  // a packet that is just arriving
  vStreamBufferDelete(old);
}

}  // namespace ble
