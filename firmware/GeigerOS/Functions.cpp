// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Functions.cpp - hardware init, alarm levels, high voltage, buzzer,
// LED task, backlight, persistent settings (EEPROM) and serial log.

#include <Arduino.h>
#include <EEPROM.h>

#include "Display.h"
#include "ESP32_SD.h"
#include "Functions.h"
#include "Measure.h"
#include "Pins.h"
#include "Pitches.h"
#include "Settings.h"

// ---------------------------------------------------------------------------
// EEPROM layout
// ---------------------------------------------------------------------------

#define EEPROM_SIZE           24
#define EE_TOUCH_CAL          0  // 5 x uint16, bytes 0-9
#define EE_LANGUAGE           10
#define EE_TIME_FORMAT        11
#define EE_DISPLAY_TIMEOUT    12  // minutes, 61 = never
#define EE_TUBE_MODEL         13
#define EE_DOSE_UNIT          14
#define EE_CUSTOM_HV_LEVEL    15
#define EE_TOTAL_DOSE_ALERT   16
#define EE_DOSE_ALERT         17
#define EE_CUSTOM_ZERO_EFFECT 18  // uint16, bytes 18-19
#define EE_FIRST_BOOT         20
#define EE_ACCENT_COLOR       21  // uint16, bytes 21-22

// ---------------------------------------------------------------------------
// Variables
// ---------------------------------------------------------------------------

bool BuzzerMode = true;                // true - buzzer on
bool LEDMode = true;                   // true - status LED on
unsigned int DoseLevel = 0;            // 0 - normal, 1 - activity, 2 - high, 3 - above alert rate, 4 - very high
unsigned int DoseAlertRate = 30;       // 10 - 90 uSv/h
unsigned int TotalDoseAlertRate = 35;  // 30 - 90 uSv
unsigned int TotalDoseLevel = 0;       // 0 - low, 1 - elevated, 2 - above alert, 3 - very high
unsigned int MaxDoseUnit = 0;          // 0 - uSv/h, 1 - mSv/h, 2 - Sv/h, 3 - mRem/h, 4 - Rem/h
float MaxDoseRate;
volatile bool TriggerLedOn = false;
unsigned int BuzzerCh = 1;

// LEDC channels. Backlight and buzzer are in different channel groups, so the
// tone frequency never changes the timer of the backlight. The high voltage
// (analogWrite in SetHV) gets its own timer from the ESP32 core.
static const unsigned int BACKLIGHT_CH = 10;
bool EEPROMValid = true;
unsigned int HVLevel = 4;
unsigned int DBright = 255;
unsigned int DTimeout = 600000;  // ms
bool FirstBoot = false;

static TaskHandle_t Task1;

// ---------------------------------------------------------------------------
// Startup
// ---------------------------------------------------------------------------

void HardwareInit() {
  if (SERIAL_OUTPUT) {
    Serial.begin(115200);
  }

  // Outputs
  pinMode(STAT_LED_RED, OUTPUT);
  pinMode(STAT_LED_GREEN, OUTPUT);
  pinMode(BUZZER, OUTPUT);
  pinMode(P_ON, OUTPUT);
  pinMode(EN_RST, OUTPUT);
  pinMode(D_BL, OUTPUT);
  pinMode(TIMER, OUTPUT);

  // Inputs
  pinMode(VBAT, INPUT);
  pinMode(BAT_STAT, INPUT);
  pinMode(SD_INT, INPUT);
  pinMode(T_IRQ, INPUT);

  if (TYPE != 2) {
    pinMode(G_INT, INPUT_PULLUP);
  }
  if (TYPE != 1) {
    pinMode(G_EXT, INPUT_PULLUP);
  }

  digitalWrite(P_ON, HIGH);  // Keep the power latch on

  // Status LEDs are active low
  digitalWrite(STAT_LED_GREEN, HIGH);
  digitalWrite(STAT_LED_RED, HIGH);

  Serial.print("SN: ");
  Serial.println(GetSerialNumber());

  ledcAttachChannel(D_BL, 10000, 8, BACKLIGHT_CH);

  SetDisplayBrightness(0);

  SetHV(HVLevel);

  bool rtcOnline = RTCInit();
  if (LOG >= 1) {
    Serial.println(rtcOnline ? "RTC ONLINE" : "RTC OFFLINE");
  }

  EEPROM.begin(EEPROM_SIZE);
  EepromLoad();

  if (!EEPROMValid) {
    // First start or corrupted settings: restore defaults and calibrate touch
    ResetEEPROM();
    EepromLoad();
    TFTInit();
    SDInit();
    TFTCalibrate();
    ESP.restart();
  }

  TFTInit();
  SDInit();
  DrawBootPage();

  digitalWrite(EN_RST, HIGH);  // Let the power button reset the MCU from now on

  if (FirstBoot) {
    FirstBootPage();
    FirstBoot = false;
    EepromSave();
  }

  if (TYPE != 2) {
    attachInterrupt(G_INT, InternTubeInterrupt, FALLING);
  }
  if (TYPE != 1) {
    attachInterrupt(G_EXT, ExternTubeInterrupt, FALLING);
  }
  if (TYPE == 2) {
    SelectIntExtTube = false;  // Lite+ has no internal tube
  }

  // Core 0 drives the status LED and alarm tone, core 1 runs the UI loop
  xTaskCreatePinnedToCore(Task1code, "Task1", 10000, NULL, 1, &Task1, 0);
}

