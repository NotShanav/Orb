#!/usr/bin/env python3
"""Generate a multi-resolution Windows .ico asset for Offline Orb Handler."""

from __future__ import annotations

import math
from pathlib import Path
from PIL import Image, ImageDraw


def render_orb_icon(size: int = 256) -> Image.Image:
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)

    margin = int(size * 0.04)
    draw.ellipse((margin, margin, size - margin, size - margin), fill=(8, 8, 12, 255))

    cx = size / 2.0
    cy = size / 2.0
    radius = size * 0.36

    # Concentric dotted fluid rings matching Offline Orb's Cool -> Amber signature
    palette = [
        (74, 157, 255),   # azure
        (176, 123, 255),  # violet
        (232, 64, 143),   # magenta
        (255, 138, 31),   # orange
        (255, 193, 74),   # amber gold
    ]

    rows = 12
    cols = 24
    for r in range(1, rows):
        phi = math.pi * r / rows
        sp = math.sin(phi)
        cp = math.cos(phi)
        for c in range(cols):
            th = 2.0 * math.pi * c / cols
            nx = sp * math.cos(th)
            ny = cp
            nz = sp * math.sin(th)
            if nz < -0.2:
                continue
            wave = math.sin(nx * 3.0 + ny * 2.2) * 0.14
            rr = radius * (1.0 + wave)
            px = cx + nx * rr
            py = cy - ny * rr
            depth = max(0.0, min(1.0, (nz + 0.2) / 1.2))
            p_idx = min(len(palette) - 1, int(depth * (len(palette) - 1) + 0.35))
            pr, pg, pb = palette[p_idx]
            dot_r = max(1.2, (size / 256.0) * (2.6 + depth * 4.2))
            alpha = int(130 + 125 * depth)
            draw.ellipse((px - dot_r, py - dot_r, px + dot_r, py + dot_r), fill=(pr, pg, pb, alpha))

    return img


def main() -> None:
    root = Path(__file__).resolve().parent.parent
    assets_dir = root / "assets"
    assets_dir.mkdir(parents=True, exist_ok=True)
    ico_path = assets_dir / "offline_orb.ico"
    img = render_orb_icon(256)
    img.save(
        ico_path,
        format="ICO",
        sizes=[(16, 16), (24, 24), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)],
    )
    print(f"Generated {ico_path}")


if __name__ == "__main__":
    main()
