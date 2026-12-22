// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "Board.h"

#include <driver/gpio.h>
#include <driver/rtc_io.h>
#include <esp_sleep.h>

#include "../core/Pins.h"
#include "../core/Tubes.h"

namespace board {

// LEDC channels: neighbouring pairs share a timer, so every function has its own pair
static constexpr uint8_t CH_BUZZER = 1;
static constexpr uint8_t CH_HV = 4;
static constexpr uint8_t CH_BACKLIGHT = 10;
static constexpr uint16_t CLICK_US = 150;

static uint16_t currentVolts;
static bool toneActive;

void begin() {
  digitalWrite(pin::POWER_HOLD, HIGH);
  pinMode(pin::POWER_HOLD, OUTPUT);
  digitalWrite(pin::POWER_HOLD, HIGH);
  // After standby() the pins are still held. The latch may only be released after its output is set.
  gpio_deep_sleep_hold_dis();
  gpio_hold_dis((gpio_num_t)pin::POWER_HOLD);
  gpio_hold_dis((gpio_num_t)pin::HV_CONTROL);
  pinMode(pin::BUTTON_RESET, OUTPUT);
  digitalWrite(pin::BUTTON_RESET, LOW);
  pinMode(pin::LED_RED, OUTPUT);
  pinMode(pin::LED_GREEN, OUTPUT);
  led(false, false);
  pinMode(pin::BUZZER, OUTPUT);
  digitalWrite(pin::BUZZER, LOW);
  pinMode(pin::BATTERY, INPUT);
  pinMode(pin::CHARGING, INPUT);
  pinMode(pin::SD_DETECT, INPUT);
  pinMode(pin::TOUCH_IRQ, INPUT);

  ledcAttachChannel(pin::BACKLIGHT, 10000, 8, CH_BACKLIGHT);
  backlight(0);
  ledcAttachChannel(pin::HV_CONTROL, 1000, 8, CH_HV);
  setHighVoltage(HV_VOLTS[0]);
}

void powerOff() {
  backlight(0);
  tone(0);
  led(false, false);
  setHighVoltage(HV_VOLTS[0]);
  digitalWrite(pin::POWER_HOLD, LOW);
  delay(1500);
  // With USB connected the supply stays on. A touch then starts the device again.
  while (digitalRead(pin::TOUCH_IRQ) == LOW) delay(10);
  esp_sleep_enable_ext0_wakeup((gpio_num_t)pin::TOUCH_IRQ, 0);
  esp_deep_sleep_start();
}

void standby() {
  backlight(0);
  tone(0);
  led(false, false);
  while (digitalRead(pin::TOUCH_IRQ) == LOW) delay(10);
  // The supply has to stay on, and the high voltage at its lowest step
  ledcDetach(pin::HV_CONTROL);
  pinMode(pin::HV_CONTROL, OUTPUT);
  digitalWrite(pin::HV_CONTROL, HIGH);
  gpio_hold_en((gpio_num_t)pin::HV_CONTROL);
  gpio_hold_en((gpio_num_t)pin::POWER_HOLD);
  gpio_deep_sleep_hold_en();
  esp_sleep_enable_ext0_wakeup((gpio_num_t)pin::TOUCH_IRQ, 0);
  esp_deep_sleep_start();
}

void restart() {
  tone(0);
  backlight(0);
  ESP.restart();
}

void enableResetButton(bool enable) {
  digitalWrite(pin::BUTTON_RESET, enable);
}

bool charging() {
  return digitalRead(pin::CHARGING) == LOW;
}

uint16_t batteryRaw() {
  uint32_t sum = 0;
  for (int i = 0; i < 16; i++) sum += analogRead(pin::BATTERY);
  return sum / 16;
}

float batteryVolts() {
  // Measured with a bench supply: ADC value and battery voltage. The ADC of the ESP32 is not linear.
  static const struct { uint16_t adc; float volts; } TABLE[] = {
    { 2575, 3.20 }, { 2640, 3.25 }, { 2690, 3.30 }, { 2745, 3.35 }, { 2795, 3.40 }, { 2845, 3.45 }, { 2890, 3.50 },
    { 2955, 3.55 }, { 3010, 3.60 }, { 3060, 3.65 }, { 3120, 3.71 }, { 3175, 3.75 }, { 3240, 3.80 }, { 3300, 3.85 },
    { 3380, 3.90 }, { 3460, 3.95 }, { 3526, 4.00 }, { 3600, 4.05 }, { 3700, 4.10 }, { 4015, 4.24 }, { 4095, 4.29 },
  };
  static constexpr int POINTS = sizeof(TABLE) / sizeof(TABLE[0]);
  static constexpr float OFFSET = -0.10f;  // of the measurement path
  static float average = 0;

  float adc = constrain((int)batteryRaw(), (int)TABLE[0].adc, (int)TABLE[POINTS - 1].adc);
  int i = 1;
  while (i < POINTS - 1 && adc > TABLE[i].adc) i++;
  float part = (adc - TABLE[i - 1].adc) / (TABLE[i].adc - TABLE[i - 1].adc);
  float volts = TABLE[i - 1].volts + part * (TABLE[i].volts - TABLE[i - 1].volts) + OFFSET;

  average = average == 0 ? volts : average * 0.9f + volts * 0.1f;
  return average;
}

uint8_t batteryPercent(float volts) {
  return constrain((volts - 3.40f) * 100 / (4.15f - 3.40f), 0.0f, 100.0f);
}

void setHighVoltage(uint16_t volts) {
  static const uint8_t DUTY[HV_STEPS] = { 255, 203, 200, 120, 0 };  // for 250, 300, 350, 400, 450 V
  uint8_t step = 0;
  while (step < HV_STEPS - 1 && HV_VOLTS[step + 1] <= volts) step++;
  if (HV_VOLTS[step] == currentVolts) return;
  currentVolts = HV_VOLTS[step];
  ledcWrite(pin::HV_CONTROL, DUTY[step]);
}

uint16_t highVoltage() {
  return currentVolts;
}

void led(bool red, bool green) {
  digitalWrite(pin::LED_RED, !red);
  digitalWrite(pin::LED_GREEN, !green);
}

void click() {
  if (toneActive) return;
  digitalWrite(pin::BUZZER, HIGH);
  delayMicroseconds(CLICK_US);
  digitalWrite(pin::BUZZER, LOW);
}

void tone(uint16_t frequency) {
  if (frequency) {
    if (!toneActive) ledcAttachChannel(pin::BUZZER, frequency, 10, CH_BUZZER);
    toneActive = true;
    ledcWriteTone(pin::BUZZER, frequency);
  } else if (toneActive) {
    ledcWrite(pin::BUZZER, 0);
    ledcDetach(pin::BUZZER);
    pinMode(pin::BUZZER, OUTPUT);  // ledcDetach() releases the pin completely
    digitalWrite(pin::BUZZER, LOW);
    toneActive = false;
  }
}

void backlight(uint8_t percent) {
  // The eye sees brightness roughly logarithmically, a square curve makes the slider feel even
  uint32_t p = percent > 100 ? 100 : percent;
  ledcWrite(pin::BACKLIGHT, p == 0 ? 0 : max<uint32_t>(3, p * p * 255 / 10000));
}

uint32_t serialNumber() {
  uint64_t mac = ESP.getEfuseMac();
  return ((mac >> 24) & 0xFF) << 16 | ((mac >> 32) & 0xFF) << 8 | ((mac >> 40) & 0xFF);
}

String deviceName() {
  return "GMZ-" + String(serialNumber());
}

}  // namespace board