// ---------------------------------------------------------------------------
// Status LED and alarm (runs on core 0)
// ---------------------------------------------------------------------------

static void FlashLeds(bool green, bool red) {
  if (green) digitalWrite(STAT_LED_GREEN, LOW);
  if (red) digitalWrite(STAT_LED_RED, LOW);
  vTaskDelay(20);
  digitalWrite(STAT_LED_GREEN, HIGH);
  digitalWrite(STAT_LED_RED, HIGH);
}

void Task1code(void *pvParameters) {
  Serial.print("Task1 running on core ");
  Serial.println(xPortGetCoreID());

  for (;;) {
    if (DoseLevel <= 2) {
      // One flash per pulse: green - normal, yellow - activity, red - high
      if (TriggerLedOn && LEDMode) {
        FlashLeds(DoseLevel <= 1, DoseLevel >= 1);
        TriggerLedOn = false;
      }
    } else {
      // Above the alert rate: continuous alarm
      if (LEDMode) digitalWrite(STAT_LED_RED, LOW);
      if (BuzzerMode) {
        ESPTone(NOTE_A4, 500);
      } else if (LEDMode) {
        vTaskDelay(500);
      }
      digitalWrite(STAT_LED_RED, HIGH);
      if (BuzzerMode || LEDMode) {
        vTaskDelay(300);
      }
    }
    vTaskDelay(1);
  }
}

// ---------------------------------------------------------------------------
// Display backlight
// ---------------------------------------------------------------------------

void SetDisplayBrightness(unsigned int brightness) {  // 0 - 255
  ledcWrite(D_BL, min(brightness, 255u));
}

// ---------------------------------------------------------------------------
// High voltage: PWM on the TLC555 control input sets the tube voltage
// ---------------------------------------------------------------------------

void SetHV(unsigned int level) {  // 0 - 250 V, 1 - 300 V, 2 - 350 V, 3 - 400 V, 4 - 450 V
  static const uint8_t HV_PWM[] = { 255, 203, 200, 120, 0 };
  if (level < sizeof(HV_PWM)) {
    analogWrite(TIMER, HV_PWM[level]);
  }
}

// ---------------------------------------------------------------------------
// Alarm levels
// ---------------------------------------------------------------------------

void SetDoseLevel() {
  // Anything displayed in mSv/h, Sv/h or Rem/h is far above every threshold
  if (((DoseUnit == 0) && (DoseUnitSievert > 0)) || ((DoseUnit == 1) && (DoseUnitRem > 0))) {
    DoseLevel = 4;
    return;
  }

  float uSvPerHour = (DoseUnit == 0) ? DoseRate : DoseRate / 0.1;  // 1 mRem/h = 10 uSv/h

  if (uSvPerHour < 0.3) {
    DoseLevel = 0;
  } else if (uSvPerHour < 3) {
    DoseLevel = 1;
  } else if (uSvPerHour < DoseAlertRate) {
    DoseLevel = 2;
  } else if (uSvPerHour < 100) {
    DoseLevel = 3;
  } else {
    DoseLevel = 4;
  }
}

void SetFullDoseLevel() {
  float uSv = (DoseUnit == 0) ? TotalDose : TotalDose / 0.1;

  if (uSv < 20.00) {
    TotalDoseLevel = 0;
  } else if (uSv < TotalDoseAlertRate) {
    TotalDoseLevel = 1;
  } else if (uSv < 100.00) {
    TotalDoseLevel = 2;
  } else {
    TotalDoseLevel = 3;
  }
}

// Value in uSv/h (units 0-2) or mRem/h (units 3-4)
static float ToBaseUnit(float rate, unsigned int unit) {
  switch (unit) {
    case 1:
    case 4:
      return rate * 1000.0f;
    case 2:
      return rate * 1000000.0f;
    default:
      return rate;
  }
}

