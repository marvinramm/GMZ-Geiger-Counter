// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Ui.h - screen layout, navigation, dialogs and everything that can appear on top of a page.

#pragma once

#include <Arduino.h>
#include <functional>
#include <memory>
#include <vector>

#include "Theme.h"

namespace ui {

using Build = std::function<void(lv_obj_t *content)>;
using Update = std::function<void()>;

void begin();  // shows the start animation, then the main page
void loop();

// Opens a page above the current one. Only the visible page exists in memory: build() creates it,
// also when the user comes back to it. update() is called five times per second.
void open(S title, Build build, Update update = nullptr);
void openTitled(String title, Build build, Update update = nullptr);
void setUpdate(Update update);  // for pages that need objects created in build()
void back();
void rebuild();                 // after a change of the language, unit or colour
void home();

void ask(S title, S text, S confirm, theme::Kind kind, theme::Action action);
void info(S title, S text);
void toast(const char *text);
void lock(bool on);
void closeQuickPanel();
void powerOff();
void standby();

// Pages, defined in Pages*.cpp
void buildMeasure(lv_obj_t *content);
void buildHistory(lv_obj_t *content);
void buildDosimeter(lv_obj_t *content);
void buildCount(lv_obj_t *content);
void buildMenu(lv_obj_t *content);
void openTube();
void openWifi();
void openBluetooth();

// Fills the whole screen until it is done
void runTouchCalibration(std::function<void()> done);
void runSetup();
void showBoot(std::function<void()> done);

}  // namespace ui
