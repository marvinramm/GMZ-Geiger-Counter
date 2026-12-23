// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "Api.h"

#include <WiFi.h>
#include <mbedtls/base64.h>

#include "../core/Version.h"
#include "../hal/Board.h"
#include "../hal/Clock.h"
#include "../net/Ble.h"
#include "../net/Web.h"
#include "Device.h"
#include "Io.h"
#include "Settings.h"
#include "Tasks.h"
#include "Updater.h"

namespace api {

using updater::Source;

void identity(JsonObject out) {
  Settings s = settings::get();
  out["proto"] = GMZ_PROTOCOL;
  out["hw"] = GMZ_HW_MODEL;
  out["rev"] = s.revision;
  out["fw"] = GEIGEROS_VERSION;
  out["sn"] = String(board::serialNumber());
  out["name"] = s.name;
  out["flash"] = ESP.getFlashChipSize() >> 20;
}

static void countJson(JsonObject o) {
  static const char *const STATES[] = { "idle", "running", "done" };
  TimedCount t = device::timedCount();
  o["state"] = STATES[(int)t.state];
  o["min"] = t.minutes;
  o["s"] = t.seconds;
  o["counts"] = t.counts;
  o["cpm"] = t.cpm;
  o["err"] = t.error;
  o["rate"] = t.rate;
  o["file"] = t.file;
}

static void calibrationJson(JsonObject o) {
  static const char *const STATES[] = { "idle", "settling", "running", "done", "failed" };
  static const char *const ERRORS[] = { "", "internal", "external", "counts", "range" };
  CalibrationInfo c = device::calibration();
  o["state"] = STATES[(int)c.state];
  o["why"] = ERRORS[(int)c.error];
  o["progress"] = c.progress;
  o["left"] = c.secondsLeft;
  o["int"] = c.internalCpm;
  o["ext"] = c.externalCpm;
  o["factor"] = c.factor;
  o["err"] = c.uncertainty;
}

static bool safeName(const char *name) {  // only log files, no way out of the folder
  if (!name || !*name || strlen(name) > 40) return false;
  for (const char *p = name; *p; p++) {
    if (!isalnum(*p) && *p != '.' && *p != '_' && *p != '-') return false;
  }
  return !strstr(name, "..");
}

// Fills the answer. Returns nullptr or the reason why the command failed.
static const char *execute(const char *cmd, JsonObjectConst in, JsonObject out, Channel channel) {
  auto is = [cmd](const char *name) { return !strcmp(cmd, name); };

  if (is("info")) {
    identity(out);
    Live l = device::live();
    tasks::Load load = tasks::load();
    out["uptime"] = l.uptime;
    out["heap"] = ESP.getFreeHeap();
    out["heapMin"] = ESP.getMinFreeHeap();
    out["cpu0"] = load.core0;
    out["cpu1"] = load.core1;
    out["sd"] = (int)l.sd;
    out["sdMB"] = storage::sizeMB();
    out["sdUsed"] = storage::usedMB();
    out["vbat"] = l.batteryVolts;
    out["cycles"] = roundf(l.cycles * 100) / 100;
    out["ip"] = web::address();
    out["rssi"] = WiFi.isConnected() ? WiFi.RSSI() : 0;
    out["time"] = (uint32_t)time(nullptr);
    out["tested"] = settings::get().factoryTested;
    JsonArray tubes = out["tubes"].to<JsonArray>();
    for (int i = 0; i < TUBE_COUNT; i++) tubes.add(externalTube(i).name);
    return nullptr;
  }
  if (is("get")) {
    settings::toJson(out["set"].to<JsonObject>());
    return nullptr;
  }
  if (is("set")) {
    const char *key = in["key"];
    if (!key) return "key";
    if (!settings::set(key, in["value"])) return "range";
    event("set", [k = String(key)](JsonObject o) { o["key"] = k; });
    return nullptr;
  }
  if (is("time")) {
    time_t t = in["t"] | 0;
    if (t < 1704067200 || t > 4070908800) return "range";
    if (llabs((long long)t - time(nullptr)) > 1) rtc::set(t);
    return nullptr;
  }
  if (is("reset")) {
    String what = in["what"] | "";
    if (what == "dose") device::resetDose();
    else if (what == "max") device::resetMax();
    else if (what == "counts") device::resetCounts();
    else return "range";
    return nullptr;
  }
  if (is("history")) {
    bool seconds = in["sec"] | false;
    float *cpm = (float *)malloc((seconds ? device::SECONDS : device::MINUTES) * sizeof(float));
    if (!cpm) return "memory";
    int n = seconds ? device::secondsHistory(cpm) : device::minutesHistory(cpm);
    JsonArray a = out[seconds ? "sec" : "cpm"].to<JsonArray>();
    for (int i = 0; i < n; i++) a.add(lroundf(cpm[i] * 10) / 10.0);
    free(cpm);
    return nullptr;
  }
  if (is("count.start")) {
    int minutes = in["min"] | 0;
    if (minutes < 1 || minutes > 995) return "range";
    device::startCount(minutes, in["sd"] | false);
    return nullptr;
  }
  if (is("count.stop")) {
    device::stopCount();
    countJson(out);
    return nullptr;
  }
  if (is("count.get")) {
    countJson(out);
    return nullptr;
  }
  if (is("cal.start")) {
    int minutes = in["min"] | 0;
    if (minutes < 1 || minutes > 240) return "range";
    device::startCalibration(minutes);
    return nullptr;
  }
  if (is("cal.get")) {
    calibrationJson(out);
    return nullptr;
  }
  if (is("cal.stop")) {
    device::stopCalibration();
    return nullptr;
  }
  if (is("cal.apply")) return device::applyCalibration() ? nullptr : "state";

  if (is("files")) {
    if (storage::state() != storage::State::Mounted) return "card";
    int skip = in["skip"] | 0, n = 0;
    File dir = SD.open(storage::LOG_FOLDER);
    JsonArray a = out["files"].to<JsonArray>();
    out["more"] = false;
    for (File f = dir.openNextFile(); f; f = dir.openNextFile()) {
      if (f.isDirectory() || skip-- > 0) continue;
      if (++n > 20) {
        out["more"] = true;
        break;
      }
      JsonObject o = a.add<JsonObject>();
      o["name"] = String(f.name());
      o["size"] = f.size();
    }
    return nullptr;
  }
  if (is("file")) {
    if (storage::state() != storage::State::Mounted) return "card";
    const char *name = in["name"];
    if (!safeName(name)) return "range";
    File f = SD.open(String(storage::LOG_FOLDER) + "/" + name);
    if (!f) return "card";
    uint32_t pos = in["pos"] | 0;
    char *text = (char *)malloc(1025);
    if (!text) return "memory";
    f.seek(min<uint32_t>(pos, f.size()));
    int n = max(0, (int)f.read((uint8_t *)text, 1024));
    // Never cut through a UTF-8 character
    while (n > 0 && pos + n < f.size() && ((uint8_t)text[n - 1] & 0x80)) n--;
    text[n] = 0;
    out["size"] = f.size();
    out["next"] = pos + n;
    out["text"] = String(text);
    free(text);
    return nullptr;
  }
  if (is("file.delete")) {
    if (storage::state() != storage::State::Mounted) return "card";
    const char *name = in["name"];
    if (!safeName(name)) return "range";
    return SD.remove(String(storage::LOG_FOLDER) + "/" + name) ? nullptr : "card";
  }

  if (is("fw.begin")) {
    PackageHeader header;
    size_t n = 0;
    const char *text = in["header"] | "";
    if (mbedtls_base64_decode((uint8_t *)&header, sizeof(header), &n, (const uint8_t *)text, strlen(text)) || n != sizeof(header)) return "package";
    uint32_t position = 0;
    PackageError e = channel == Channel::App ? ble::beginUpdate(header, position) : PackageError::NotAPackage;
    if (e != PackageError::None) return errorKey(e);
    out["pos"] = position;
    out["window"] = ble::updateWindow();
    return nullptr;
  }
  if (is("fw.end")) {
    ble::endUpdate();
    PackageError e = updater::finish();
    if (e != PackageError::None) return errorKey(e);
    updater::restartSoon();
    return nullptr;
  }
  if (is("fw.abort")) {
    ble::endUpdate();
    updater::abort();
    return nullptr;
  }

  if (is("wifi")) {
    String mode = in["mode"] | "";
    int m = mode == "off" ? 0 : mode == "ap" ? 1 : mode == "sta" ? 2 : -1;
    if (m < 0) return "range";
    String ssid = in["ssid"] | "", pass = in["pass"] | "";
    if (m == 2 && (ssid.length() > 32 || pass.length() > 63 || (ssid.isEmpty() && settings::get().ssid.isEmpty()))) return "range";
    settings::edit([&](Settings &s) {
      s.wifi = m;
      if (m == 2 && ssid.length()) {
        s.ssid = ssid;
        s.wifiPass = pass;
      }
    });
    return nullptr;
  }
  if (is("wifi.get")) {
    Settings s = settings::get();
    out["mode"] = s.wifi == 0 ? "off" : s.wifi == 1 ? "ap" : "sta";
    out["ssid"] = s.wifi == 1 ? web::apName() : s.ssid;
    // The app is paired and gets the password, so it can offer to connect
    if (channel == Channel::App && s.wifi == 1) out["pass"] = s.apPass;
    out["ip"] = web::address();
    out["connected"] = s.wifi == 1 || WiFi.isConnected();
    return nullptr;
  }
  if (is("wifi.scan")) {
    if (settings::get().wifi == 0) WiFi.mode(WIFI_STA);
    int n = WiFi.scanNetworks();
    JsonArray a = out["nets"].to<JsonArray>();
    for (int i = 0; i < min(n, 15); i++) {
      JsonObject o = a.add<JsonObject>();
      o["ssid"] = WiFi.SSID(i);
      o["rssi"] = WiFi.RSSI(i);
      o["open"] = WiFi.encryptionType(i) == WIFI_AUTH_OPEN;
    }
    WiFi.scanDelete();
    if (settings::get().wifi == 0) WiFi.mode(WIFI_OFF);
    return n < 0 ? "wifi" : nullptr;
  }
  if (is("beep")) {
    device::identify();
    return nullptr;
  }
  if (is("silence")) {
    device::silenceAlarm();
    return nullptr;
  }
  if (is("restart") || is("off") || is("factory")) {
    if (is("factory")) {
      if (!(in["confirm"] | false)) return "confirm";
      settings::factoryReset(true);
      settings::saveIfNeeded(true);
      io::post([] {  // after the answer to this command
        delay(800);
        ble::forgetAll();
        web::logoutAll();
        board::restart();
      });
      return nullptr;
    }
    settings::saveIfNeeded(true);
    if (is("off")) {
      xTaskCreate([](void *) { delay(500); board::powerOff(); }, "off", 2560, nullptr, 5, nullptr);
    } else {
      updater::restartSoon();
    }
    return nullptr;
  }
  return "unknown";
}

void handle(const char *json, size_t length, Channel channel, Reply reply) {
  String text;
  if (!text.concat(json, length)) return;
  bool ok = io::post([text, channel, reply] {
    JsonDocument in, out;
    JsonObject o = out.to<JsonObject>();
    const char *error = "json";
    if (!deserializeJson(in, text) && in["cmd"].is<const char *>()) {
      o["id"] = in["id"];
      o["ok"] = true;
      error = execute(in["cmd"], in.as<JsonObjectConst>(), o, channel);
    }
    if (error) {
      out.clear();
      o = out.to<JsonObject>();
      o["id"] = in["id"];
      o["ok"] = false;
      o["err"] = error;
    }
    String answer;
    serializeJson(out, answer);
    reply(answer);
  });
  if (!ok) reply("{\"ok\":false,\"err\":\"busy\"}");
}

void event(const char *name, std::function<void(JsonObject)> fill) {
  if (!ble::connected() && !web::clients()) return;
  io::post([name, fill] {
    JsonDocument d;
    JsonObject o = d.to<JsonObject>();
    o["ev"] = name;
    fill(o);
    String text;
    serializeJson(d, text);
    ble::send(text);
    web::broadcast(text);
  });
}

void live() {
  bool app = ble::connected();
  if (!app && !web::clients()) return;
  Live l = device::live();
  Settings s = settings::get();
  uint8_t flags = l.input | l.charging << 1 | (l.sd == storage::State::Mounted) << 2 | l.alarm << 3
                  | (device::timedCount().state == TimedCount::State::Running) << 4
                  | (device::calibration().state == Calibration::State::Running || device::calibration().state == Calibration::State::Settling) << 5
                  | s.sound << 6 | (s.wifi != 0) << 7;
  if (app) {
    struct __attribute__((packed)) {
      uint8_t version, flags, battery, level;
      uint32_t cpm, counts;
      float rate, dose, maxRate;
      uint16_t volts, cps;
    } p = { 1, flags, l.battery, (uint8_t)l.level, (uint32_t)lroundf(l.cpm), l.counts, l.rate, l.dose, l.maxRate, l.volts, l.cps };
    static_assert(sizeof(p) == 28, "see docs/PROTOCOL.md");
    ble::sendLive((const uint8_t *)&p, sizeof(p));
  }
  if (web::clients()) {
    char text[256];
    snprintf(text, sizeof(text),
             "{\"ev\":\"live\",\"flags\":%u,\"bat\":%u,\"level\":%u,\"cpm\":%.0f,\"counts\":%u,\"rate\":%.5f,\"dose\":%.5f,\"max\":%.5f,\"volts\":%u,\"cps\":%u,\"err\":%.3f}",
             flags, l.battery, (unsigned)l.level, l.cpm, (unsigned)l.counts, l.rate, l.dose, l.maxRate, l.volts, l.cps, l.error);
    web::broadcast(text);
  }
}

}  // namespace api