void SetMaxDoseRate() {
  unsigned int unit = (DoseUnit == 0) ? DoseUnitSievert : 3 + DoseUnitRem;
  bool sameUnitSystem = (unit >= 3) == (MaxDoseUnit >= 3);

  if (!sameUnitSystem || (ToBaseUnit(DoseRate, unit) > ToBaseUnit(MaxDoseRate, MaxDoseUnit))) {
    MaxDoseRate = DoseRate;
    MaxDoseUnit = unit;
  }
}

// ---------------------------------------------------------------------------
// Buzzer
// ---------------------------------------------------------------------------

void ESPTone(unsigned int frequency, unsigned long duration) {
  ledcAttachChannel(BUZZER, frequency, 10, BuzzerCh);
  ledcWriteTone(BUZZER, frequency);
  if (duration) {
    delay(duration);
    ESPNoTone();
  }
}

void ESPNoTone() {
  ledcWrite(BUZZER, 0);
  ledcDetach(BUZZER);

  // ledcDetach() releases the pin completely. Without this, digitalWrite() in
  // the pulse interrupt has no effect and the clicks stay silent after a tone.
  pinMode(BUZZER, OUTPUT);
  digitalWrite(BUZZER, LOW);
}

// ---------------------------------------------------------------------------
// Persistent settings
// ---------------------------------------------------------------------------

static void UpdateByte(int address, uint8_t value) {
  if (EEPROM.read(address) != value) {
    EEPROM.write(address, value);
  }
}

void writeUnsignedIntIntoEEPROM(int address, unsigned int number) {  // 2 bytes, big endian
  EEPROM.write(address, (number >> 8) & 0xFF);
  EEPROM.write(address + 1, number & 0xFF);
}

unsigned int readUnsignedIntFromEEPROM(int address) {
  return (EEPROM.read(address) << 8) + EEPROM.read(address + 1);
}

void EepromSave() {
  for (int i = 0; i < 5; i++) {
    writeUnsignedIntIntoEEPROM(EE_TOUCH_CAL + 2 * i, calData[i]);
  }

  UpdateByte(EE_LANGUAGE, Language);
  UpdateByte(EE_TIME_FORMAT, TimeFormat ? 1 : 0);
  UpdateByte(EE_DISPLAY_TIMEOUT, DTimeout / 60000);
  UpdateByte(EE_TUBE_MODEL, GeigerTubeModel);
  UpdateByte(EE_DOSE_UNIT, DoseUnit ? 1 : 0);
  UpdateByte(EE_CUSTOM_HV_LEVEL, CustomHVLevel);
  UpdateByte(EE_TOTAL_DOSE_ALERT, TotalDoseAlertRate);
  UpdateByte(EE_DOSE_ALERT, DoseAlertRate);
  writeUnsignedIntIntoEEPROM(EE_CUSTOM_ZERO_EFFECT, CustomZeroEffect);
  UpdateByte(EE_FIRST_BOOT, FirstBoot ? 1 : 0);
  writeUnsignedIntIntoEEPROM(EE_ACCENT_COLOR, (unsigned int)AccentColor);

  EEPROM.commit();

  Serial.println("All saved.");
}

void EepromLoad() {
  EEPROMValid = true;

  for (int i = 0; i < 5; i++) {
    unsigned int value = readUnsignedIntFromEEPROM(EE_TOUCH_CAL + 2 * i);
    if (value == 0xFFFF) {
      EEPROMValid = false;
    } else {
      calData[i] = value;
    }
  }

  uint8_t value;

  value = EEPROM.read(EE_LANGUAGE);
  if (value > 1) EEPROMValid = false;
  else Language = value;

  value = EEPROM.read(EE_TIME_FORMAT);
  if (value > 1) EEPROMValid = false;
  else TimeFormat = value;

  value = EEPROM.read(EE_DISPLAY_TIMEOUT);
  if (value > 61) EEPROMValid = false;
  else DTimeout = value * 60000UL;

  value = EEPROM.read(EE_TUBE_MODEL);
  if (value > 4) EEPROMValid = false;
  else GeigerTubeModel = value;

  value = EEPROM.read(EE_DOSE_UNIT);
  if (value > 1) EEPROMValid = false;
  else DoseUnit = value;

  value = EEPROM.read(EE_CUSTOM_HV_LEVEL);
  if (value > 4) EEPROMValid = false;
  else CustomHVLevel = value;

  value = EEPROM.read(EE_TOTAL_DOSE_ALERT);
  if (value > 90) EEPROMValid = false;
  else TotalDoseAlertRate = value;

  value = EEPROM.read(EE_DOSE_ALERT);
  if (value > 90) EEPROMValid = false;
  else DoseAlertRate = value;

  unsigned int word = readUnsignedIntFromEEPROM(EE_CUSTOM_ZERO_EFFECT);
  if (word == 0xFFFF) EEPROMValid = false;
  else CustomZeroEffect = word;

  value = EEPROM.read(EE_FIRST_BOOT);
  if (value > 1) EEPROMValid = false;
  else FirstBoot = value;

  word = readUnsignedIntFromEEPROM(EE_ACCENT_COLOR);
  if (word == 0xFFFF) EEPROMValid = false;
  else AccentColor = word;

  Serial.println(EEPROMValid ? "All load." : "EEPROM is not valid!");
}

