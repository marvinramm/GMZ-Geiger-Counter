#!/usr/bin/env python3
# Copyright (c) 2021-2026 Marvin Ramm - CC BY-NC-SA 4.0, see LICENSING.md
"""Plots the shielding experiment (Jugend forscht 2021).

Usage:  python data/scripts/plot_shielding.py          (from the repository root)
Needs:  pandas, matplotlib
Writes: docs/images/shielding_count_rate.png, docs/images/shielding_transmission.png
"""
from pathlib import Path

import matplotlib.pyplot as plt
import pandas as pd

ROOT = Path(__file__).resolve().parents[2]
DATA = ROOT / "data" / "shielding.csv"
OUT = ROOT / "docs" / "images"

BACKGROUND_CPM = 23  # measured without a source
SURFACE, INK, INK_2, GRID = "#fcfcfb", "#0b0b0b", "#52514e", "#e4e3df"
SOURCES = ["Ra-226", "Kr-85", "Cs-137"]
COLOR = {"Ra-226": "#2a78d6", "Kr-85": "#eb6834", "Cs-137": "#1baf7a"}  # categorical slots 1-3
MARKER = {"Ra-226": "o", "Kr-85": "s", "Cs-137": "^"}
LABEL = {"Ra-226": "Ra-226 (α source)", "Kr-85": "Kr-85 (β source)", "Cs-137": "Cs-137 (γ source)"}
ABSORBERS = [("none", 0, "No absorber"), ("paper", 1, "Paper 1 mm"), ("plastic", 2, "Plastic 2 mm"),
             ("steel", 0.6, "Steel 0.6 mm"), ("steel", 3, "Steel 3 mm"), ("lead", 24, "Lead 24 mm")]

plt.rcParams.update({
    "figure.facecolor": SURFACE, "axes.facecolor": SURFACE, "savefig.facecolor": SURFACE,
    "axes.edgecolor": INK_2, "axes.labelcolor": INK_2, "xtick.color": INK_2, "ytick.color": INK_2,
    "text.color": INK, "font.size": 11, "axes.spines.top": False, "axes.spines.right": False,
    "axes.grid": True, "grid.color": GRID, "grid.linewidth": 0.8, "axes.axisbelow": True,
    "legend.frameon": False,
})


def load() -> pd.DataFrame:
    df = pd.read_csv(DATA)
    df["net_cpm"] = (df.count_rate_cpm - BACKGROUND_CPM).clip(lower=0)
    return df


def plot_count_rate(df: pd.DataFrame) -> None:
    fig, axes = plt.subplots(2, 3, figsize=(11, 6.6), dpi=150, sharex=True, sharey=True)
    for ax, (absorber, thickness, title) in zip(axes.flat, ABSORBERS):
        sub = df[(df.absorber == absorber) & (df.thickness_mm == thickness)]
        for src in SOURCES:
            s = sub[sub.source == src].sort_values("distance_cm")
            ax.plot(s.distance_cm, s.count_rate_cpm, color=COLOR[src], linewidth=2, marker=MARKER[src],
                    markersize=7, markeredgecolor=SURFACE, markeredgewidth=1.5, label=LABEL[src])
        ax.axhline(BACKGROUND_CPM, color=INK_2, linestyle="--", linewidth=1)
        ax.set_title(title, fontsize=11, loc="left", color=INK)
        ax.set_yscale("log")
        ax.set_ylim(15, 2500)
        ax.set_xticks([1, 5, 10, 15])
    axes[0, 0].text(15, BACKGROUND_CPM * 1.12, "background 23 CPM", color=INK_2, fontsize=8.5, ha="right",
                    va="bottom")
    for ax in axes[1]:
        ax.set_xlabel("Distance source – tube (cm)")
    for ax in axes[:, 0]:
        ax.set_ylabel("Count rate (CPM, log)")
    handles, labels = axes[0, 0].get_legend_handles_labels()
    fig.legend(handles, labels, loc="upper center", ncol=3, bbox_to_anchor=(0.5, 1.0))
    fig.suptitle("Count rate behind different absorbers (SBM-20 tube, 1 min per point)", y=0.945,
                 fontsize=12, color=INK)
    fig.tight_layout(rect=(0, 0, 1, 0.925))
    fig.savefig(OUT / "shielding_count_rate.png")
    plt.close(fig)


def transmission(df: pd.DataFrame, distance_cm: int = 5) -> pd.DataFrame:
    at = df[df.distance_cm == distance_cm]
    ref = at[at.absorber == "none"].set_index("source").net_cpm
    rows = []
    for absorber, thickness, title in ABSORBERS[1:]:
        sub = at[(at.absorber == absorber) & (at.thickness_mm == thickness)].set_index("source")
        for src in SOURCES:
            rows.append({"absorber": title, "source": src, "transmission_pct": 100 * sub.net_cpm[src] / ref[src]})
    return pd.DataFrame(rows)


def plot_transmission(t: pd.DataFrame) -> None:
    fig, ax = plt.subplots(figsize=(9, 4.8), dpi=150)
    absorbers = list(dict.fromkeys(t.absorber))
    width = 0.26
    for k, src in enumerate(SOURCES):
        s = t[t.source == src]
        xs = [i + (k - 1) * (width + 0.02) for i in range(len(absorbers))]
        ax.bar(xs, s.transmission_pct, width=width, color=COLOR[src], label=LABEL[src])
        for x, v in zip(xs, s.transmission_pct):
            ax.text(x, v + 2, f"{v:.0f}", ha="center", va="bottom", fontsize=8.5, color=INK_2)
    ax.set_xticks(range(len(absorbers)))
    ax.set_xticklabels(absorbers)
    ax.set_ylim(0, 115)
    ax.set_ylabel("Net count rate vs. no absorber (%)")
    ax.set_title("Transmission at 5 cm distance (background subtracted)", loc="left", fontsize=12, color=INK)
    ax.grid(axis="x", visible=False)
    ax.legend(loc="upper center", ncol=3, bbox_to_anchor=(0.5, -0.1))
    fig.tight_layout()
    fig.savefig(OUT / "shielding_transmission.png")
    plt.close(fig)


def main() -> None:
    df = load()
    plot_count_rate(df)
    t = transmission(df)
    plot_transmission(t)
    print(t.pivot(index="absorber", columns="source", values="transmission_pct").round(0)[SOURCES].to_string())


if __name__ == "__main__":
    main()
