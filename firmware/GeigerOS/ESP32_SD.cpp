// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// ESP32_SD.cpp - micro SD card: mounting, firmware update from SD,
// factory reset file and timed-count logging.

#include <Arduino.h>
#include <FS.h>
#include <SD.h>
#include <SPI.h>
#include <Update.h>

#include "Display.h"
#include "ESP32_SD.h"
#include "Functions.h"
#include "Measure.h"
#include "Pins.h"
#include "Settings.h"

static void CreateDir(fs::FS &fs, const char *path);
static bool FileAvailable(fs::FS &fs, const String &path);
static void FactoryResetBySDFile(fs::FS &fs);
static void WriteTimingCountFile(fs::FS &fs, unsigned int part, const String &path);
static String FloatToStr(float value);

// ---------------------------------------------------------------------------
// Variables
// ---------------------------------------------------------------------------

unsigned int SDStat = 0;  // 0 - no card, 1 - mount failed, 2 - mounted
uint8_t cardType;
bool TimedCountSDLoggingStatus = false;
bool RestrictedModeStat = true;  // true - restricted mode active

static const char *LOG_DIR = "/GMZ_Data/TimingCountLogs";
static String FileName = "/GMZ_Data/TimingCountLogs/TimingCount000001.txt";

static const char *HV_LEVEL_NAMES[] = { "250V", "300V", "350V", "400V", "450V" };
static const char *EXTERNAL_TUBE_NAMES[] = { "SBM-20", "SBM-19/STS-6", "15 mm (Type B)", "Ludlum 44-9", "Custom" };

// ---------------------------------------------------------------------------
// Card handling
// ---------------------------------------------------------------------------

void SDInit() {
  if (RESTRICTED_MODE == 0) {
    RestrictedModeStat = false;
  }

  if (digitalRead(SD_INT) == HIGH) {  // Card detect switch is active low
    Serial.println("No SD inserted!");
    SDStat = 0;
    return;
  }

  if (!SD.begin(SD_CS, DisplaySPI())) {
    Serial.println("Card Mount Failed");
    SDStat = 1;
    return;
  }
  SDStat = 2;

  cardType = SD.cardType();

  switch (cardType) {
    case CARD_NONE:
      Serial.println("UNKNOWN card type");
      return;
    case CARD_MMC:
      Serial.println("SD Card Type: MMC");
      break;
    case CARD_SD:
      Serial.println("SD Card Type: SDSC");
      break;
    case CARD_SDHC:
      Serial.println("SD Card Type: SDHC");
      break;
    default:
      Serial.println("SD Card Type: UNKNOWN");
      break;
  }

  SearchForFirmware();

  CreateDir(SD, "/GMZ_Data");
  CreateDir(SD, LOG_DIR);
  CreateDir(SD, "/GMZ_Data/GMZ_Logs");

  FactoryResetBySDFile(SD);

  if ((RESTRICTED_MODE == 1) && FileAvailable(SD, "/ADMIN.txt")) {
    RestrictedModeStat = false;
  }

  Serial.println(RestrictedModeStat ? "Restricted mode enabled" : "Restricted mode disabled");
}

// Polled once per second: mounts a newly inserted card, forgets a removed one
void UpdateSDStat() {
  if (TYPE == 1) {
    return;
  }

  bool cardInserted = digitalRead(SD_INT) == LOW;

  if (cardInserted && (SDStat == 0)) {
    delay(300);  // Let the card settle in the socket
    SDInit();
  } else if (!cardInserted && (SDStat != 0)) {
    SD.end();  // Otherwise the next card is not mounted again
    SDStat = 0;
  }
}

// ---------------------------------------------------------------------------
// Firmware update and factory reset via files on the card
// ---------------------------------------------------------------------------

void progressCallBack(size_t currSize, size_t totalSize) {
  Serial.printf("Update process at %u of %u bytes...\n", currSize, totalSize);
}

// Renames /firmware.bin on the card to /firmware.bak and flashes it.
// The file is renamed first: if it kept its name, the device would install it
// again after every restart and never finish booting.
void SearchForFirmware() {
  Serial.print(F("\nSearch for firmware.."));
  if (!SD.exists("/firmware.bin")) {
    Serial.println(F("not found!"));
    return;
  }

  // Renaming fails if the backup of an earlier update still exists
  if (SD.exists("/firmware.bak")) {
    SD.remove("/firmware.bak");
  }
  if (!SD.rename("/firmware.bin", "/firmware.bak")) {
    Serial.println(F("found, but the file can't be renamed. Update skipped!"));
    return;
  }

  File firmware = SD.open("/firmware.bak");
  if (!firmware) {
    Serial.println(F("found, but the file can't be opened. Update skipped!"));
    return;
  }

  Serial.println(F("found! Try to update."));

  Update.onProgress(progressCallBack);

  if (Update.begin(firmware.size(), U_FLASH)) {
    Update.writeStream(firmware);
    if (Update.end()) {
      Serial.println(F("Update finished!"));
    } else {
      Serial.printf("Update error: %u\n", Update.getError());
    }
  } else {
    Serial.printf("Update could not start: %u\n", Update.getError());
  }

  firmware.close();
  delay(2000);

  ESP.restart();
}

static void FactoryResetBySDFile(fs::FS &fs) {
  if (!FileAvailable(fs, "/RESET.txt")) {
    return;
  }

  Serial.println("Factory reset file found");
  if (!fs.remove("/RESET.txt")) {
    Serial.println("Could not delete /RESET.txt");
  }
  Serial.println("Resetting all...");

  ResetEEPROM();
  ESP.restart();
}

// ---------------------------------------------------------------------------
// Timed count logging
// ---------------------------------------------------------------------------

