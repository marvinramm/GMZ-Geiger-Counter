// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
//
// Forms.h - inputs that are used both in the settings and during the first setup.

#pragma once

#include "Theme.h"

namespace forms {

// Text field in page and a keyboard at the bottom of the screen, in the layout of the user's language.
// done is called by the OK key of the keyboard.
constexpr int KEYBOARD_HEIGHT = 216;
lv_obj_t *textInput(lv_obj_t *page, lv_obj_t *screen, const char *value, const char *hint, int maxLength, theme::Action done);
lv_obj_t *nameInput(lv_obj_t *page, lv_obj_t *screen, theme::Action done);
bool saveName(lv_obj_t *field);  // false if the text can't be a name

void accentColors(lv_obj_t *card, theme::Action changed = nullptr);
void mainViews(lv_obj_t *card);
void brightness(lv_obj_t *card);
void alarmLimits(lv_obj_t *card);
theme::Action dateTime(lv_obj_t *page);  // returns the function that sets the clock

}  // namespace forms
