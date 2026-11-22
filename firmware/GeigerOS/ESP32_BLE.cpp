// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/codemarv42
//
// ESP32_BLE.cpp - Bluetooth Low Energy interface for the GMZ Connect app.
//
// The device advertises as "GMZ-0<model>_<serial number>" and exposes one
// service with ten read-only notify characteristics. All values are sent as
// UTF-8 strings once per display update (500 ms) while a client is connected.

#include <Arduino.h>

#include <BLE2902.h>
#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLEUtils.h>

#include "ESP32_BLE.h"
#include "Functions.h"
#include "Measure.h"
#include "Settings.h"

#define SERVICE_UUID "4fafc201-1fb5-459e-8fcc-c5c9c331914b"

enum BleValue {
  BLE_CPM,            // Counts per minute
  BLE_COUNT,          // Running count of the selected tube
  BLE_BATTERY,        // Battery level, e.g. "87%"
  BLE_HV,             // Tube voltage, e.g. "450V"
  BLE_DOSE_LEVEL,     // 0 - 4, see SetDoseLevel()
  BLE_DOSE_RATE,      // e.g. "0.1234 uSv/h"
  BLE_TUBE,           // "1" - internal, "0" - external
  BLE_TOTAL_DOSE,     // e.g. "1.23456 uSv"
  BLE_MAX_DOSE_RATE,  // e.g. "0.25 uSv/h"
  BLE_VERSION,        // GeigerOS version
  BLE_VALUE_COUNT
};

static const char *CHARACTERISTIC_UUIDS[BLE_VALUE_COUNT] = {
  "beb5483e-36e1-4688-b7f5-ea07361b26a8",
  "e3223119-9445-4e96-a4a1-85358c4046a2",
  "f33ed397-47ca-426a-9fd7-17cfbf5a90b5",
  "ee5c91a8-2e8e-477e-88c9-d28e7806e46c",
  "bf02b4c6-b886-4a13-beff-aaa9d5e119e2",
  "90abe9e7-91f2-4782-9ba9-b248804cb290",
  "f9d0f50d-f558-4472-9151-e8f053ae2f38",
  "f08aa913-8e8f-494a-ac3c-c586b6b719f0",
  "79b5e4af-5d56-4311-8e16-96708c8649e1",
  "71d5574a-b20c-4904-a0f2-135d2d39504f",
};

static const char *HV_LEVEL_NAMES[] = { "250V", "300V", "350V", "400V", "450V" };
static const char *DOSE_RATE_UNITS[] = { " uSv/h", " mSv/h", " Sv/h", " mRem/h", " Rem/h" };

// ---------------------------------------------------------------------------
// Variables
// ---------------------------------------------------------------------------

unsigned int BLEStat = 0;  // 0 - off, 1 - advertising, 2 - connected

static BLEServer *pServer = NULL;
static BLECharacteristic *pCharacteristics[BLE_VALUE_COUNT];

static volatile bool deviceConnected = false;
static bool oldDeviceConnected = false;

class ServerCallbacks : public BLEServerCallbacks {
  void onConnect(BLEServer *server) override {
    deviceConnected = true;
    BLEStat = 2;
  }

  void onDisconnect(BLEServer *server) override {
    deviceConnected = false;
    BLEStat = 1;
  }
};

// ---------------------------------------------------------------------------
// Code
// ---------------------------------------------------------------------------

static void Notify(BleValue id, const String &value) {
  pCharacteristics[id]->setValue(value.c_str());
  pCharacteristics[id]->notify();
}

static String DoseRateString() {
  unsigned int unit = (DoseUnit == 0) ? DoseUnitSievert : 3 + DoseUnitRem;
  // Four decimals in the base unit, two in the larger units
  unsigned int decimals = ((unit == 0) || (unit == 3)) ? 4 : 2;
  return String(DoseRate, decimals) + DOSE_RATE_UNITS[min(unit, 4u)];
}

static String TotalDoseString() {
  if (DoseUnit == 0) {  // TotalDose in uSv
    return (TotalDose >= 1000.00) ? String(TotalDose / 1000.0, 5) + " mSv" : String(TotalDose, 5) + " uSv";
  }
  // TotalDose in mRem
  return (TotalDose >= 1000.00) ? String(TotalDose / 1000.0, 5) + " Rem" : String(TotalDose, 5) + " mRem";
}

void BLELoop() {
  if (BLEStat == 0) {
    return;
  }

  if (deviceConnected) {
    unsigned int count = SelectIntExtTube ? InternCurrentCount : ExternCurrentCount;

    Notify(BLE_CPM, String(CPM));
    Notify(BLE_COUNT, String(count));
    Notify(BLE_BATTERY, String(BATPercent) + "%");
    Notify(BLE_HV, (HVLevel < 5) ? HV_LEVEL_NAMES[HVLevel] : "");
    Notify(BLE_DOSE_LEVEL, String(DoseLevel));
    Notify(BLE_DOSE_RATE, DoseRateString());
    Notify(BLE_TUBE, String(SelectIntExtTube));
    Notify(BLE_TOTAL_DOSE, TotalDoseString());
    Notify(BLE_MAX_DOSE_RATE, String(MaxDoseRate) + DOSE_RATE_UNITS[min(MaxDoseUnit, 4u)]);
    Notify(BLE_VERSION, GEIGEROS_VERSION);
  }

  // Client disconnected: restart advertising
  if (!deviceConnected && oldDeviceConnected) {
    delay(500);  // Give the Bluetooth stack time to settle
    pServer->startAdvertising();
    Serial.println("Start advertising");
  }

  oldDeviceConnected = deviceConnected;
}

void StartBLE() {
  String deviceName = "GMZ-0" + String(GMZ_MODEL_NR) + "_" + String(GetSerialNumber());
  BLEDevice::init(deviceName.c_str());

  pServer = BLEDevice::createServer();
  pServer->setCallbacks(new ServerCallbacks());

  BLEService *pService = pServer->createService(BLEUUID(SERVICE_UUID), 30, 0);

  for (int i = 0; i < BLE_VALUE_COUNT; i++) {
    pCharacteristics[i] = pService->createCharacteristic(CHARACTERISTIC_UUIDS[i], BLECharacteristic::PROPERTY_NOTIFY);

    // Every characteristic needs its own client configuration descriptor
    BLE2902 *descriptor = new BLE2902();
    descriptor->setNotifications(true);
    pCharacteristics[i]->addDescriptor(descriptor);
  }

  pService->start();

  BLEStat = 1;

  BLEAdvertising *pAdvertising = BLEDevice::getAdvertising();
  pAdvertising->addServiceUUID(SERVICE_UUID);
  pAdvertising->setScanResponse(false);
  pAdvertising->setMinPreferred(0x06);  // Helps with iPhone connection issues
  pAdvertising->setMinPreferred(0x12);
  BLEDevice::startAdvertising();
  Serial.println("Waiting for a client connection to notify...");
}

void StopBLE() {
  BLEDevice::stopAdvertising();
  BLEDevice::deinit();
  BLEStat = 0;
}
