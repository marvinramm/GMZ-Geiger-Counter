// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "Device.h"

#include <Preferences.h>
#include <esp_freertos_hooks.h>
#include <math.h>

#include "../core/Charging.h"
#include "../core/RateMeter.h"
#include "../hal/Board.h"
#include "../hal/Clock.h"
#include "../hal/Pulses.h"
#include "Api.h"
#include "Io.h"
#include "Settings.h"
#include "Tasks.h"
#include "Updater.h"

namespace device {

static constexpr uint16_t ALARM_TONE_HZ = 440;  // same as in GeigerOS 1.x
static constexpr uint32_t FLASH_MS = 20;
static constexpr uint8_t LOW_BATTERY_S = 10;

static SemaphoreHandle_t mutex;
static TaskHandle_t measureTask, feedbackTask;

struct Lock {
  Lock() { xSemaphoreTake(mutex, portMAX_DELAY); }
  ~Lock() { xSemaphoreGive(mutex); }
};

// Everything below is protected by the mutex
static Live state;
static RateMeter meters[2];
static uint32_t lastPulses[2];
static uint32_t base[2];  // counter values at the last reset
static Calibration cal;
static uint8_t calTube;
static TimedCount timed;
static String timedPath;
static float secondRing[SECONDS];
static float minuteRing[MINUTES];
static int secondHead, secondCount, minuteHead, minuteCount;
static float minuteSum;
static int minuteSeconds;
static uint8_t lowBattery;
static ChargeCounter cycles;
static uint8_t settling;

// Read by the feedback task without the mutex
static volatile bool soundOn = true, ledOn = true, alarmSound = false, alarmLight = false, quiet = false;
static volatile uint8_t level = 0;
static volatile uint32_t identifyUntil = 0;

static void onSecond(void *) {
  xTaskNotifyGive(measureTask);
}

// --- Timed count log ---------------------------------------------------------

static String decimal(float v, int digits) {  // decimal comma, so spreadsheets with German settings read it
  String s(v, (unsigned int)digits);
  s.replace('.', ',');
  return s;
}

static void append(const String &path, const String &text, bool create = false) {
  if (path.isEmpty()) return;
  io::post([path, text, create] {
    if (storage::state() != storage::State::Mounted) return;
    File f = SD.open(path, create ? FILE_WRITE : FILE_APPEND);
    if (!f) return;
    f.print(text);
    f.close();
  });
}

static String stamp(const char *format) {
  return rtc::format(rtc::now(), format);
}

static String logHeader(const String &path, const Settings &s) {
  bool de = s.language == 1;
  String t;
  t.reserve(420);
  t += de ? "Allgemeine Daten:\r\nDateiname: " : "General data:\r\nFile name: ";
  t += path + (de ? "\r\nStart Datum: " : "\r\nStart date: ") + stamp("%d/%m/%y") + " (DD/MM/YY)";
  t += (de ? "\r\nStart Zeit: " : "\r\nStart time: ") + stamp("%H/%M/%S") + " (HH/MM/SS)";
  t += (de ? "\r\nDosis Maßeinheit: " : "\r\nDose unit: ");
  t += s.unit == 0 ? "uSv/h" : "mRem/h";
  t += (de ? "\r\nZählrohr Spannung: " : "\r\nCounting tube voltage: ") + String(s.volts(s.input)) + "V";
  t += de ? "\r\nZählrohr Typ: " : "\r\nCounting tube type: ";
  t += s.input == 0 ? (de ? "Intern" : "Internal") : (de ? "Extern" : "External");
  t += (de ? "\r\nZählrohr Modell: " : "\r\nCounting tube model: ") + String(tubeName(s.input));
  t += de ? "\r\nZeit Einheit: s\r\n\r\nZeit\tCPM\tZählungen\tDosis\r\n" : "\r\nTime unit: s\r\n\r\nTime\tCPM\tCounts\tDose\r\n";
  return t;
}

static void finishCount() {  // with the mutex
  if (timed.state != TimedCount::State::Running) return;
  timed.state = TimedCount::State::Done;
  if (timed.logging) {
    bool de = settings::get().language == 1;
    String t = (de ? "\r\nEndzeit: " : "\r\nEnd time: ") + stamp("%H/%M/%S") + " (HH/MM/SS)";
    t += (de ? "\r\nDurchschnitts CPM: " : "\r\nAvg. CPM: ") + decimal(timed.cpm, 2);
    t += (de ? "\r\nLaufzeit: " : "\r\nRuntime: ") + decimal(timed.seconds / 60.0f, 2) + " min\r\n";
    append(timedPath, t);
  }
}

// --- Measurement, once per second --------------------------------------------

static void updateLevel(const Settings &s) {
  Level l = Level::Normal;
  if (state.rate >= 100 && state.rate >= s.alarmRate) l = Level::Danger;
  else if (state.rate >= s.alarmRate) l = Level::Alarm;
  else if (state.rate >= 3) l = Level::High;
  else if (state.rate >= 0.3f) l = Level::Elevated;
  state.level = l;

  bool alarm = l >= Level::Alarm || state.dose >= s.alarmDose;
  if (!alarm) state.silenced = false;
  if (alarm && !state.alarm) {
    api::event("alarm", [rate = state.rate, dose = state.dose](JsonObject o) {
      o["rate"] = rate;
      o["dose"] = dose;
    });
  }
  state.alarm = alarm;
  level = (uint8_t)l;
  alarmLight = alarm && !state.silenced;
  alarmSound = alarmLight && s.sound;
}

// Not part of the settings, so the number survives a factory reset
static void loadCycles() {
  Preferences p;
  if (!p.begin("gmzbat", true)) return;
  cycles.level = p.getUChar("level", ChargeCounter::NO_LEVEL);
  cycles.charged = p.getUInt("charged", 0);
  cycles.restored();
  p.end();
}

static void saveCycles(uint8_t level, uint32_t charged) {
  Preferences p;
  if (!p.begin("gmzbat", false)) return;
  p.putUChar("level", level);
  p.putUInt("charged", charged);
  p.end();
}

static void tick() {
  const Settings s = settings::get();
  bool shutdown = false;
  float volts = board::batteryVolts();
  Lock lock;

  // A changed input or voltage disturbs the tubes for a moment
  bool calibrating = cal.active();
  uint16_t wanted = s.volts(s.input);
  if (calibrating) wanted = cal.needsInternalVoltage() ? s.volts(0) : s.volts(1);
  if (wanted != board::highVoltage()) {
    board::setHighVoltage(wanted);
    settling = 2;
  }
  if (s.input != state.input) {
    state.input = s.input;
    meters[s.input].reset();
    secondHead = secondCount = 0;
    settling = 1;
  }
  pulses::configure(s.input, s.deadTime(0), s.deadTime(1));

  uint32_t now[2], fresh[2];
  for (int i = 0; i < 2; i++) {
    now[i] = pulses::count(i);
    fresh[i] = now[i] - lastPulses[i];
    lastPulses[i] = now[i];
    meters[i].tick(now[i], (Averaging)s.averaging, s.deadTime(i));
  }

  const RateMeter &m = meters[s.input];
  state.uptime++;
  state.cpm = m.cpm();
  state.cps = m.cps();
  state.error = m.uncertainty();
  state.window = m.window();
  state.counts = now[s.input] - base[s.input];
  state.otherCpm = meters[1 - s.input].cpm();
  state.rate = m.cpm() * s.factor(s.input);
  state.dose += RateMeter::correct(fresh[s.input] * 60.0f, s.deadTime(s.input)) * s.factor(s.input) / 3600.0f;
  if (settling) settling--;
  else if (m.window() >= 5) state.maxRate = max(state.maxRate, state.rate);
  state.volts = board::highVoltage();

  secondRing[secondHead] = m.cpm();
  secondHead = (secondHead + 1) % SECONDS;
  if (secondCount < SECONDS) secondCount++;
  minuteSum += RateMeter::correct(fresh[s.input] * 60.0f, s.deadTime(s.input));
  if (++minuteSeconds == 60) {
    minuteRing[minuteHead] = minuteSum / 60;
    minuteHead = (minuteHead + 1) % MINUTES;
    if (minuteCount < MINUTES) minuteCount++;
    minuteSum = minuteSeconds = 0;
  }

  updateLevel(s);

  if (timed.state == TimedCount::State::Running) {
    timed.seconds++;
    timed.counts += fresh[s.input];
    timed.cpm = RateMeter::correct(timed.counts * 60.0f / timed.seconds, s.deadTime(s.input));
    timed.error = timed.counts ? 1.0f / sqrtf(timed.counts) : 1.0f;
    timed.rate = timed.cpm * s.factor(s.input);
    if (timed.logging) {
      float rate = s.unit == 0 ? state.rate : state.rate * 0.1f;
      append(timedPath, String(timed.seconds) + "\t" + String((uint32_t)lroundf(state.cpm)) + "\t" + timed.counts + "\t" + decimal(rate, 3) + "\r\n");
    }
    if (timed.seconds >= timed.minutes * 60UL) {
      finishCount();
      identifyUntil = millis() + 600;
      api::event("count", [](JsonObject) {});
    }
  }

  if (calibrating) {
    cal.tick(fresh[0], fresh[1]);
    if (!cal.active()) {
      identifyUntil = millis() + 600;
      api::event("cal", [](JsonObject) {});
    }
  }

  state.batteryVolts = volts;
  // Both would jump all the time otherwise, above all when the battery is almost full
  static ChargingFilter charging;
  static float smoothVolts = volts;
  smoothVolts += (volts - smoothVolts) * 0.05f;
  uint8_t percent = board::batteryPercent(smoothVolts);
  if (abs(percent - state.battery) >= 2 || percent == 0 || percent == 100) state.battery = percent;
  state.charging = charging.update(board::charging(), state.battery >= 90);
  bool store = cycles.update(state.battery, state.charging);
  state.cycles = cycles.cycles();
  if (store) {
    uint8_t level = cycles.level;
    uint32_t charged = cycles.charged;
    io::post([level, charged] { saveCycles(level, charged); });
  }
  state.sd = storage::state();
  lowBattery = (state.battery <= 1 && !state.charging) ? lowBattery + 1 : 0;
  if (lowBattery >= LOW_BATTERY_S && !updater::active()) shutdown = true;

  soundOn = s.sound;
  ledOn = s.led;
  if (shutdown) {
    settings::saveIfNeeded(true);
    board::powerOff();
  }
}

static void measure(void *) {
  for (;;) {
    ulTaskNotifyTake(pdTRUE, portMAX_DELAY);
    tick();
    api::live();
  }
}

// --- Clicks, LED and alarm ---------------------------------------------------

static void feedback(void *) {
  enum { Off, Flash, AlarmOn, AlarmPause } phase = Off;
  uint32_t until = 0;
  for (;;) {
    // Sleeps until the next pulse, or until the LED or the tone has to change
    TickType_t wait = phase == Off ? pdMS_TO_TICKS(100) : pdMS_TO_TICKS(max<int32_t>(1, until - millis()));
    bool pulse = ulTaskNotifyTake(pdTRUE, wait) > 0;
    uint32_t now = millis();
    bool find = (int32_t)(identifyUntil - now) > 0;

    if ((alarmLight || find) && !quiet) {
      if (phase == Off || phase == Flash || (int32_t)(now - until) >= 0) {
        bool on = phase != AlarmOn;
        phase = on ? AlarmOn : AlarmPause;
        uint32_t length = find ? 120 : (on ? 500 : 300);
        until = now + length;
        if (on && (alarmSound || find)) board::tone(find ? 1500 : ALARM_TONE_HZ);
        else board::tone(0);
        board::led(on && !find && ledOn, on && find);
      }
      continue;
    }
    if (phase == AlarmOn || phase == AlarmPause) {
      board::tone(0);
      board::led(false, false);
      phase = Off;
    }
    if (pulse && !quiet) {
      if (soundOn) board::click();
      if (ledOn) {
        board::led(level >= 1, level <= 1);  // green, yellow, red
        phase = Flash;
        until = now + FLASH_MS;
      }
    } else if (phase == Flash && (int32_t)(now - until) >= 0) {
      board::led(false, false);
      phase = Off;
    }
  }
}

// --- Public ------------------------------------------------------------------

void begin() {
  mutex = xSemaphoreCreateMutex();
  state.input = settings::get().input;
  loadCycles();
  xTaskCreatePinnedToCore(measure, "measure", 3584, nullptr, tasks::PRIO_MEASURE, &measureTask, tasks::CORE_WORK);
  xTaskCreatePinnedToCore(feedback, "feedback", 2048, nullptr, tasks::PRIO_FEEDBACK, &feedbackTask, tasks::CORE_UI);
  pulses::begin(feedbackTask);

  esp_timer_handle_t timer;
  const esp_timer_create_args_t args = { .callback = onSecond, .arg = nullptr, .dispatch_method = ESP_TIMER_TASK, .name = "second", .skip_unhandled_events = false };
  esp_timer_create(&args, &timer);
  esp_timer_start_periodic(timer, 1000000);
}

Live live() {
  Lock lock;
  return state;
}

TimedCount timedCount() {
  Lock lock;
  return timed;
}

CalibrationInfo calibration() {
  Lock lock;
  CalibrationInfo i;
  i.state = cal.state();
  i.error = cal.error();
  i.progress = cal.progress();
  i.secondsLeft = cal.secondsLeft();
  i.internalCpm = cal.internalCpm();
  i.externalCpm = cal.externalCpm();
  i.factor = cal.factor();
  i.uncertainty = cal.uncertainty();
  return i;
}

int secondsHistory(float *cpm) {
  Lock lock;
  for (int i = 0; i < secondCount; i++) cpm[i] = secondRing[(secondHead + SECONDS - secondCount + i) % SECONDS];
  return secondCount;
}

int minutesHistory(float *cpm) {
  Lock lock;
  for (int i = 0; i < minuteCount; i++) cpm[i] = minuteRing[(minuteHead + MINUTES - minuteCount + i) % MINUTES];
  return minuteCount;
}

void resetDose() {
  Lock lock;
  state.dose = 0;
}

void resetMax() {
  Lock lock;
  state.maxRate = 0;
}

void resetCounts() {
  Lock lock;
  for (int i = 0; i < 2; i++) base[i] = pulses::count(i);
  state.counts = 0;
}

void startCount(uint16_t minutes, bool log) {
  minutes = constrain(minutes, 1, 995);
  {
    Lock lock;
    finishCount();
    timed = TimedCount();
    timed.state = TimedCount::State::Running;
    timed.minutes = minutes;
    timedPath = "";
  }
  if (!log) return;
  // Finding a free file name can take a while, so the count doesn't wait for it
  io::post([] {
    String path = storage::createLog();
    if (path.isEmpty()) return;
    Settings s = settings::get();
    File f = SD.open(path, FILE_WRITE);
    if (!f) return;
    f.print(logHeader(path, s));
    f.close();
    Lock lock;
    if (timed.state != TimedCount::State::Running) return;
    timedPath = path;
    timed.logging = true;
    strlcpy(timed.file, path.substring(path.lastIndexOf('/') + 1).c_str(), sizeof(timed.file));
  });
}

void stopCount() {
  Lock lock;
  finishCount();
}

void clearCount() {
  Lock lock;
  finishCount();
  timed = TimedCount();
}

void startCalibration(uint16_t minutes) {
  Settings s = settings::get();
  Lock lock;
  calTube = s.tube;
  cal.start(constrain(minutes, 1, 240) * 60, s.volts(0) != s.volts(1), s.factor(0), s.deadTime(0), s.deadTime(1));
}

void stopCalibration() {
  Lock lock;
  cal.stop();
}

bool applyCalibration() {
  float factor;
  uint8_t tube;
  {
    Lock lock;
    if (cal.state() != Calibration::State::Done) return false;
    factor = cal.factor();
    tube = calTube;
    cal.stop();
  }
  settings::edit([&](Settings &s) { s.calibrated[tube] = factor; });
  return true;
}

void silenceAlarm() {
  Lock lock;
  state.silenced = true;
  alarmLight = alarmSound = false;
}

void identify() {
  identifyUntil = millis() + 3000;
  xTaskNotifyGive(feedbackTask);
}

void setQuiet(bool on) {
  quiet = on;
}

const char *tubeName(uint8_t input) {
  return input == 0 ? internalTube().name : externalTube(settings::get().tube).name;
}

}  // namespace device

// --- Load of the cores ---------------------------------------------------------

namespace tasks {

Load load() {
  static uint32_t idle[2], total;
  uint32_t now = (uint32_t)esp_timer_get_time();
  uint32_t used[2];
  for (int c = 0; c < 2; c++) used[c] = ulTaskGetIdleRunTimeCounterForCore(c);
  uint32_t span = now - total;
  Load l = { 0, 0 };
  if (span) {
    l.core0 = 100 - min<uint64_t>(100, (uint64_t)(used[0] - idle[0]) * 100 / span);
    l.core1 = 100 - min<uint64_t>(100, (uint64_t)(used[1] - idle[1]) * 100 / span);
  }
  idle[0] = used[0];
  idle[1] = used[1];
  total = now;
  return l;
}

}  // namespace tasks