// Called by the timed count UI: page 0 creates a new log file,
// page 2 appends one line per call, page 3 writes the summary.
void TimingCountSDLog() {
  if (SDStat != 2) {
    TimedCountSDLoggingStatus = false;
    return;
  }

  if ((TimedCountPage == 0) && TimedCountSDLogging) {
    TimedCountSDLoggingStatus = true;

    // Next free file name TimingCount000001.txt ... TimingCount999999.txt
    char path[64];
    unsigned long number = 1;
    do {
      snprintf(path, sizeof(path), "%s/TimingCount%06lu.txt", LOG_DIR, number++);
    } while (FileAvailable(SD, path) && (number <= 999999));

    if (number > 999999) {
      TimedCountSDLoggingStatus = false;
      Serial.println("SD full!");
      return;
    }

    FileName = path;
    WriteTimingCountFile(SD, 0, FileName);

  } else if ((TimedCountPage == 2) && TimedCountSDLogging && TimedCountSDLoggingStatus) {
    WriteTimingCountFile(SD, 1, FileName);

  } else if ((TimedCountPage == 3) && TimedCountSDLogging && TimedCountSDLoggingStatus) {
    WriteTimingCountFile(SD, 2, FileName);
    TimedCountSDLoggingStatus = false;
  }
}

static void WriteTimingCountHeader(File &file) {
  const bool german = (Language == 0);

  file.println(german ? "Allgemeine Daten:" : "General data:");

  file.print(german ? "Dateiname: " : "File name: ");
  file.println(FileName);

  file.print(german ? "Start Datum: " : "Start date: ");
  file.printf("%u/%u/%u", Day, Month, Year);
  file.println(" (DD/MM/YY)");

  file.print(german ? "Start Zeit: " : "Start time: ");
  file.printf("%u/%u/%u", Hour, Minute, Second);
  file.println(" (HH/MM/SS)");

  file.print(german ? "Dosis Maßeinheit: " : "Dose unit: ");
  file.println((DoseUnit == 0) ? "uSv/h" : "mRem/h");

  if (HVLevel < 5) {
    file.print(german ? "Zählrohr Spannung: " : "Counting tube voltage: ");
    file.println(HV_LEVEL_NAMES[HVLevel]);
  }

  if (SelectIntExtTube) {
    file.println(german ? "Zählrohr Typ: Intern" : "Counting tube type: Internal");
    file.print(german ? "Zählrohr Modell: " : "Counting tube model: ");
    file.println("J305 80mm");
  } else {
    file.println(german ? "Zählrohr Typ: Extern" : "Counting tube type: External");
    if (GeigerTubeModel < 5) {
      file.print(german ? "Zählrohr Modell: " : "Counting tube model: ");
      file.println(EXTERNAL_TUBE_NAMES[GeigerTubeModel]);
    }
  }

  file.println(german ? "Zeit Einheit: s" : "Time unit: s");
  file.println();

  file.println(german ? "Zeit\tCPM\tZählungen\tDosis" : "Time\tCPM\tCounts\tDose");
}

static void WriteTimingCountLine(File &file) {
  // Dose is always logged in the base unit (uSv/h or mRem/h)
  float scale = 1.0f;
  if (DoseUnit == 0) {
    if (DoseUnitSievert == 1) scale = 1000.0f;
    else if (DoseUnitSievert == 2) scale = 1000000.0f;
  } else if (DoseUnitRem == 1) {
    scale = 1000.0f;
  }

  file.print((millis() - TimedCountStartTime) / 1000);
  file.print("\t");
  file.print(CPM);
  file.print("\t");
  file.print(TimedCountCurrentCount);
  file.print("\t");
  file.println(FloatToStr(DoseRate * scale));
}

static void WriteTimingCountSummary(File &file) {
  const bool german = (Language == 0);

  file.println();
  file.print(german ? "Endzeit: " : "End time: ");
  file.printf("%u/%u/%u", TimedCountEndHour, TimedCountEndMinute, TimedCountEndSecond);
  file.println(" (HH/MM/SS)");

  file.print(german ? "Durchschnitts CPM: " : "Avg. CPM: ");
  file.println(TimedCountCPM);

  file.print(german ? "Laufzeit: " : "Runtime: ");
  file.print(float(millis() - TimedCountStartTime) / 60000.00);
  file.println(" min");
}

static void WriteTimingCountFile(fs::FS &fs, unsigned int part, const String &path) {
  File file = fs.open(path, (part == 0) ? FILE_WRITE : FILE_APPEND);
  if (!file) {
    Serial.printf("Could not open %s\n", path.c_str());
    return;
  }

  if (part == 0) {
    WriteTimingCountHeader(file);
    Serial.println("File created");
  } else if (part == 1) {
    WriteTimingCountLine(file);
  } else {
    WriteTimingCountSummary(file);
  }

  file.close();
}

// Two decimal places with a decimal comma (spreadsheet friendly in DE locale)
static String FloatToStr(float value) {
  int integerPart = (int)value;
  int fraction = (value - integerPart) * 100;
  return String(integerPart) + (fraction < 10 ? ",0" : ",") + String(fraction);
}

// ---------------------------------------------------------------------------
// File helpers
// ---------------------------------------------------------------------------

static void CreateDir(fs::FS &fs, const char *path) {
  if (fs.exists(path)) {
    return;
  }
  if (fs.mkdir(path)) {
    Serial.printf("Dir created: %s\n", path);
  } else {
    Serial.printf("mkdir failed: %s\n", path);
    SDStat = 1;
  }
}

static bool FileAvailable(fs::FS &fs, const String &path) {
  File file = fs.open(path);
  if (!file) {
    return false;
  }
  file.close();
  return true;
}