// Restores the factory defaults (touch calibration is redone afterwards)
void ResetEEPROM() {
  EEPROM.write(EE_LANGUAGE, STD_LANGUAGE);
  EEPROM.write(EE_TIME_FORMAT, STD_TIME_FORMAT);
  EEPROM.write(EE_DISPLAY_TIMEOUT, 10);  // min
  EEPROM.write(EE_TUBE_MODEL, 0);        // SBM-20
  EEPROM.write(EE_DOSE_UNIT, 0);         // Sievert
  EEPROM.write(EE_CUSTOM_HV_LEVEL, 4);   // 450 V
  EEPROM.write(EE_TOTAL_DOSE_ALERT, 35);
  EEPROM.write(EE_DOSE_ALERT, 30);
  writeUnsignedIntIntoEEPROM(EE_CUSTOM_ZERO_EFFECT, 30);
  EEPROM.write(EE_FIRST_BOOT, 1);
  writeUnsignedIntIntoEEPROM(EE_ACCENT_COLOR, STD_ACCENT_COLOR);

  EEPROM.commit();
}

// 24-bit ID derived from the factory MAC address
unsigned int GetSerialNumber() {
  uint32_t chipId = 0;
  for (int i = 0; i < 17; i = i + 8) {
    chipId |= ((ESP.getEfuseMac() >> (40 - i)) & 0xff) << i;
  }
  return chipId;
}

// ---------------------------------------------------------------------------
// Serial log (LOG = 2 in Settings.h)
// ---------------------------------------------------------------------------

static const char *DoseRateUnitName(unsigned int unit) {
  static const char *NAMES[] = { "uSv/h", "mSv/h", "Sv/h", "mR/h", "R/h" };
  return (unit < 5) ? NAMES[unit] : "";
}

void SerialLog() {
  if (LOG != 2) {
    return;
  }

  static const char *DOSE_LEVEL_NAMES[] = { "Normal", "Low activity", "High", "Alert", "Very high" };
  static const char *TOTAL_DOSE_LEVEL_NAMES[] = { "Low", "Okay", "Over daily dose!", "Very high" };

  unsigned int unit = (DoseUnit == 0) ? DoseUnitSievert : 3 + DoseUnitRem;

  Serial.println();
  Serial.printf("Intern: %u\n", InternCurrentCount);
  Serial.printf("Extern: %u\n", ExternCurrentCount);
  Serial.printf("CPM: %u\n", CPM);
  Serial.printf("Dose: %.6f %s\n", DoseRate, DoseRateUnitName(unit));
  Serial.printf("Total Dose: %.6f %s\n", TotalDose, (DoseUnit == 0) ? "uSv" : "mR");
  Serial.printf("Dose level: %s\n", DOSE_LEVEL_NAMES[min(DoseLevel, 4u)]);
  Serial.printf("Total dose level: %s\n", TOTAL_DOSE_LEVEL_NAMES[min(TotalDoseLevel, 3u)]);
  Serial.printf("Max Dose: %.6f %s\n", MaxDoseRate, DoseRateUnitName(MaxDoseUnit));
  Serial.println();
  Serial.printf("BATVCC: %.2fV\n", BATVoltage);
  Serial.printf("Charging?: %s\n", IsCharging() ? "YES" : "NO");
  Serial.printf("BATPercent: %u%%\n", BATPercent);
  Serial.printf("BATPixel: %upx\n", BATPixelMaped);
  Serial.println();
  Serial.printf("Time (HH:MM:SS DD/MM/YY): %u:%u:%u %u/%u/%u\n", Hour, Minute, Second, Day, Month, Year);
  Serial.printf("Display pressed?: %s\n", DisplayPressed() ? "YES" : "NO");
  Serial.println();
}
