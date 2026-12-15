"""Addon-only repairs to two measured openings in the V1.0.2 city shell."""

import numpy as np
from scipy import ndimage


def repair_shell(original, palette, exterior, manifest, min_x, min_z, deck):
    repaired = original.copy()
    hull = exterior.copy()
    glass = palette.index("minecraft:cyan_stained_glass")
    roof_materials = [palette.index("minecraft:" + name) for name in
                      ("cyan_stained_glass", "smooth_quartz", "sea_lantern")]

    # V1.0.1 cleared the parliament building parcel through Y288. Restore the
    # earlier measured skin and ribs across the cut, keeping the existing tower.
    parliament = next(building for building in manifest["buildings"] if building["name"] == "Central Parliament")
    x1, z1, x2, z2 = parliament["box_xz"]
    x = slice(x1 - min_x, x2 - min_x + 1)
    z = slice(z1 - min_z, z2 - min_z + 1)
    old_roof = exterior[270 - deck:289 - deck, z, x]
    parcel = repaired[270:289, z, x]
    opening = (parcel == 0) & np.isin(old_roof, roof_materials)
    if not opening.any():
        raise ValueError("Missing measured parliament roof gap")
    parcel[opening] = old_roof[opening]

    # The industrial shaft is a single interior gap in the original footprint.
    # Its duplicated glass walls descend to the deck. Replace the rim and hole
    # with the local roof surface instead of leaving a capped glass tube.
    x = slice(231 - min_x, 255 - min_x)
    z = slice(233 - min_z, 260 - min_z)
    early = exterior[:, z, x]
    roof = np.isin(early, roof_materials)
    measured = roof.any(axis=0)
    tags, _ = ndimage.label(ndimage.binary_fill_holes(measured) & ~measured)
    shaft = tags[240 - 233, 241 - 231]
    hole = tags == shaft
    if not shaft or np.count_nonzero(hole) != 65:
        raise ValueError("Unexpected geometry at the industrial glass shaft")
    rim = ndimage.binary_dilation(hole, iterations=4)
    top = len(early) - 1 - np.argmax(roof[::-1], axis=0)
    top = interpolate_roof(top, rim)
    height = np.arange(len(early))[:, None, None]
    envelope = height <= top
    # Form a three-block roof skin following the interpolated slope, with
    # vertical overlaps at steps so the cap meets the old skin on every edge.
    skin = envelope & ~ndimage.binary_erosion(envelope, iterations=3, border_value=1)
    skin &= height >= top - 4

    area = repaired[deck:, z, x]
    tube = (height >= 2) & rim & ~skin & roof & (area == early)
    area[tube] = 0
    hull[:, z, x][tube] = 0
    cap = rim & skin & (area == 0)
    area[cap] = glass
    floor_gap = hole & (area[0] == 0)
    area[0, floor_gap] = palette.index("minecraft:smooth_stone")
    hull[:, z, x][cap] = glass
    hull[0, z, x][floor_gap] = area[0, floor_gap]
    print(f"CITADEL_SHELL_REPAIRS parliament={opening.sum()} tube_removed={tube.sum()} "
          f"industrial_cap={cap.sum()} deck={floor_gap.sum()}")
    return repaired, hull


def interpolate_roof(top, rim):
    """Continue intact roof heights across the shaft and its distorted collar."""
    heights = top.astype(float)
    heights[rim] = np.mean(top[ndimage.binary_dilation(rim) & ~rim])
    for _ in range(256):
        smooth = np.zeros_like(heights)
        smooth[1:-1, 1:-1] = (heights[:-2, 1:-1] + heights[2:, 1:-1]
                              + heights[1:-1, :-2] + heights[1:-1, 2:]) * .25
        heights[rim] = smooth[rim]
    return np.rint(heights).astype(int)
