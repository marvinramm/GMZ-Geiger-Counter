// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "Factory.h"
#include "../core/Version.h"

#if GMZ_FACTORY_TEST

#include <Arduino.h>
#include <NimBLEDevice.h>
#include <Preferences.h>
#include <WiFi.h>
#include <esp_ota_ops.h>

#include "../app/Settings.h"
#include "../app/Tasks.h"
#include "../app/Updater.h"
#include "../core/Tubes.h"
#include "../hal/Board.h"
#include "../hal/Clock.h"
#include "../hal/Panel.h"
#include "../hal/Pulses.h"
#include "../hal/Storage.h"
#include "../ui/Format.h"
#include "../ui/Lvgl.h"
#include "../ui/Remote.h"
#include "../ui/Ui.h"

using namespace theme;

namespace factory {

enum class State : uint8_t { Open, Running, Passed, Failed, Skipped };
enum Test : uint8_t {
  Processor, RealTimeClock, Card, Battery, Wireless, Ble, TubeInternal,        // automatic
  Colors, Touch, Led, Buzzer, Charging, HighVoltage, TubeExternal, PowerButton, TEST_COUNT  // with the tester
};
static constexpr int AUTOMATIC = Colors;

struct Info { const char *en, *de; };
static const Info NAMES[TEST_COUNT] = {
  { "Processor, flash, RAM", "Prozessor, Flash, RAM" }, { "Real-time clock", "Echtzeituhr" },
  { "SD card", "SD-Karte" }, { "Battery voltage", "Akkuspannung" }, { "Wi-Fi", "WLAN" }, { "Bluetooth", "Bluetooth" },
  { "Internal tube", "Internes Zählrohr" }, { "Display and backlight", "Display und Licht" }, { "Touch", "Touch" }, { "Status LED", "Status-LED" },
  { "Buzzer", "Summer" }, { "Charging circuit", "Ladeschaltung" }, { "High voltage", "Hochspannung" }, { "External tube", "Externes Zählrohr" },
  { "Power button", "Ein-/Aus-Taste" },
};

// Written by the test task, read by the display
static volatile State states[TEST_COUNT];
static char details[TEST_COUNT][48];
static volatile bool automaticDone;
static volatile bool cardHasFirmware;
static bool german;
static uint8_t revision = 2;
static lv_obj_t *page;
static std::function<void()> update;

static const char *L(const char *en, const char *de) {
  return german ? de : en;
}

static void finish(Test t, bool ok, const String &detail = String()) {
  strlcpy(details[t], detail.c_str(), sizeof(details[t]));
  states[t] = ok ? State::Passed : State::Failed;
  Serial.printf("{\"test\":\"%s\",\"ok\":%s,\"info\":\"%s\"}\n", NAMES[t].en, ok ? "true" : "false", details[t]);
}

// --- Automatic tests, on core 0 ----------------------------------------------------------

static void testProcessor() {
  uint32_t mb = ESP.getFlashChipSize() >> 20;
  bool ok = mb >= 16 && updater::layoutOk();
  // Pattern test of a large part of the free memory
  size_t size = 48 * 1024;
  uint32_t *m = (uint32_t *)malloc(size);
  bool ram = m != nullptr;
  for (uint32_t pattern : { 0xAAAAAAAAu, 0x55555555u }) {
    for (size_t i = 0; ram && i < size / 4; i++) m[i] = pattern ^ i;
    for (size_t i = 0; ram && i < size / 4; i++) ram = m[i] == (pattern ^ i);
  }
  free(m);
  finish(Processor, ok && ram, String(ESP.getChipModel()) + ", " + mb + " MB" + (ram ? "" : ", RAM!"));
}

static void testClock() {
  time_t a = 0, b = 0;
  if (!rtc::present()) {
    finish(RealTimeClock, false, L("doesn't answer", "antwortet nicht"));
    return;
  }
  if (!rtc::valid()) rtc::set(1767225600);  // the chip needs a valid time to run
  bool ok = rtc::readChip(a);
  delay(2100);
  ok = ok && rtc::readChip(b) && b - a >= 1 && b - a <= 3;
  finish(RealTimeClock, ok, ok ? L("runs", "läuft") : L("stands still", "steht"));
}

static void testCard() {
  for (int i = 0; i < 4 && storage::state() != storage::State::Mounted; i++) {
    storage::poll();
    delay(300);
  }
  if (storage::state() != storage::State::Mounted) {
    finish(Card, false, storage::inserted() ? L("not readable", "nicht lesbar") : L("insert a card", "Karte einlegen"));
    return;
  }
  static const char *const FILE_NAME = "/gmz_test.tmp";
  constexpr size_t BLOCK = 2048, COUNT = 64;
  uint8_t *data = (uint8_t *)malloc(BLOCK);
  bool ok = data != nullptr;
  uint32_t t0 = millis();
  File f = SD.open(FILE_NAME, FILE_WRITE);
  ok = ok && f;
  for (size_t n = 0; ok && n < COUNT; n++) {
    for (size_t i = 0; i < BLOCK; i++) data[i] = (uint8_t)(i * 7 + n);
    ok = f.write(data, BLOCK) == BLOCK;
  }
  if (f) f.close();
  uint32_t t1 = millis();
  f = SD.open(FILE_NAME);
  for (size_t n = 0; ok && n < COUNT; n++) {
    ok = f.read(data, BLOCK) == BLOCK;
    for (size_t i = 0; ok && i < BLOCK; i++) ok = data[i] == (uint8_t)(i * 7 + n);
  }
  uint32_t t2 = millis();
  if (f) f.close();
  SD.remove(FILE_NAME);
  free(data);
  cardHasFirmware = SD.exists("/firmware.gmz");
  uint32_t kb = BLOCK * COUNT / 1024;
  finish(Card, ok, ok ? String((uint32_t)storage::sizeMB()) + " MB, " + kb * 1000 / max<uint32_t>(1, t1 - t0) + "/" + kb * 1000 / max<uint32_t>(1, t2 - t1) + " KB/s" : String(L("write error", "Schreibfehler")));
}

static void testBattery() {
  float v = 0;
  for (int i = 0; i < 20; i++) {
    v = board::batteryVolts();
    delay(20);
  }
  finish(Battery, v > 3.2f && v < 4.35f, format::number(v, 2) + " V");
}

static void testWireless() {
  WiFi.mode(WIFI_STA);
  int n = WiFi.scanNetworks();
  int best = -128;
  for (int i = 0; i < n; i++) best = max(best, (int)WiFi.RSSI(i));
  WiFi.scanDelete();
  WiFi.mode(WIFI_OFF);
  finish(Wireless, n > 0 && best > -82, n > 0 ? String(n) + L(" networks, ", " Netze, ") + best + " dBm" : String(L("no network found", "kein Netz gefunden")));
}

static void testBle() {
  NimBLEDevice::init(board::deviceName().c_str());
  NimBLEAdvertising *a = NimBLEDevice::getAdvertising();
  a->setName(board::deviceName().c_str());
  bool ok = a->start();
  finish(Ble, ok, ok ? board::deviceName() : String(L("doesn't start", "startet nicht")));
}

static volatile uint32_t countStart, countBase;

static void testInternalTube() {
  // The pulses have been counted since the start. 60 s of natural background are enough.
  while (millis() - countStart < 60000) {
    snprintf(details[TubeInternal], sizeof(details[0]), "%u s, %u", (unsigned)(60 - (millis() - countStart) / 1000), (unsigned)(pulses::count(0) - countBase));
    delay(250);
  }
  uint32_t n = pulses::count(0) - countBase;
  finish(TubeInternal, n >= 6 && n <= 250, String(n) + " CPM");
}

static void automatic(void *) {
  // The display can't be read back on this board, so only the tester can judge it
  static void (*const RUN[AUTOMATIC])() = { testProcessor, testClock, testCard, testBattery, testWireless, testBle, testInternalTube };
  for (int i = 0; i < AUTOMATIC; i++) {
    if (states[i] != State::Open) continue;  // only what is new or has to be repeated
    states[i] = State::Running;
    RUN[i]();
  }
  automaticDone = true;
  vTaskDelete(nullptr);
}

static void startAutomatic() {
  automaticDone = false;
  xTaskCreatePinnedToCore(automatic, "tests", 8192, nullptr, 3, nullptr, tasks::CORE_WORK);
}

// --- Pages ----------------------------------------------------------------------------------

static void showList();
static void runManual(int t);

static lv_obj_t *newPage(const char *title, uint32_t background = BACKGROUND) {
  if (page) lv_obj_delete_async(page);
  update = nullptr;
  page = column(lv_screen_active(), 12);
  lv_obj_set_size(page, WIDTH, HEIGHT);
  lv_obj_set_style_bg_color(page, rgb(background), 0);
  lv_obj_set_style_bg_opa(page, LV_OPA_COVER, 0);
  lv_obj_set_style_pad_all(page, 14, 0);
  if (title) label(page, title, &font_title);
  return page;
}

static lv_obj_t *buttonRow(lv_obj_t *parent) {
  lv_obj_t *r = row(parent, 8);
  lv_obj_set_width(r, lv_pct(100));
  return r;
}

static lv_obj_t *half(lv_obj_t *b) {
  lv_obj_set_flex_grow(b, 1);
  lv_obj_set_style_pad_hor(b, 4, 0);
  return b;
}

static void nextManual(int t) {
  for (int i = t + 1; i < TEST_COUNT; i++) {
    if (states[i] == State::Open) {
      runManual(i);
      return;
    }
  }
  showList();
}

static void result(Test t, State s, const String &detail = String()) {
  board::tone(0);
  board::led(false, false);
  if (s == State::Skipped) {
    strlcpy(details[t], L("skipped", "übersprungen"), sizeof(details[t]));
    states[t] = s;
  } else finish(t, s == State::Passed, detail);
  nextManual(t);
  board::backlight(100);  // the test of the backlight ends at any brightness
}

// The question at the end of a test that only a person can judge
static void addAnswer(lv_obj_t *p, Test t, bool skip = false) {
  lv_obj_t *space = box(p);
  lv_obj_set_flex_grow(space, 1);
  lv_obj_t *r = buttonRow(p);
  half(button(r, ICON_CLOSE, L("Error", "Fehler"), Kind::Danger, [t] { result(t, State::Failed); }));
  if (skip) half(button(r, nullptr, L("Skip", "Weiter"), Kind::Plain, [t] { result(t, State::Skipped); }));
  half(button(r, ICON_CHECK, "OK", Kind::Primary, [t] { result(t, State::Passed); }));
}

static void testColors(int step) {
  static const uint32_t COLORS[] = { 0xFF0000, 0x00FF00, 0x0000FF, 0xFFFFFF, 0x000000 };
  if (step < 5) {
    lv_obj_t *p = newPage(nullptr, COLORS[step]);
    lv_obj_t *hint = label(p, L("Look for pixel errors, then tap", "Pixelfehler suchen, dann tippen"), &font_small, step == 3 ? 0x000000 : 0xFFFFFF);
    (void)hint;
    onTap(p, [step] { testColors(step + 1); });
    return;
  }
  lv_obj_t *p = newPage(L("Backlight", "Hintergrundlicht"));
  paragraph(p, L("Does the brightness change evenly, and were all colours without errors?", "Ändert sich die Helligkeit gleichmäßig, und waren alle Farben fehlerfrei?"), TEXT);
  lv_obj_t *gradient = box(p);
  lv_obj_set_size(gradient, lv_pct(100), 120);
  lv_obj_set_style_bg_opa(gradient, LV_OPA_COVER, 0);
  lv_obj_set_style_bg_color(gradient, lv_color_black(), 0);
  lv_obj_set_style_bg_grad_color(gradient, lv_color_white(), 0);
  lv_obj_set_style_bg_grad_dir(gradient, LV_GRAD_DIR_HOR, 0);
  addAnswer(p, Colors);
  update = [] { board::backlight(55 + 45 * sinf(millis() / 500.0f)); };
}

static void testTouch() {
  static constexpr int COLUMNS = 8, ROWS = 12;
  lv_obj_t *p = newPage(nullptr);
  lv_obj_set_style_pad_all(p, 0, 0);
  auto left = std::make_shared<int>(COLUMNS * ROWS);
  auto since = std::make_shared<uint32_t>(millis());
  lv_obj_set_layout(p, LV_LAYOUT_NONE);
  for (int i = 0; i < COLUMNS * ROWS; i++) {
    lv_obj_t *cell = box(p);
    lv_obj_set_pos(cell, i % COLUMNS * WIDTH / COLUMNS, i / COLUMNS * HEIGHT / ROWS);
    lv_obj_set_size(cell, WIDTH / COLUMNS - 1, HEIGHT / ROWS - 1);
    lv_obj_set_style_bg_color(cell, rgb(RAISED), 0);
    lv_obj_set_style_bg_opa(cell, LV_OPA_COVER, 0);
  }
  lv_obj_t *hint = label(p, L("Colour all fields with the stylus", "Alle Felder mit dem Stift einfärben"), &font_small);
  lv_obj_center(hint);
  lv_obj_t *bad = button(p, ICON_CLOSE, L("Error", "Fehler"), Kind::Danger, [] { result(Touch, State::Failed); });
  lv_obj_align(bad, LV_ALIGN_CENTER, 0, 44);
  lv_obj_add_flag(bad, LV_OBJ_FLAG_HIDDEN);
  auto done = std::make_shared<bool>(false);
  update = [=] {
    if (*done) return;
    int x, y;
    if (panel::readTouch(x, y) && x >= 0 && y >= 0 && x < WIDTH && y < HEIGHT) {
      lv_obj_t *cell = lv_obj_get_child(p, y * ROWS / HEIGHT * COLUMNS + x * COLUMNS / WIDTH);
      if (!lv_obj_get_user_data(cell)) {
        lv_obj_set_user_data(cell, cell);
        lv_obj_set_style_bg_color(cell, rgb(GOOD), 0);
        lv_obj_add_flag(hint, LV_OBJ_FLAG_HIDDEN);
        *since = millis();
        if (--*left == 0) {
          *done = true;
          gfx::swallowTouch();
          result(Touch, State::Passed, String(COLUMNS * ROWS) + L(" fields", " Felder"));
        }
      }
    } else if (millis() - *since > 8000) {
      show(bad, true);  // somewhere the touch doesn't work
    }
  };
}

static void testLed() {
  lv_obj_t *p = newPage(NAMES[Led].en);
  setText(lv_obj_get_child(p, 0), L(NAMES[Led].en, NAMES[Led].de));
  paragraph(p, L("Does the LED show red, green and yellow in turns?", "Leuchtet die LED abwechselnd rot, grün und gelb?"), TEXT);
  lv_obj_t *now = label(p, "", &font_title, MUTED);
  addAnswer(p, Led);
  update = [now] {
    int phase = millis() / 700 % 3;
    board::led(phase != 1, phase != 0);
    setText(now, phase == 0 ? L("red", "rot") : phase == 1 ? L("green", "grün") : L("yellow", "gelb"));
  };
}

static void testBuzzer() {
  lv_obj_t *p = newPage(L(NAMES[Buzzer].en, NAMES[Buzzer].de));
  paragraph(p, L("Do you hear a rising tone and clicks?", "Hörst du einen ansteigenden Ton und Klicks?"), TEXT);
  addAnswer(p, Buzzer);
  update = [] {
    uint32_t t = millis() % 2400;
    if (t < 1200) board::tone(400 + t * 3);
    else {
      board::tone(0);
      if (t % 200 < 40) board::click();
    }
  };
}

static void testCharging() {
  lv_obj_t *p = newPage(L(NAMES[Charging].en, NAMES[Charging].de));
  paragraph(p, L("Plug the USB cable in and out once.", "USB-Kabel einmal ein- und ausstecken."), TEXT);
  lv_obj_t *now = label(p, "", &font_title);
  lv_obj_t *volts = label(p, "", &font_text, MUTED);
  auto seen = std::make_shared<int>(0);
  addAnswer(p, Charging, true);
  lv_obj_add_flag(lv_obj_get_child(lv_obj_get_child(p, -1), 2), LV_OBJ_FLAG_HIDDEN);  // passes by itself
  update = [=] {
    bool on = board::charging();
    *seen |= on ? 1 : 2;
    setText(now, on ? L("charging", "lädt") : L("not charging", "lädt nicht"));
    setText(volts, format::number(board::batteryVolts(), 2) + " V");
    if (*seen == 3) {
      *seen = 0;
      result(Charging, State::Passed, L("both states recognised", "beide Zustände erkannt"));
    }
  };
}

static void testHighVoltage() {
  lv_obj_t *p = newPage(L(NAMES[HighVoltage].en, NAMES[HighVoltage].de));
  paragraph(p, L("Danger, up to 450 V! Measure at the external socket, only with a high-voltage probe (at least 1 GOhm). A normal multimeter loads the circuit and shows too little.",
                 "Vorsicht, bis 450 V! An der externen Buchse messen, nur mit Hochspannungstastkopf (mindestens 1 GOhm). Ein normales Multimeter belastet die Schaltung und zeigt zu wenig an."), WARN);
  auto step = std::make_shared<int>(0);
  board::setHighVoltage(HV_VOLTS[0]);
  lv_obj_t *c = card(p);
  stepRow(c, L("Setpoint", "Sollwert"), String(HV_VOLTS[0]) + " V", [step](int d) {
    *step = constrain(*step + d, 0, HV_STEPS - 1);
    board::setHighVoltage(HV_VOLTS[*step]);
    return String(HV_VOLTS[*step]) + " V";
  });
  lv_obj_t *cpm = valueRow(c, L("Pulses, internal tube", "Impulse, internes Rohr"), "");
  addAnswer(p, HighVoltage, true);
  uint32_t base = pulses::count(0);
  update = [cpm, base] { setText(cpm, String(pulses::count(0) - base)); };
}

static void testExternalTube() {
  board::setHighVoltage(400);
  lv_obj_t *p = newPage(L(NAMES[TubeExternal].en, NAMES[TubeExternal].de));
  paragraph(p, L("Connect a tube for 400 V. 10 pulses are needed, a source makes it faster.", "Ein Zählrohr für 400 V anschließen. Nötig sind 10 Impulse, mit einer Quelle geht es schneller."), TEXT);
  lv_obj_t *n = label(p, "0", &font_huge);
  addAnswer(p, TubeExternal, true);
  lv_obj_add_flag(lv_obj_get_child(lv_obj_get_child(p, -1), 2), LV_OBJ_FLAG_HIDDEN);
  uint32_t base = pulses::count(1);
  auto done = std::make_shared<bool>(false);
  update = [=] {
    uint32_t count = pulses::count(1) - base;
    setText(n, String(count));
    if (count >= 10 && !*done) {
      *done = true;
      result(TubeExternal, State::Passed, String(count) + L(" pulses", " Impulse"));
    }
  };
}

// The power button resets the processor. The results so far are kept in the flash.
static void storeProgress(bool pending) {
  Preferences p;
  p.begin("gmztest", false);
  p.putBool("pending", pending);
  p.putUChar("rev", revision);
  p.putBytes("states", (const void *)states, sizeof(states));
  p.putBytes("details", details, sizeof(details));
  p.end();
}

static bool loadProgress() {
  Preferences p;
  p.begin("gmztest", false);
  bool pending = p.getBool("pending");
  if (pending) {
    p.getBytes("states", (void *)states, sizeof(states));
    p.getBytes("details", details, sizeof(details));
    revision = p.getUChar("rev", 2);
  }
  p.clear();
  p.end();
  return pending;
}

static void testPowerButton() {
  lv_obj_t *p = newPage(L(NAMES[PowerButton].en, NAMES[PowerButton].de));
  paragraph(p, L("Press the power button briefly. The device restarts and continues with the result.", "Ein-/Aus-Taste kurz drücken. Das Gerät startet neu und macht beim Ergebnis weiter."), TEXT);
  addAnswer(p, PowerButton, true);
  lv_obj_add_flag(lv_obj_get_child(lv_obj_get_child(p, -1), 2), LV_OBJ_FLAG_HIDDEN);
  storeProgress(true);
  board::enableResetButton(true);
}

static void runManual(int t) {
  board::enableResetButton(false);
  states[t] = State::Open;
  switch (t) {
    case Colors: testColors(0); break;
    case Touch: testTouch(); break;
    case Led: testLed(); break;
    case Buzzer: testBuzzer(); break;
    case Charging: testCharging(); break;
    case HighVoltage: testHighVoltage(); break;
    case TubeExternal: testExternalTube(); break;
    case PowerButton: testPowerButton(); break;
  }
}

// --- Result --------------------------------------------------------------------------------------

static bool allDone() {
  for (State s : states) {
    if (s == State::Open || s == State::Running) return false;
  }
  return true;
}

static bool anyFailed() {
  for (State s : states) {
    if (s == State::Failed) return true;
  }
  return false;
}

static void saveResult() {
  bool ok = !anyFailed();
  settings::edit([ok](Settings &s) {
    s.revision = revision;
    s.factoryTested = ok;
  });
  settings::saveIfNeeded(true);
  Preferences p;
  p.begin("gmztest", false);
  p.clear();
  p.end();

  String text = String("GMZ-06 factory test ") + GEIGEROS_VERSION + "\r\nSerial number: " + board::serialNumber() + "\r\nHardware: " + GMZ_HW_MODEL + " rev. " + revision;
  if (rtc::valid()) text += "\r\nDate: " + rtc::format(rtc::now(), "%Y-%m-%d %H:%M");
  text += "\r\n\r\n";
  static const char *const WORDS[] = { "-", "-", "PASS", "FAIL", "SKIPPED" };
  for (int i = 0; i < TEST_COUNT; i++) text += String(WORDS[(int)states[i]]) + "\t" + NAMES[i].en + "\t" + details[i] + "\r\n";
  text += ok ? "\r\nResult: PASS\r\n" : "\r\nResult: FAIL\r\n";
  Serial.print(text);
  if (storage::state() == storage::State::Mounted) {
    SD.mkdir("/GMZ_Data");
    SD.mkdir("/GMZ_Data/FactoryTest");
    File f = SD.open("/GMZ_Data/FactoryTest/" + board::deviceName() + ".txt", FILE_WRITE);
    if (f) f.print(text);
  }
}

static void showInstall() {
  lv_obj_t *p = newPage(L("Installing GeigerOS", "GeigerOS wird installiert"));
  lv_obj_t *percent = label(p, "0 %", &font_huge);
  lv_obj_t *note = paragraph(p, L("Don't switch the device off", "Gerät nicht ausschalten"));
  xTaskCreatePinnedToCore([](void *) {
    updater::checkCard();
    vTaskDelete(nullptr);
  }, "install", 8192, nullptr, 3, nullptr, tasks::CORE_WORK);
  update = [=] {
    updater::Status u = updater::status();
    if (u.size) setText(percent, String((uint64_t)u.position * 100 / u.size) + " %");
    if (u.state == updater::State::Failed) setText(note, String(L("Error: ", "Fehler: ")) + errorKey(u.error));
    if (u.state == updater::State::Done) setText(note, L("Finished, restarting", "Fertig, Neustart"));
  };
}

static void showList() {
  board::backlight(100);
  board::setHighVoltage(400);
  board::enableResetButton(false);
  lv_obj_t *p = newPage(nullptr);
  lv_obj_set_style_pad_row(p, 8, 0);
  lv_obj_t *head = buttonRow(p);
  lv_obj_t *title = label(head, L("Factory test", "Werkstest"), &font_title);
  lv_obj_set_flex_grow(title, 1);
  label(head, board::deviceName().c_str(), &font_small, MUTED);
  lv_obj_t *list = column(p, 0);
  lv_obj_set_width(list, lv_pct(100));
  lv_obj_set_flex_grow(list, 1);
  lv_obj_add_flag(list, LV_OBJ_FLAG_SCROLLABLE);
  lv_obj_set_scroll_dir(list, LV_DIR_VER);
  std::vector<lv_obj_t *> icons, texts;
  for (int i = 0; i < TEST_COUNT; i++) {
    lv_obj_t *r = row(list, 10);
    lv_obj_set_size(r, lv_pct(100), 38);
    lv_obj_t *symbol = icon(r, ICON_CLOCK, &icons_16);
    lv_obj_set_width(symbol, 20);
    lv_obj_t *n = label(r, L(NAMES[i].en, NAMES[i].de), &font_small);
    lv_obj_set_flex_grow(n, 1);
    lv_obj_t *d = label(r, "", &font_small, MUTED);
    lv_label_set_long_mode(d, LV_LABEL_LONG_MODE_DOTS);
    lv_obj_set_style_max_width(d, 136, 0);
    lv_obj_set_height(d, 18);
    icons.push_back(symbol);
    texts.push_back(d);
    onTap(r, [i] {  // repeats a single test
      if (states[i] == State::Running) return;
      if (i >= AUTOMATIC) runManual(i);
      else if (automaticDone) {
        states[i] = State::Open;
        if (i == TubeInternal) {
          countStart = millis();
          countBase = pulses::count(0);
        }
        startAutomatic();
        showList();
      }
    });
  }
  lv_obj_t *foot = buttonRow(p);
  bool complete = allDone();
  if (complete) {
    saveResult();
    bool ok = !anyFailed();
    lv_obj_t *banner = label(p, ok ? L("Passed", "Bestanden") : L("Not passed", "Nicht bestanden"), &font_title);
    lv_obj_set_style_text_color(banner, rgb(ok ? GOOD : BAD), 0);
    lv_obj_move_to_index(banner, 1);
    if (ok && cardHasFirmware) half(button(foot, ICON_DOWNLOAD, L("Install GeigerOS", "GeigerOS installieren"), Kind::Primary, showInstall));
    lv_obj_t *off = button(foot, ICON_POWER, cardHasFirmware && ok ? nullptr : L("Switch off", "Ausschalten"), Kind::Plain, board::powerOff);
    if (!(cardHasFirmware && ok)) half(off);
  } else {
    bool manualOpen = false;
    for (int i = AUTOMATIC; i < TEST_COUNT; i++) manualOpen |= states[i] == State::Open;
    if (manualOpen) half(button(foot, ICON_PLAY, L("Continue", "Weiter"), Kind::Primary, [] { nextManual(AUTOMATIC - 1); }));
  }
  update = [=] {
    static const char *const SYMBOLS[] = { ICON_CLOCK, ICON_REFRESH, ICON_CHECK, ICON_CLOSE, ICON_NEXT };
    static const uint32_t COLORS[] = { MUTED, 0xFDE047, GOOD, BAD, MUTED };
    for (int i = 0; i < TEST_COUNT; i++) {
      setText(icons[i], SYMBOLS[(int)states[i]]);
      setColor(icons[i], rgb(COLORS[(int)states[i]]));
      setText(texts[i], details[i]);
    }
    if (!complete && allDone()) showList();
  };
}

static void showStart() {
  lv_obj_t *p = newPage(nullptr);
  lv_obj_set_flex_align(p, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER, LV_FLEX_ALIGN_CENTER);
  lv_obj_set_style_text_color(icon(p, ICON_FLASK, &icons_48), accentLight(), 0);
  label(p, L("Factory test", "Werkstest"), &font_title);
  label(p, (board::deviceName() + "  -  " GMZ_HW_MODEL).c_str(), &font_text, MUTED);
  lv_obj_t *c = card(p);
  stepRow(c, L("Revision", "Revision"), String(revision), [](int d) {
    revision = constrain(revision + d, 1, 99);
    return String(revision);
  });
  segments(p, { "English", "Deutsch" }, german, [](int i) {
    german = i;
    setLanguage(i);
    format::configure(0, i);
    showStart();
  });
  paragraph(p, L("Insert an SD card. To install GeigerOS afterwards, copy it to the card as firmware.gmz.", "SD-Karte einlegen. Soll danach GeigerOS installiert werden, die Datei als firmware.gmz auf die Karte kopieren."));
  lv_obj_t *b = button(p, ICON_PLAY, "Start", Kind::Primary, [] {
    startAutomatic();
    nextManual(AUTOMATIC - 1);  // meanwhile the automatic tests run on the other core
  });
  lv_obj_set_size(b, lv_pct(100), 54);
}

void begin() {
  Settings s = settings::get();
  german = s.language == 1;
  if (s.revision) revision = s.revision;
  setLanguage(s.language);
  format::configure(0, s.language);
  theme::begin();
  lv_obj_set_style_bg_color(lv_screen_active(), rgb(BACKGROUND), 0);
  board::backlight(100);
  static TaskHandle_t none;
  xTaskCreatePinnedToCore([](void *) {
    for (;;) ulTaskNotifyTake(pdTRUE, portMAX_DELAY);
  }, "pulses", 1536, nullptr, 2, &none, tasks::CORE_UI);
  board::setHighVoltage(400);
  pulses::begin(none);
  pulses::configure(0, internalTube().deadTimeUs, externalTube(0).deadTimeUs);
  countStart = millis();
  countBase = pulses::count(0);
  Serial.printf("\nGMZ factory test %s, %s, %u\n", GEIGEROS_VERSION, GMZ_HW_MODEL, (unsigned)board::serialNumber());
  updater::confirm();

  if (loadProgress()) {
    finish(PowerButton, true, L("restarts", "startet neu"));
    automaticDone = true;
    storage::poll();
    cardHasFirmware = storage::state() == storage::State::Mounted && SD.exists("/firmware.gmz");
    // The restart may have come during an automatic test, usually while the pulses of the tube were counted
    bool unfinished = false;
    for (int i = 0; i < AUTOMATIC; i++) {
      if (states[i] != State::Open && states[i] != State::Running) continue;
      states[i] = State::Open;
      unfinished = true;
    }
    if (unfinished) startAutomatic();
    showList();
  } else if (!s.touch.valid()) {
    ui::runTouchCalibration(showStart);
  } else {
    showStart();
  }
}

void loop() {
  static uint32_t last;
  if (update && millis() - last >= 30) {
    last = millis();
    auto u = update;  // the page may be replaced meanwhile
    u();
  }
  gfx::loop();
  remote::loop();
}

}  // namespace factory

#endif
