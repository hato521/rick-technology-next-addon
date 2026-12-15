"""Convert the accepted V1.0.2 Sponge schematic; never read level.dat or terrain."""

import argparse
import gzip
import io
import json
import struct
import zlib
from pathlib import Path
from zipfile import ZipFile

import nbtlib
import numpy as np
from scipy import ndimage
from citadel_shell_repairs import repair_shell


SOURCE = "Citadel_V1.0.2"
MIN_X, MIN_Y, MIN_Z = -363, 0, -389
SIZE_X, SIZE_Y, SIZE_Z = 647, 297, 710
DECK_Y = 198
WORLD_MIN_Y, WORLD_HEIGHT = -64, 384
DISTRICTS = ("central", "commercial", "morty", "industrial")
DESTINATION = (Path(__file__).resolve().parent.parent / "src/main/resources/data/"
               "rick_technology_addon/citadel/citadel_v102.bin")
BOUNDARY_PATCH = DESTINATION.with_name("boundary_patch_v1.bin.gz")
SHELL_PATCH = DESTINATION.with_name("shell_patch_v1.bin.gz")


def require(condition, reason):
    if not condition:
        raise ValueError(reason)


def load_accepted(directory):
    manifest = json.loads((directory / f"{SOURCE}_manifest.json").read_text(encoding="utf-8"))
    schematic = nbtlib.load(directory / "portable" / f"{SOURCE}_1.20.1.schem")
    require((int(schematic["Version"]), int(schematic["DataVersion"])) == (2, 3465), "Sponge v2 / Java 1.20.1 required")
    require(tuple(int(schematic[key]) for key in ("Width", "Height", "Length")) == (SIZE_X, SIZE_Y, SIZE_Z), "wrong schematic size")
    require(manifest["version"] == "1.0.2" and manifest["bounds"] == {"min": [MIN_X, MIN_Y, MIN_Z], "max": [283, 296, 320]},
            "wrong accepted revision or origin")
    require(not (schematic["Entities"] or schematic["BlockEntities"]) and tuple(schematic["Offset"]) == (0, 0, 0),
            "unexpected entity or schematic offset")
    count = int(schematic["PaletteMax"])
    require(1 <= count < 128 and count == len(schematic["Palette"]), "expected one-byte Sponge palette IDs")
    palette = [None] * count
    for name, identifier in schematic["Palette"].items():
        require(0 <= identifier < count and palette[identifier] is None, "invalid palette ID")
        palette[identifier] = name
    require(palette[0] == "minecraft:air" and "minecraft:barrier" not in palette, "wrong air/barrier palette")
    blocks = np.asarray(schematic["BlockData"]).view(np.uint8).reshape(SIZE_Y, SIZE_Z, SIZE_X)
    require(blocks.max() < count and np.count_nonzero(blocks) == manifest["non_air_blocks"] == 3_012_078,
            "invalid palette references or changed accepted block count")
    return manifest, palette, blocks


