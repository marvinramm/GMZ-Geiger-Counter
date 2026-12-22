// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.protocol

/** Share of the total dose for the three regions of the body, as in the dosimeter mode of the firmware. */
enum class BodyRegion(val share: Double) { HEAD(0.24), UPPER(0.33), LOWER(0.43) }

/** Tissue weighting factors of ICRP publication 103. Together they are 1. */
enum class Tissue(val weight: Double) {
    BONE_MARROW(0.12), COLON(0.12), LUNGS(0.12), STOMACH(0.12), BREAST(0.12), REMAINDER(0.12),
    GONADS(0.08),
    BLADDER(0.04), OESOPHAGUS(0.04), LIVER(0.04), THYROID(0.04),
    SKIN(0.01), BONE_SURFACE(0.01), BRAIN(0.01), SALIVARY_GLANDS(0.01),
}
