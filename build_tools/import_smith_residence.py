"""Read the released Java world and crop the parcel, excluding long roadside scenery."""
import argparse
from functools import lru_cache
import io
import json
from pathlib import Path
import zipfile
import zlib

import nbtlib
from nbtlib import Compound, Int, List


def convert(source, layout, output):
    low = (-32, 55, -50)
    high = (31, 82, 39)
    design = json.loads(layout.read_text(encoding="utf-8"))
    with zipfile.ZipFile(source) as world:
        prefix, = [name.removesuffix("level.dat") for name in world.namelist()
                   if name.count("/") == 1 and name.endswith("/level.dat")]

        @lru_cache(None)
        def region(rx, rz):
            return world.read(prefix + f"region/r.{rx}.{rz}.mca")

        @lru_cache(None)
        def chunk(cx, cz):
            raw = region(cx // 32, cz // 32)
            slot = ((cx & 31) + ((cz & 31) * 32)) * 4
            offset = int.from_bytes(raw[slot:slot + 3], "big") * 4096
            size = int.from_bytes(raw[offset:offset + 4], "big")
            if offset < 8192 or raw[offset + 4] != 2:
                raise ValueError(f"Unsupported final chunk {cx},{cz}")
            result = nbtlib.File.parse(io.BytesIO(zlib.decompress(raw[offset + 5:offset + 4 + size])))
            if (result["xPos"], result["zPos"], result["DataVersion"]) != (cx, cz, 3465):
                raise ValueError(f"Mismatched final chunk {cx},{cz}")
            return result

        @lru_cache(None)
        def section(cx, cy, cz):
            for layer in chunk(cx, cz)["sections"]:
                if layer["Y"] == cy:
                    return layer["block_states"]
            raise ValueError(f"Missing final world section {cx},{cy},{cz}")

        @lru_cache(None)
        def block_entities(cx, cz):
            return {(int(e["x"]), int(e["y"]), int(e["z"])): e for e in chunk(cx, cz)["block_entities"]}

        palette = []
        indexes = {}
        blocks = []
        for x, y, z, _ in sorted(design["placements"], key=lambda row: (row[1], row[0], row[2])):
            if not all(start <= value <= end for start, value, end in zip(low, (x, y, z), high)):
                continue
            states = section(x // 16, y // 16, z // 16)
            choices = states["palette"]
            index = 0
            if len(choices) > 1:
                width = max(4, (len(choices) - 1).bit_length())
                packed = (x & 15) + ((z & 15) << 4) + ((y & 15) << 8)
                word = int(states["data"][packed // (64 // width)])
                index = (word >> ((packed % (64 // width)) * width)) & ((1 << width) - 1)
            state = choices[index]
            # Only the original garage LAB hatch starts closed. Never mutate a shared palette entry.
            if (x, y, z) == (-19, 63, -12) and state["Name"] == "minecraft:spruce_trapdoor":
                state = Compound(state)
                state["Properties"] = Compound(state["Properties"])
                state["Properties"]["open"] = nbtlib.String("false")
            key = state.snbt()
            if key not in indexes:
                indexes[key] = len(palette)
                palette.append(state)
            block = Compound(pos=List[Int](value - start for start, value in zip(low, (x, y, z))),
                             state=Int(indexes[key]))
            if entity := block_entities(x // 16, z // 16).get((x, y, z)):
                block["nbt"] = Compound({k: v for k, v in entity.items()
                                         if k not in {"x", "y", "z", "keepPacked"}})
            blocks.append(block)
        output.parent.mkdir(parents=True, exist_ok=True)
        root = Compound(DataVersion=Int(3465),
                        size=List[Int](end - start + 1 for start, end in zip(low, high)),
                        palette=List[Compound](palette), blocks=List[Compound](blocks),
                        entities=List[Compound]([]))
        nbtlib.File(root).save(output, gzipped=True)
        print(f"{len(blocks)} positions, {len(palette)} native states, parcel origin {low}, garage rel (18, 9, 56)")


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("source", type=Path)
    cli.add_argument("layout", type=Path)
    cli.add_argument("output", type=Path)
    args = cli.parse_args()
    convert(args.source, args.layout, args.output)