def load_upper_hull(package, palette):
    """Measure the empty exterior that V1.0.2 enlarged before carving streets and rooms."""
    with ZipFile(package) as archive, archive.open("Citadel_Exterior_v1_1.20.1.schem") as entry:
        with gzip.GzipFile(fileobj=entry) as stream:
            shell = nbtlib.File.parse(stream)
    shape = tuple(int(shell[key]) for key in ("Height", "Length", "Width"))
    require(shape == (198, 473, 431) and (int(shell["Version"]), int(shell["DataVersion"])) == (2, 3465)
            and tuple(shell["Offset"]) == (0, 0, 0), "wrong V1 exterior schematic")
    require(int(shell["Palette"]["minecraft:air"]) == 0 and int(shell["PaletteMax"]) == 15,
            "wrong V1 exterior palette")
    blocks = np.asarray(shell["BlockData"]).view(np.uint8).reshape(shape)
    require(blocks.max() < 15 and np.count_nonzero(blocks) == 873_384, "wrong V1 exterior geometry")
    # The map author used floor(index / 1.5) relative to the minimum corner on all axes.
    axes = (np.arange(DECK_Y, SIZE_Y), np.arange(SIZE_Z), np.arange(SIZE_X))
    indexes = [np.minimum(axis * 2 // 3, size - 1) for axis, size in zip(axes, shape)]
    states = {int(identifier): palette.index(name) for name, identifier in shell["Palette"].items()}
    lut = np.array([states[index] for index in range(len(states))], dtype=np.uint8)
    return lut[blocks[np.ix_(*indexes)]]


def derive_envelope(blocks, upper_hull):
    """Use the original exterior profile across cuts in the furnished map's dome or arm."""
    occupied = blocks != 0
    volume = np.pad(occupied, 1)
    open_deck = occupied[DECK_Y] & ~np.any(occupied[DECK_Y + 1:], axis=0)
    upper = occupied[DECK_Y:] | upper_hull
    footprint = np.any(upper, axis=0)
    bottom = DECK_Y + np.argmax(upper, axis=0)
    top = SIZE_Y - 1 - np.argmax(upper[::-1], axis=0)
    top[open_deck] = np.maximum(top[open_deck], DECK_Y + 4)
    altitude = np.arange(DECK_Y, SIZE_Y)[:, None, None]
    volume[DECK_Y + 1:-1, 1:-1, 1:-1] |= footprint & (altitude >= bottom) & (altitude <= top)
    # Close narrow notches between adjoining parts of the dome and arm, such as the
    # industrial glass seam. The deck below, the original block states, and wide
    # open space between districts do not participate in the correction.
    neighborhood = volume[DECK_Y - 2:]
    closed = ndimage.binary_closing(neighborhood, iterations=3)
    volume[DECK_Y:] |= closed[2:]
    volume = ndimage.binary_fill_holes(volume)
    barrier = ndimage.binary_dilation(volume) & ~volume
    return volume, barrier


def verify_play_space(manifest, palette, blocks, volume, barrier, roads_path):
    def indexes(position):
        x_pos, y_pos, z_pos = position
        return y_pos + 1, z_pos - MIN_Z + 1, x_pos - MIN_X + 1

    landing = (0, 199, 54)
    require(manifest["spawn"] == [.5, 199, 54.5] and palette[blocks[198, 54 - MIN_Z, -MIN_X]] == "minecraft:glowstone",
            "central landing floor moved")
    landmarks = [landing, *manifest["districts"].values(), *(gate["center"] for gate in manifest["gates"])]
    require(all(volume[indexes(point)] and not barrier[indexes(point)] for point in landmarks), "landmark or gate outside mask")
    require(not volume[indexes((-180, 199, 230))] and not volume[indexes((0, 297, 0))], "exterior classified as city")
    for position in ((-11, 284, -14), (-11, 284, -15), (10, 280, -5), (11, 280, -5),
                     (241, 200, 239), (241, 200, 240), (241, 200, 242)):
        y, z, x = indexes(position)
        require(volume[y, z, x] and not barrier[y, z, x] and blocks[y - 1, z - 1, x - 1] == 0,
                f"reported interior path is blocked: {position}")
    require(not np.any(barrier[1:-1, 1:-1, 1:-1] & (blocks != 0)), "barrier replaced original fabric")
    for level in (199, 200):
        require(blocks[level, 54 - MIN_Z, -MIN_X] == 0, "central landing obstructed")
    if roads_path:
        roads = np.load(roads_path, allow_pickle=False)
        require(roads.shape == (SIZE_Z, SIZE_X) and roads.dtype == np.bool_ and roads.sum() == 27_483,
                "wrong accepted road mask")
        feet = volume[200:202, 1:-1, 1:-1]
        require(np.all(feet[:, roads]) and not np.any(barrier[200:202, 1:-1, 1:-1][:, roads]), "accepted road obstructed")


def encode_chunks(blocks, volume, barrier, barrier_id):
    padded = np.pad(blocks, 1)
    padded[barrier] = barrier_id
    origin_x, origin_y, origin_z = MIN_X - 1, MIN_Y - 1, MIN_Z - 1
    first_y = origin_y - WORLD_MIN_Y
    chunks = []
    for chunk_z in range(origin_z // 16, (origin_z + padded.shape[1] - 1) // 16 + 1):
        low_z = max(chunk_z * 16, origin_z)
        high_z = min(chunk_z * 16 + 16, origin_z + padded.shape[1])
        for chunk_x in range(origin_x // 16, (origin_x + padded.shape[2] - 1) // 16 + 1):
            low_x = max(chunk_x * 16, origin_x)
            high_x = min(chunk_x * 16 + 16, origin_x + padded.shape[2])
            source = np.s_[:, low_z-origin_z:high_z-origin_z, low_x-origin_x:high_x-origin_x]
            states, mask = padded[source], volume[source]
            if not states.any() and not mask.any():
                continue
            target = np.s_[first_y:first_y + padded.shape[0], low_z-chunk_z*16:high_z-chunk_z*16,
                           low_x-chunk_x*16:high_x-chunk_x*16]
            chunk_states = np.zeros((WORLD_HEIGHT, 16, 16), np.uint8)
            chunk_mask = np.zeros((WORLD_HEIGHT, 16, 16), np.bool_)
            chunk_states[target], chunk_mask[target] = states, mask
            chunk = io.BytesIO()
            for section_states, section_mask in zip(chunk_states.reshape(-1, 4096), chunk_mask.reshape(-1, 4096)):
                flags = int(section_states.any()) | (int(section_mask.any()) << 1)
                chunk.write(bytes([flags]))
                if flags & 1:
                    chunk.write(section_states.tobytes())
                if flags & 2:
                    chunk.write(np.packbits(section_mask, bitorder="little").tobytes())
            chunks.append((chunk_x, chunk_z, zlib.compress(chunk.getvalue(), 6)))
    return chunks


def read_blueprint(path):
    with path.open("rb") as source:
        def read(fmt):
            return struct.unpack(fmt, source.read(struct.calcsize(fmt)))

        magic, version, states = read(">4sHH")
        require((magic, version) == (b"CTDL", 1), "unsupported previous blueprint")
        palette = [source.read(read(">H")[0]).decode("ascii") for _ in range(states)]
        source.read(len(DISTRICTS) * 4)
        chunks = {}
        for _ in range(read(">H")[0]):
            cx, cz, length = read(">hhI")
            chunks[cx, cz] = source.read(length)
        return palette, chunks


def decode_states(data):
    states = np.zeros(WORLD_HEIGHT * 256, dtype=np.uint8)
    if data is None:
        return states
    chunk = io.BytesIO(zlib.decompress(data))
    for offset in range(0, len(states), 4096):
        flags = chunk.read(1)[0]
        if flags & 1:
            states[offset:offset + 4096] = np.frombuffer(chunk.read(4096), np.uint8)
        if flags & 2:
            chunk.read(512)
    return states


def old_barriers(path):
    palette, chunks = read_blueprint(path)
    barrier_id = palette.index("minecraft:barrier")
    for chunk, data in chunks.items():
        for index in np.flatnonzero(decode_states(data) == barrier_id):
            yield chunk, int(index)


def write_boundary_patch(path, barrier, previous):
    from collections import defaultdict

    current = defaultdict(set)
    for y, z, x in np.argwhere(barrier).tolist():
        x, y, z = MIN_X + x - 1, MIN_Y + y - 1, MIN_Z + z - 1
        current[x // 16, z // 16].add(((y - WORLD_MIN_Y) << 8) | ((z & 15) << 4) | (x & 15))
    obsolete, missing = defaultdict(set), defaultdict(set)
    for blueprint in previous:
        prior = defaultdict(set)
        for chunk, cell in old_barriers(blueprint):
            prior[chunk].add(cell)
        for chunk in current.keys() | prior.keys():
            before, after = prior.get(chunk, set()), current.get(chunk, set())
            obsolete[chunk].update(before - after)
            missing[chunk].update(after - before)
    changes = [(chunk, sorted(obsolete[chunk]), sorted(missing[chunk]))
               for chunk in sorted(obsolete.keys() | missing.keys()) if obsolete[chunk] or missing[chunk]]
    with path.open("wb") as raw, gzip.GzipFile(filename="", mode="wb", fileobj=raw, mtime=0) as output:
        output.write(struct.pack(">4sH", b"CBP1", len(changes)))
        for (x, z), remove, place in changes:
            output.write(struct.pack(">hhHH", x, z, len(remove), len(place)))
            for cell in (*remove, *place):
                output.write(struct.pack(">I", cell))
    print("CITADEL_BOUNDARY_PATCH", len(changes), sum(len(remove) for _, remove, _ in changes),
          sum(len(place) for _, _, place in changes))


def write_shell_patch(path, palette, chunks, previous):
    """The first input delimits this repair. Earlier inputs supply recognized old states."""
    predecessors = []
    for blueprint in previous:
        old_palette, old_chunks = read_blueprint(blueprint)
        predecessors.append((np.array([palette.index(state) for state in old_palette], dtype=np.uint8), old_chunks))

    repairs = {}
    for cx, cz, data in chunks:
        target = decode_states(data)
        lut, old_chunks = predecessors[0]
        prior = lut[decode_states(old_chunks.get((cx, cz)))]
        cells = np.flatnonzero(prior != target)
        if not len(cells):
            continue
        previous_states = { (int(cell), int(prior[cell])) for cell in cells }
        for lut, old_chunks in predecessors[1:]:
            old = lut[decode_states(old_chunks.get((cx, cz)))]
            previous_states.update((int(cell), int(old[cell])) for cell in cells if old[cell] != target[cell])
        repairs[cx, cz] = sorted(previous_states)

    with path.open("wb") as raw, gzip.GzipFile(filename="", mode="wb", fileobj=raw, mtime=0) as output:
        output.write(struct.pack(">4sH", b"CSH1", len(palette)))
        for state in palette:
            name = state.encode("ascii")
            output.write(struct.pack(">H", len(name)) + name)
        output.write(struct.pack(">H", len(repairs)))
        for (x, z), cells in sorted(repairs.items()):
            output.write(struct.pack(">hhH", x, z, len(cells)))
            for cell, expected in cells:
                output.write(struct.pack(">IB", cell, expected))
    print("CITADEL_SHELL_PATCH", len(repairs), sum(len(cells) for cells in repairs.values()))


def convert(directory, roads, output, exterior=None, previous=(), boundary_patch=BOUNDARY_PATCH,
            shell_predecessors=(), shell_patch=SHELL_PATCH):
    manifest, palette, blocks = load_accepted(directory)
    upper_hull = load_upper_hull(exterior or directory.parent / "Citadel_Exterior_v1_PORTABLE.zip", palette)
    blocks, upper_hull = repair_shell(blocks, palette, upper_hull, manifest, MIN_X, MIN_Z, DECK_Y)
    volume, barrier = derive_envelope(blocks, upper_hull != 0)
    verify_play_space(manifest, palette, blocks, volume, barrier, roads)
    chunks = encode_chunks(blocks, volume, barrier, len(palette))
    palette.append("minecraft:barrier")
    result = io.BytesIO()
    result.write(struct.pack(">4sHH", b"CTDL", 1, len(palette)))
    for state in palette:
        text = state.encode("ascii")
        result.write(struct.pack(">H", len(text)))
        result.write(text)
    for district in DISTRICTS:
        center_x, _, center_z = manifest["districts"][district]
        result.write(struct.pack(">hh", center_x, center_z))
    result.write(struct.pack(">H", len(chunks)))
    for chunk_x, chunk_z, data in chunks:
        result.write(struct.pack(">hhI", chunk_x, chunk_z, len(data)))
        result.write(data)
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_bytes(result.getbuffer())
    if previous:
        write_boundary_patch(boundary_patch, barrier, previous)
    if shell_predecessors:
        write_shell_patch(shell_patch, palette, chunks, shell_predecessors)
    print(f"CITADEL_CONVERT_PASS source={manifest['non_air_blocks']} repaired={np.count_nonzero(blocks)} barriers={np.count_nonzero(barrier)} "
          f"legal_voxels={np.count_nonzero(volume)} chunks={len(chunks)} bytes={output.stat().st_size}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path, help="directory of the approved V1.0.2 delivery")
    parser.add_argument("--roads-mask", type=Path, help="optional accepted road_mask.npy for additional route clearance verification")
    parser.add_argument("--output", type=Path, default=DESTINATION)
    parser.add_argument("--exterior-package", type=Path, help="original empty hull (default: sibling Citadel_Exterior_v1_PORTABLE.zip)")
    parser.add_argument("--previous-blueprint", action="append", type=Path, default=[], help="shipped blueprint to include in the boundary repair")
    parser.add_argument("--boundary-patch", type=Path, default=BOUNDARY_PATCH)
    parser.add_argument("--shell-predecessor", action="append", type=Path, default=[],
                        help="pre-repair beta3 first, followed by older releases for expected-state matching")
    parser.add_argument("--shell-patch", type=Path, default=SHELL_PATCH)
    arguments = parser.parse_args()
    convert(arguments.input, arguments.roads_mask, arguments.output, arguments.exterior_package,
            arguments.previous_blueprint, arguments.boundary_patch, arguments.shell_predecessor, arguments.shell_patch)
