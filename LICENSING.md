# Licensing

**Copyright © 2021–2026 Marvin Ramm** – https://github.com/marvinramm

Unless noted otherwise below, everything in this repository is licensed under the
[Creative Commons Attribution-NonCommercial-ShareAlike 4.0 International License](https://creativecommons.org/licenses/by-nc-sa/4.0/)
(CC BY-NC-SA 4.0). This covers the firmware (GeigerOS), the app (GMZ Connect), the hardware design files (schematics, Gerber files,
BOMs, housing files), the documentation, the images and the measurement data, including the files attached to
the releases. The full legal text is in [`LICENSE`](LICENSE).

## What you may do – free of charge

- **Use, build, study and modify** the Geiger counter and its firmware for private, educational and research
  purposes.
- **Share** the material and your modifications, as long as they are not used commercially.

## Conditions

1. **Attribution.** If you use, share or build on this work, credit it as follows, in your documentation,
   your repository or your publication:

   > Based on "GMZ Geiger Counter / GeigerOS" by Marvin Ramm,
   > https://github.com/marvinramm/GMZ-Geiger-Counter, licensed under CC BY-NC-SA 4.0.

   Also state whether you made changes.
2. **Non-commercial.** You may not use this work, or anything derived from it, primarily for commercial advantage
   or monetary compensation (CC BY-NC-SA 4.0, section 1(i)).
3. **ShareAlike.** If you publish an adaptation, you must use the same license.

## Commercial use

Commercial use is possible, but **only with a separate written agreement**. This applies, for example, to selling
devices or boards based on this design, using GeigerOS or parts of it in a product, or offering kits. The
agreement usually takes the form of a commercial license with a license fee or a revenue share.

Contact: **marvin@ramm-eng.de** – https://ramm-eng.de

## A friendly request

If you build a GMZ or use GeigerOS in a project or a publication, I'd be happy to hear about it (e-mail or a
GitHub issue). This is a request, not a license condition.

## No CE mark in the board files

I removed the CE mark of the GMZ-05 and GMZ-06 from the gerber files on 15 December 2026. Older downloads, photos and renders still
show it. It was **not a declaration of conformity for boards you build from these files**, and neither is the RoHS symbol on the
silkscreen. Please use the current files if you have boards made. Anyone who sells or gives away devices in the EU needs their own
conformity assessment, technical documentation and declaration of conformity, and has to register under the national WEEE and
battery rules.

## Third-party software

The compiled firmware and the app in the releases contain software and fonts of other authors, among them the ESP32 Arduino core
(LGPL 2.1). They keep their own licenses, see [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md). This also applies to the characters
and icons in `firmware/GeigerOS/src/ui/Fonts.c` (SIL Open Font License 1.1).

---

*The license does not grant patent or trademark rights (CC BY-NC-SA 4.0, section 2(b)(2)). The device generates
high voltage (up to ~450 V at very low current) and is not a calibrated or certified dosimeter. It is provided
without any warranty; you are solely responsible for safe construction and operation and for how you interpret
its readings.*
