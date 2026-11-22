# Hardware

All boards are two-layer PCBs designed in Autodesk EAGLE and assembled by hand (0402/0603 passives, QFN ICs).
This folder contains the schematics and the bills of materials of the last revision of each generation.
The **Gerber files** (incl. drill files and pick-and-place data), older revisions and the housing files are
attached to the [releases](../../../releases).

| Generation | Revision | Date | Board size | Folder | Release |
|---|---|---|---|---|---|
| GMZ-04 (V4) | rev 2, rev 3 | Feb / Mar 2021 | 65 × 110 mm | [`GMZ-04/`](GMZ-04/) | `gmz-04` |
| GMZ-05 (V5) | rev 1 | Aug 2022 | 62 × 106 mm | [`GMZ-05/`](GMZ-05/) | `gmz-05` |
| GMZ-06 (V6) | rev 1, rev 2 | Apr / Jul 2023 | 62 × 106 mm | [`GMZ-06/`](GMZ-06/) | `v1.5.0` |

## GMZ-04

- ESP32-WROOM module on an **M.2 card** ("calculation unit", key M, MINI and MAX card lengths), so the
  microcontroller can be swapped without touching the main board
- SBM-20 counter tube, high voltage from a TLC555 converter (MMBTA44, 10 mH), adjustable with trimmers
- 240 × 320 SPI touch display, MPU-6050 gyro, PCF8563 RTC, micro SD, buzzer, status LEDs
- Li-ion battery with MCP73831 charger and USB-C, 3D-printed housing

## GMZ-05

- **Chip-down ESP32** (ESP32-D0WDQ6, W25Q128 flash, 40 MHz crystal, PCB antenna) and CP2102N USB-serial converter
- **3.95" 320 × 480** ILI9488 display with XPT2046 touch controller
- **BNC input** for external tubes; tube voltage set via a digital potentiometer (MCP45HV31)
- RTC, micro SD, USB-C, 104050 Li-ion battery; acrylic cover and CNC-milled back

## GMZ-06

- Same chip-down ESP32 platform with a reworked layout
- **Two independent pulse inputs**: internal J305 (80 mm) and external tube on BNC
- High voltage 250–450 V, set by a PWM signal on the TLC555 converter (MMBTA44, 10 mH, 1 kV capacitors,
  4.7 MΩ anode resistors)
- RGB status LED, buzzer, RTC, micro SD, USB-C with CP2102N
- One board for three variants – the BOMs list what is fitted:

| BOM | Variant |
|---|---|
| [`GMZ-06_rev2_bom_PRO.csv`](GMZ-06/GMZ-06_rev2_bom_PRO.csv) | Internal and external tube, RTC, SD, USB-serial |
| [`GMZ-06_rev2_bom_Lite.csv`](GMZ-06/GMZ-06_rev2_bom_Lite.csv) | Internal tube only, without RTC, SD and USB-serial converter |
| [`GMZ-06_rev2_bom_LitePlus.csv`](GMZ-06/GMZ-06_rev2_bom_LitePlus.csv) | External tube only |

## BOM format

`designators, description, manufacturer_part, lcsc_part, qty_per_board, link` – the LCSC numbers can be used
directly for ordering. The display, the tube and the battery are standard parts from various online shops.

## Ordering boards

The Gerber archives from the releases can be uploaded to common PCB manufacturers as they are (2 layers).
They contain the copper, solder mask, silkscreen, paste and profile layers, the Excellon drill
file, pick-and-place files for both sides and the BOM exported from EAGLE.

> ⚠️ The high-voltage section carries up to about 450 V. Keep the clearances of the layout when you modify it,
> and don't touch the high-voltage section, the tube or the BNC centre pin while the device is on.
