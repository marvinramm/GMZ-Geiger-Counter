// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// PagesMenu.cpp - the menu and all settings.

#include <WiFi.h>
#include <esp_heap_caps.h>

#include "../app/Io.h"
#include "../app/Settings.h"
#include "../app/Tasks.h"
#include "../app/Updater.h"
#include "../core/Version.h"
#include "../hal/Board.h"
#include "../hal/Clock.h"
#include "../net/Ble.h"
#include "../net/Web.h"
#include "Format.h"
#include "Forms.h"
#include "Lvgl.h"
#include "Ui.h"

using namespace theme;

namespace ui {

template<typename V> static void change(const char *key, V v) {
  JsonDocument d;
  d.set(v);
  settings::set(key, d.as<JsonVariantConst>());
}

static lv_obj_t *wide(lv_obj_t *b) {
  lv_obj_set_width(b, lv_pct(100));
  return b;
}

// A page with one choice from a list
static void openChoice(S title, std::vector<String> names, int selected, std::function<void(int)> choose) {
  open(title, [=](lv_obj_t *page) {
    lv_obj_t *c = card(page);
    for (int i = 0; i < (int)names.size(); i++) {
      lv_obj_t *r = row(c, 10);
      lv_obj_set_size(r, lv_pct(100), 48);
      lv_obj_set_style_radius(r, 12, 0);
      lv_obj_set_style_bg_color(r, rgb(LINE), LV_STATE_PRESSED);
      lv_obj_set_style_bg_opa(r, LV_OPA_COVER, LV_STATE_PRESSED);
      lv_obj_set_flex_grow(label(r, names[i].c_str()), 1);
      if (i == selected) lv_obj_set_style_text_color(icon(r, ICON_CHECK, &icons_16), accentLight(), 0);
      onTap(r, [choose, i] {
        choose(i);
        back();
      });
    }
  });
}

// --- General ---------------------------------------------------------------------------

static void openDateTime() {
  open(S::DateTime, [](lv_obj_t *page) {
    Action save = forms::dateTime(page);
    switchRow(card(page), ICON_CLOCK, T(S::Time12), settings::get().time12, [](bool on) { change("t12", on); });
    wide(button(page, ICON_CHECK, T(S::Save), Kind::Primary, [save] {
      save();
      back();
    }));
  });
}

static void openName() {
  open(S::DeviceName, [](lv_obj_t *page) {
    auto field = std::make_shared<lv_obj_t *>();
    auto save = [field] { if (forms::saveName(*field)) back(); };
    *field = forms::nameInput(page, lv_obj_get_parent(page), save);
    paragraph(page, T(S::NameInfo));
    wide(button(page, ICON_CHECK, T(S::Save), Kind::Primary, save));
  });
}

static void openGeneral() {
  open(S::General, [](lv_obj_t *page) {
    Settings s = settings::get();
    lv_obj_t *c = card(page);
    linkRow(c, ICON_FILE, T(S::DeviceName), s.name.c_str(), openName);
    linkRow(c, ICON_GLOBE, T(S::Language), LANGUAGE_NAMES[s.language], [s] {
      openChoice(S::Language, std::vector<String>(LANGUAGE_NAMES, LANGUAGE_NAMES + LANGUAGES), s.language, [](int i) { change("lang", i); });
    });
    linkRow(c, ICON_RADIATION, T(S::Unit), s.unit ? "Rem" : "Sievert", [s] {
      openChoice(S::Unit, { "Sievert (µSv/h)", "Rem (mRem/h)" }, s.unit, [](int i) { change("unit", i); });
    });
    static const S MODES[] = { S::Automatic, S::Fast, S::Medium, S::Slow };
    linkRow(c, ICON_CHART, T(S::Averaging), T(MODES[s.averaging]), [s] {
      openChoice(S::Averaging, { T(MODES[0]), T(MODES[1]), T(MODES[2]), T(MODES[3]) }, s.averaging, [](int i) { change("avg", i); });
    });
    linkRow(c, ICON_CLOCK, T(S::DateTime), "", openDateTime);
    lv_obj_t *c2 = card(page);
    switchRow(c2, ICON_LEAF, T(S::PowerSave), s.powerSave, [](bool on) { change("save", on); });
  });
}

// --- Display ------------------------------------------------------------------------------

static void openDisplay() {
  open(S::Display, [](lv_obj_t *page) {
    Settings s = settings::get();
    lv_obj_t *c = card(page);
    forms::brightness(c);
    static const uint8_t TIMES[] = { 1, 2, 5, 10, 20, 30, 60, 0 };
    int now = 7;
    for (int i = 0; i < 7; i++) {
      if (TIMES[i] >= s.timeout && s.timeout) {
        now = i;
        break;
      }
    }
    sliderRow(c, T(S::DisplayOff), 0, 7, now, [](int i) { return TIMES[i] ? String(TIMES[i]) + " min" : String(T(S::Never)); },
              [](int i, bool done) { if (done) change("timeout", TIMES[i]); });

    lv_obj_t *c2 = card(page);
    lv_obj_set_style_pad_ver(c2, 12, 0);
    lv_obj_set_style_pad_row(c2, 12, 0);
    forms::accentColors(c2);
    forms::mainViews(c2);

    lv_obj_t *c3 = card(page);
    switchRow(c3, ICON_ROTATE, T(S::RotateDisplay), s.flipped, [](bool on) { change("flip", on); });
    linkRow(c3, ICON_HAND, T(S::TouchCalibration), "", [] { runTouchCalibration([] {}); });
  });
}

// --- Sound and alarm --------------------------------------------------------------------------

static void openSound() {
  open(S::SoundAlarm, [](lv_obj_t *page) {
    Settings s = settings::get();
    lv_obj_t *c = card(page);
    switchRow(c, ICON_VOLUME, T(S::Clicks), s.sound, [](bool on) { change("sound", on); });
    switchRow(c, ICON_BULB, T(S::StatusLight), s.led, [](bool on) { change("led", on); });
    lv_obj_t *c2 = card(page);
    lv_obj_set_style_pad_ver(c2, 12, 0);
    forms::alarmLimits(c2);
  });
}

// --- Tubes ----------------------------------------------------------------------------------------

static String factorText(float f) {
  return format::number(f, f < 0.001f ? 6 : 5);  // (uSv/h) per CPM
}

static void openCalibration() {
  static int minutes = 10;
  open(S::Calibrate, [](lv_obj_t *page) {
    CalibrationInfo i = device::calibration();
    using State = Calibration::State;
    bool running = i.state == State::Settling || i.state == State::Running;
    lv_obj_t *c = card(page);
    lv_obj_set_style_pad_all(c, 16, 0);
    lv_obj_set_style_pad_row(c, 12, 0);

    if (i.state == State::Idle) {
      lv_obj_set_style_text_color(icon(c, ICON_BALANCE), accentLight(), 0);
      paragraph(c, T(S::CalibrationInfo), TEXT);
      stepRow(c, T(S::Duration), String(minutes) + " min", [](int d) {
        minutes = constrain(minutes + d * (minutes + (d > 0) > 10 ? 5 : 1), 1, 240);
        return String(minutes) + " min";
      });
      paragraph(c, (String("× 2: ") + T(S::PerTube)).c_str());
      show(lv_obj_get_child(c, -1), settings::get().volts(0) != settings::get().volts(1));
      wide(button(page, ICON_PLAY, T(S::Start), Kind::Primary, [] {
        device::startCalibration(minutes);
        rebuild();
      }));
    } else if (running) {
      lv_obj_t *head = row(c);
      lv_obj_set_width(head, lv_pct(100));
      lv_obj_t *time = label(head, "", &font_number);
      lv_obj_set_flex_grow(time, 1);
      lv_obj_t *percent = label(head, "", &font_title, MUTED);
      lv_obj_t *bar = lv_bar_create(c);
      lv_obj_set_size(bar, lv_pct(100), 10);
      lv_obj_set_style_bg_color(bar, rgb(LINE), 0);
      lv_obj_set_style_bg_opa(bar, LV_OPA_COVER, 0);
      lv_obj_set_style_bg_color(bar, accentLight(), LV_PART_INDICATOR);
      paragraph(c, T(S::CalibrationWait));
      lv_obj_t *c2 = card(page);
      lv_obj_t *vi = valueRow(c2, (String(T(S::Internal)) + "  CPM").c_str(), "");
      lv_obj_t *ve = valueRow(c2, (String(T(S::External)) + "  CPM").c_str(), "");
      wide(button(page, ICON_STOP, T(S::Stop), Kind::Danger, [] {
        device::stopCalibration();
        rebuild();
      }));
      setUpdate([=] {
        CalibrationInfo n = device::calibration();
        if (n.state != State::Settling && n.state != State::Running) {
          rebuild();
          return;
        }
        setText(time, format::duration(n.secondsLeft));
        setText(percent, String(n.progress) + " %");
        if (lv_bar_get_value(bar) != n.progress) lv_bar_set_value(bar, n.progress, LV_ANIM_OFF);
        setText(vi, format::number(n.internalCpm, 1));
        setText(ve, format::number(n.externalCpm, 1));
      });
    } else if (i.state == State::Done) {
      lv_obj_set_style_text_color(icon(c, ICON_CHECK), rgb(GOOD), 0);
      heading(c, T(S::CalibrationDone));
      valueRow(c, (String(T(S::Internal)) + "  CPM").c_str(), format::number(i.internalCpm, 1).c_str());
      valueRow(c, (String(T(S::External)) + "  CPM").c_str(), format::number(i.externalCpm, 1).c_str());
      valueRow(c, T(S::Factor), factorText(i.factor).c_str());
      valueRow(c, T(S::Uncertainty), ("±" + format::number(i.uncertainty * 100, 1) + " %").c_str());
      wide(button(page, ICON_CHECK, T(S::Apply), Kind::Primary, [] {
        device::applyCalibration();
        back();
      }));
      wide(button(page, nullptr, T(S::Discard), Kind::Plain, [] {
        device::stopCalibration();
        rebuild();
      }));
    } else {
      static const S WHY[] = { S::OutOfRange, S::NoInternalPulses, S::NoExternalPulses, S::TooFewCounts, S::OutOfRange };
      lv_obj_set_style_text_color(icon(c, ICON_WARNING), rgb(WARN), 0);
      heading(c, T(S::CalibrationFailed));
      paragraph(c, T(WHY[(int)i.error]), TEXT);
      wide(button(page, nullptr, T(S::Ok), Kind::Primary, [] {
        device::stopCalibration();
        rebuild();
      }));
    }
  });
}

void openTube() {
  open(S::Tube, [](lv_obj_t *page) {
    Settings s = settings::get();
    segments(page, { T(S::Internal), T(S::External) }, s.input, [](int i) { change("input", i); });
    lv_obj_t *c = card(page);
    if (s.input == 0) {
      valueRow(c, T(S::Tube), device::tubeName(0));
    } else {
      std::vector<String> names;
      for (int i = 0; i < TUBE_COUNT; i++) names.push_back(externalTube(i).name);
      linkRow(c, ICON_ATOM, T(S::Tube), names[s.tube].c_str(), [names, s] {
        openChoice(S::ExternalModel, names, s.tube, [](int i) { change("tube", i); });
      });
    }
    if (s.input == 1 && s.tube == TUBE_CUSTOM) {
      stepRow(c, T(S::Voltage), String(s.customVolts) + " V", [](int d) {
        change("cVolts", constrain(settings::get().customVolts + 50 * d, 250, 450));
        return String(settings::get().customVolts) + " V";
      });
      stepRow(c, T(S::DeadTime), String(s.customDead) + " µs", [](int d) {
        change("cDead", constrain(settings::get().customDead + 10 * d, 10, 5000));
        return String(settings::get().customDead) + " µs";
      });
      stepRow(c, T(S::Factor), format::number(s.customFactor, 5), [](int d) {
        float f = settings::get().customFactor;
        float step = f + (d > 0) * 1e-6f < 0.001f ? 0.00005f : f < 0.0099f ? 0.0001f : 0.001f;
        change("cFactor", constrain(f + d * step, 0.00005f, 0.5f));
        return format::number(settings::get().customFactor, 5);
      });
    } else {
      valueRow(c, T(S::Voltage), (String(s.volts(s.input)) + " V").c_str());
      valueRow(c, T(S::DeadTime), (String(s.deadTime(s.input)) + " µs").c_str());
    }
    bool calibrated = s.input == 1 && s.calibrated[s.tube] > 0;
    if (s.input == 0 || s.tube != TUBE_CUSTOM || calibrated) valueRow(c, (String(T(S::Factor)) + " (" + T(calibrated ? S::Calibrated : S::DataSheet) + ")").c_str(), factorText(s.factor(s.input)).c_str());
    if (s.input == 1) {
      wide(button(page, ICON_BALANCE, T(S::Calibrate), Kind::Primary, openCalibration));
      if (calibrated) {
        wide(button(page, ICON_TRASH, T(S::UseDataSheet), Kind::Plain, [] {
          settings::edit([](Settings &x) { x.calibrated[x.tube] = 0; });
          rebuild();
        }));
      }
    }
  });
}

// --- Bluetooth --------------------------------------------------------------------------------------

void openBluetooth() {
  open(S::Bluetooth, [](lv_obj_t *page) {
    Settings s = settings::get();
    lv_obj_t *c = card(page);
    switchRow(c, ICON_BLUETOOTH, T(S::Bluetooth), s.ble, [](bool on) {
      change("ble", on);
      rebuild();
    });
    if (!s.ble) return;
    lv_obj_t *state = valueRow(c, "Status", "");
    lv_obj_t *phones = valueRow(c, T(S::PairedPhones), "");
    lv_obj_t *c2 = card(page);
    lv_obj_set_style_pad_all(c2, 16, 0);
    lv_obj_set_style_pad_row(c2, 10, 0);
    lv_obj_set_flex_align(c2, LV_FLEX_ALIGN_START, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
    lv_obj_set_style_text_color(icon(c2, ICON_PHONE), accentLight(), 0);
    lv_obj_t *t = paragraph(c2, T(s.wifi ? S::BlePaused : S::BleInfo));
    lv_obj_set_style_text_align(t, LV_TEXT_ALIGN_CENTER, 0);
    label(c2, board::deviceName().c_str(), &font_title);
    wide(button(page, ICON_TRASH, T(S::ForgetPhones), Kind::Plain, [] {
      ask(S::ForgetPhones, S::ForgetPhones, S::Ok, Kind::Danger, [] { io::post(ble::forgetAll); });
    }));
    setUpdate([=] {
      setText(state, T(ble::connected() ? S::Connected : ble::active() ? S::NotConnected : S::Paused));
      setColor(state, ble::connected() ? rgb(GOOD) : rgb(TEXT));
      setText(phones, String(ble::bonds()));
    });
  });
}

// --- Wi-Fi ---------------------------------------------------------------------------------------------

static void openPassword(String ssid) {
  openTitled(ssid, [ssid](lv_obj_t *page) {
    auto field = std::make_shared<lv_obj_t *>();
    auto join = [field, ssid] {
      String pass = lv_textarea_get_text(*field);
      if (pass.length() && pass.length() < 8) return;  // WPA needs at least 8 characters
      settings::edit([&](Settings &s) {
        s.wifi = 2;
        s.ssid = ssid;
        s.wifiPass = pass;
      });
      back();
      back();
    };
    *field = forms::textInput(page, lv_obj_get_parent(page), "", T(S::Password), 63, join);
    wide(button(page, ICON_CHECK, T(S::Continue), Kind::Primary, join));
  });
}

static void openNetworks() {
  // The scan runs in the background. In access point mode the radio needs both modes for it.
  io::post([] {
    if (WiFi.getMode() == WIFI_OFF) WiFi.mode(WIFI_STA);
    else if (WiFi.getMode() == WIFI_AP) WiFi.mode(WIFI_AP_STA);
    WiFi.scanDelete();
    WiFi.scanNetworks(true);
  });
  open(S::ChooseNetwork, [](lv_obj_t *page) {
    lv_obj_t *c = card(page);
    lv_obj_t *wait = label(c, T(S::Searching), &font_text, MUTED);
    lv_obj_set_style_pad_ver(wait, 14, 0);
    auto since = std::make_shared<uint32_t>(millis());
    setUpdate([=] {
      if (*since == 0 || millis() - *since < 1000) return;
      int n = WiFi.scanComplete();
      if (n < 0 && millis() - *since < 15000) return;
      *since = 0;
      if (n > 0) lv_obj_delete(wait);
      else setText(wait, T(S::NothingFound));
      std::vector<String> seen;
      for (int i = 0; i < n && seen.size() < 20; i++) {
        String name = WiFi.SSID(i);
        if (name.isEmpty() || std::find(seen.begin(), seen.end(), name) != seen.end()) continue;
        seen.push_back(name);
        bool open = WiFi.encryptionType(i) == WIFI_AUTH_OPEN;
        linkRow(c, open ? ICON_WIFI : ICON_LOCK, name.c_str(), (String(WiFi.RSSI(i)) + " dBm").c_str(), [name, open] {
          if (!open) {
            openPassword(name);
            return;
          }
          settings::edit([&](Settings &s) {
            s.wifi = 2;
            s.ssid = name;
            s.wifiPass = "";
          });
          back();
        });
      }
    });
  });
}

static String escaped(const String &text) {  // for the QR code that phones use to join a network
  String r;
  for (char ch : text) {
    if (strchr("\\;,:\"", ch)) r += '\\';
    r += ch;
  }
  return r;
}

void openWifi() {
  open(S::Wifi, [](lv_obj_t *page) {
    Settings s = settings::get();
    segments(page, { T(S::Off), T(S::OwnNetwork), T(S::JoinNetwork) }, s.wifi, [](int i) {
      if (i == 2 && settings::get().ssid.isEmpty()) {
        openNetworks();
        return;
      }
      settings::edit([i](Settings &x) { x.wifi = i; });
      rebuild();
    });
    if (s.wifi == 0) return;
    lv_obj_t *c = card(page);
    lv_obj_set_style_pad_all(c, 16, 0);
    lv_obj_set_style_pad_row(c, 10, 0);
    lv_obj_set_flex_align(c, LV_FLEX_ALIGN_START, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
    lv_obj_t *frame = box(c);
    lv_obj_set_style_bg_color(frame, lv_color_white(), 0);
    lv_obj_set_style_bg_opa(frame, LV_OPA_COVER, 0);
    lv_obj_set_style_radius(frame, 14, 0);
    lv_obj_set_style_pad_all(frame, 10, 0);
    lv_obj_t *code = lv_qrcode_create(frame);
    lv_qrcode_set_size(code, 148);
    lv_obj_t *hint = paragraph(c, T(s.wifi == 1 ? S::ScanToConnect : S::ScanToOpen));
    lv_obj_set_style_text_align(hint, LV_TEXT_ALIGN_CENTER, 0);
    lv_obj_t *address = label(c, T(S::Connecting), &font_title);
    lv_obj_t *c2 = card(page);
    if (s.wifi == 1) {
      String text = "WIFI:T:WPA;S:" + escaped(web::apName()) + ";P:" + escaped(s.apPass) + ";;";
      lv_qrcode_update(code, text.c_str(), text.length());
      valueRow(c2, T(S::Wifi), web::apName().c_str());
      valueRow(c2, T(S::Password), s.apPass.c_str());
    } else {
      show(frame, false);
      linkRow(c2, ICON_WIFI, s.ssid.c_str(), "", openNetworks);
    }
    lv_obj_t *pin = valueRow(c2, "PIN", "");
    wide(button(page, ICON_LOCK, T(S::LogoutBrowsers), Kind::Plain, [] { io::post(web::logoutAll); }));
    bool client = s.wifi == 2;
    setUpdate([=] {
      String url = web::url();
      if (url.length() && strcmp(lv_label_get_text(address), url.c_str() + 7)) {
        setText(address, url.c_str() + 7);  // without http://
        if (client) {
          lv_qrcode_update(code, url.c_str(), url.length());
          show(frame, true);
        }
      }
      if (web::currentPin()) setText(pin, String(web::currentPin()));
    });
  });
}

// --- SD card -----------------------------------------------------------------------------------------------

static void openCard() {
  open(S::SdCard, [](lv_obj_t *page) {
    storage::State state = device::live().sd;
    lv_obj_t *c = card(page);
    if (state != storage::State::Mounted) {
      lv_obj_set_style_pad_all(c, 16, 0);
      paragraph(c, T(state == storage::State::Error ? S::CardError : S::NoCard), TEXT);
    } else {
      lv_obj_t *used = valueRow(c, T(S::Used), "…");
      lv_obj_t *logs = valueRow(c, T(S::Logs), "…");
      struct Info { volatile bool ready; uint32_t used, size; int logs; };
      auto info = std::make_shared<Info>();
      info->ready = false;
      io::post([info] {  // reading the card can take a moment
        info->used = storage::usedMB();
        info->size = storage::sizeMB();
        info->logs = 0;
        File dir = SD.open(storage::LOG_FOLDER);
        while (dir) {
          File f = dir.openNextFile();
          if (!f) break;
          info->logs++;
        }
        info->ready = true;
      });
      setUpdate([=] {
        if (device::live().sd != state) rebuild();
        if (!info->ready) return;
        setText(used, String(info->used) + " / " + info->size + " MB");
        setText(logs, String(info->logs));
      });
    }
    lv_obj_t *c2 = card(page);
    lv_obj_set_style_pad_all(c2, 16, 0);
    paragraph(c2, T(S::CardUpdate));
    if (state != storage::State::Mounted) {
      setUpdate([state] { if (device::live().sd != state) rebuild(); });
    }
  });
}

// --- System ---------------------------------------------------------------------------------------------------

static void openSystem() {
  open(S::System, [](lv_obj_t *page) {
    Settings s = settings::get();
    lv_obj_t *c = card(page);
    valueRow(c, T(S::DeviceName), s.name.c_str());
    valueRow(c, T(S::Version), "GeigerOS " GEIGEROS_VERSION);
    valueRow(c, T(S::Hardware), (String(GMZ_HW_MODEL) + (s.revision ? " Rev. " + String(s.revision) : String())).c_str());
    valueRow(c, T(S::SerialNumber), String(board::serialNumber()).c_str());
    lv_obj_t *uptime = valueRow(c, T(S::Uptime), "");
    lv_obj_t *battery = valueRow(c, T(S::Battery), "");
    lv_obj_t *cycles = valueRow(c, T(S::ChargeCycles), "");
    lv_obj_t *memory = valueRow(c, T(S::Memory), "");
    lv_obj_t *load = valueRow(c, T(S::CpuLoad), "");
    lv_obj_t *c2 = card(page);
    linkRow(c2, ICON_DOWNLOAD, T(S::Update), GEIGEROS_VERSION, [] { info(S::Update, S::UpdateInfo); });
    linkRow(c2, ICON_REFRESH, T(S::SetupAgain), "", [] {
      home();
      runSetup();
    });
    linkRow(c2, ICON_RESTART, T(S::FactoryReset), "", [] {
      ask(S::FactoryReset, S::FactoryResetAsk, S::Reset, Kind::Danger, [] {
        io::post([] {
          settings::factoryReset(true);
          settings::saveIfNeeded(true);
          ble::forgetAll();
          web::logoutAll();
          board::restart();
        });
      });
    });
    lv_obj_t *c3 = card(page);
    lv_obj_set_style_pad_all(c3, 16, 0);
    paragraph(c3, T(S::NotDosimeter));
    paragraph(c3, "© 2021-2026 Marvin Ramm\ngithub.com/marvinramm/GMZ-Geiger-Counter");
    auto shown = std::make_shared<uint32_t>(0);
    setUpdate([=] {
      Live l = device::live();
      if (l.uptime == *shown) return;
      *shown = l.uptime;
      setText(uptime, format::duration(l.uptime));
      setText(battery, String(l.battery) + " %  (" + format::number(l.batteryVolts, 2) + " V)");
      setText(cycles, format::number(l.cycles, 1));
      setText(memory, String(esp_get_free_heap_size() / 1024) + " KB");
      tasks::Load load1 = tasks::load();
      setText(load, String(load1.core0) + " % / " + load1.core1 + " %");
    });
  });
}

// --- Menu ----------------------------------------------------------------------------------------------------------

void buildMenu(lv_obj_t *page) {
  Settings s = settings::get();
  lv_obj_t *list = column(page, 10);
  lv_obj_set_size(list, WIDTH, PAGE_HEIGHT);
  lv_obj_set_style_pad_hor(list, MARGIN, 0);
  lv_obj_set_style_pad_ver(list, 4, 0);
  lv_obj_add_flag(list, LV_OBJ_FLAG_SCROLLABLE);
  lv_obj_add_flag(list, LV_OBJ_FLAG_CLICKABLE);
  lv_obj_set_scroll_dir(list, LV_DIR_VER);
  lv_obj_set_scrollbar_mode(list, LV_SCROLLBAR_MODE_OFF);
  lv_obj_t *c = card(list);
  linkRow(c, ICON_GEAR, T(S::General), LANGUAGE_NAMES[s.language], openGeneral);
  linkRow(c, ICON_SUN, T(S::Display), "", openDisplay);
  linkRow(c, ICON_BELL, T(S::SoundAlarm), "", openSound);
  linkRow(c, ICON_ATOM, T(S::Tube), T(s.input ? S::External : S::Internal), openTube);
  lv_obj_t *c2 = card(list);
  lv_obj_t *ble = linkRow(c2, ICON_BLUETOOTH, T(S::Bluetooth), "", openBluetooth);
  lv_obj_t *wifi = linkRow(c2, ICON_WIFI, T(S::Wifi), "", openWifi);
  lv_obj_t *c3 = card(list);
  linkRow(c3, ICON_SDCARD, T(S::SdCard), "", openCard);
  linkRow(c3, ICON_INFO, T(S::System), GEIGEROS_VERSION, openSystem);
  gfx::setScrollArea(list);
  setUpdate([=] {
    Settings n = settings::get();
    setText(ble, T(!n.ble ? S::Off : ble::connected() ? S::Connected : ble::active() ? S::On : S::Paused));
    setText(wifi, n.wifi == 0 ? String(T(S::Off)) : web::address().length() ? web::address() : String(T(S::Connecting)));
  });
}

}  // namespace ui
