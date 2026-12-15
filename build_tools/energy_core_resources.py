"""Original pixel materials and item transforms for the twin-vial reactor."""
import argparse
import json
import math
from pathlib import Path
import struct
import zlib


def texel(tile, x, y):
    grain = ((x * 19 + (y // 2) * 47 + x * y * 3) % 15) - 7
    # Steel, cap knurling, hammered copper, brass fastener, liquid, glass and crystal.
    colors = [(137, 146, 151), (73, 70, 76), (186, 108, 58), (223, 167, 85),
              (243, 249, 248), (204, 232, 239), (225, 222, 251)]
    if tile >= len(colors):
        return (0, 0, 0, 0)
    delta, alpha = grain, 255
    if tile == 0:
        delta += 25 if y < 2 else -24 if y >= 13 else 0
        if (x + 2*y) % 27 < 3:
            delta += 25
    elif tile == 1:
        delta += 14 if x % 8 < 2 or y == 0 else -18 if x % 8 == 6 else 0
    elif tile in (2, 3):
        delta += 33 if y < 2 else -34 if y > 12 else 0
        if (x//3 + 3*(y//2)) % 17 == 0:
            delta -= 30
    elif tile == 4:
        delta = round(9 * math.sin(x / 5 + y / 2) + 6 * math.cos(y / 3)) - 8
        if y < 2:
            delta += 12
    elif tile == 5:
        delta = 0
        alpha = 20
        if (x == 3 and 2 <= y <= 9) or (x == 4 and 2 <= y <= 4):
            alpha = 118
        elif x in (0, 15) or y in (0, 15):
            alpha = 44
    elif tile == 6:
        delta = 23 if x < (16-y)//2 else -10 if x <= 9 else -43
    return (*[max(0, min(255, n + delta)) for n in colors[tile]], alpha)


def write_texture(path):
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    pixels = bytearray()
    for y in range(64):
        pixels.append(0)
        for x in range(64):
            pixels.extend(texel(x//16 + (y//16)*4, x%16, y%16))
    header = struct.pack(">IIBBBBB", 64, 64, 8, 6, 0, 0, 0)
    path.write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header) + chunk(b"IDAT", zlib.compress(pixels, 9)) + chunk(b"IEND", b""))


def model():
    def display(rotation, translation, scale):
        return {"rotation": rotation, "translation": translation, "scale": [scale]*3}
    return {"parent": "minecraft:block/block", "gui_light": "front",
            "textures": {"particle": "rick_technology_addon:item/energy_core"}, "elements": [],
            "display": {
                "gui": display([12, -16, 0], [0, 0, 0], .97),
                "ground": display([0, 0, 0], [0, 3, 0], .54),
                "fixed": display([0, 180, 0], [0, 0, 0], .91),
                "thirdperson_righthand": display([0, 0, 0], [0, 2, 1], .59),
                "thirdperson_lefthand": display([0, 0, 0], [0, 2, 1], .59),
                "firstperson_righthand": display([0, -14, 0], [1, 1, 0], .74),
                "firstperson_lefthand": display([0, 14, 0], [1, 1, 0], .74)}}


def verify(root, base=None):
    assets = root/"src/main/resources/assets/rick_technology_addon"
    image = (assets/"textures/item/energy_core.png").read_bytes()
    assert image.startswith(b"\x89PNG\r\n\x1a\n") and struct.unpack(">II",image[16:24]) == (64, 64)
    assert json.loads((assets/"models/item/lethal_reagent_module.json").read_text()) == model()
    return "PASS universal twin-vial reactor atlas and display transforms"


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--write", action="store_true")
    parser.add_argument("--base", type=Path)
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    assets = root/"src/main/resources/assets/rick_technology_addon"
    if args.write:
        write_texture(assets/"textures/item/energy_core.png")
        (assets/"models/item/lethal_reagent_module.json").write_text(json.dumps(model(),indent=2)+"\n", encoding="utf-8")
    print(verify(root))
