package cn.zzydd.ricktechnology.addon.citadel.map;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.InflaterInputStream;

final class CitadelBlueprint {
    static final int MIN_Y = -64;
    static final int HEIGHT = 384;
    private static final int SECTION_COUNT = HEIGHT / 16;
    private static final int SECTION_SIZE = 16 * 16 * 16;
    private static final String RESOURCE = "/data/rick_technology_addon/citadel/citadel_v102.bin";
    private static final int SIGNATURE = 0x4354444c;

    private final BlockState[] palette;
    private final List<BlockPos> districts;
    private final Map<Long, Entry> chunks;
    private final List<ChunkPos> chunkPositions;

    private CitadelBlueprint(BlockState[] palette, List<BlockPos> districts, Map<Long, Entry> chunks,
                             List<ChunkPos> chunkPositions) {
        this.palette = palette;
        this.districts = List.copyOf(districts);
        this.chunks = Map.copyOf(chunks);
        this.chunkPositions = List.copyOf(chunkPositions);
    }

    static final class Unavailable extends IllegalStateException {
        private Unavailable(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private record LoadResult(CitadelBlueprint blueprint, Exception failure) {}

    private static final class Bundled {
        private static final LoadResult RESULT = load();
    }

    static CitadelBlueprint bundled() {
        LoadResult result = Bundled.RESULT;
        if (result.failure() != null) throw new Unavailable("Cannot load packaged Citadel V1.0.2", result.failure());
        return result.blueprint();
    }

    private static LoadResult load() {
        try (InputStream resource = CitadelBlueprint.class.getResourceAsStream(RESOURCE)) {
            if (resource == null) throw new IOException("Missing " + RESOURCE);
            DataInputStream input = new DataInputStream(new BufferedInputStream(resource));
            if (input.readInt() != SIGNATURE || input.readUnsignedShort() != 1) throw new IOException("Invalid Citadel blueprint format");
            int paletteSize = input.readUnsignedShort();
            if (paletteSize < 2 || paletteSize > 256) throw new IOException("Invalid Citadel palette length");
            BlockState[] palette = new BlockState[paletteSize];
            for (int index = 0; index < palette.length; index++) {
                palette[index] = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), input.readUTF(), false).blockState();
                if (palette[index].hasBlockEntity()) throw new IOException("Block entities are not part of the Citadel baseline");
            }
            if (!palette[0].is(Blocks.AIR) || !palette[palette.length - 1].is(Blocks.BARRIER)) {
                throw new IOException("Invalid Citadel air/barrier entries");
            }
            List<BlockPos> districts = new ArrayList<>(4);
            for (int district = 0; district < 4; district++) districts.add(new BlockPos(input.readShort(), 0, input.readShort()));
            int chunkCount = input.readUnsignedShort();
            if (chunkCount == 0 || chunkCount > 2000) throw new IOException("Invalid Citadel chunk count");
            Map<Long, Entry> chunks = new HashMap<>();
            List<ChunkPos> positions = new ArrayList<>(chunkCount);
            for (int index = 0; index < chunkCount; index++) {
                ChunkPos pos = new ChunkPos(input.readShort(), input.readShort());
                int length = input.readInt();
                if (length < 1 || length > SECTION_COUNT * (SECTION_SIZE + SECTION_SIZE / 8 + 2)) {
                    throw new IOException("Invalid encoded Citadel chunk length at " + pos);
                }
                if (chunks.putIfAbsent(pos.toLong(), new Entry(pos, readBytes(input, length))) != null) {
                    throw new IOException("Duplicate Citadel chunk " + pos);
                }
                positions.add(pos);
            }
            if (input.read() != -1) throw new IOException("Trailing Citadel blueprint data");
            Diagnostics.info("CITADEL_BLUEPRINT_READY", "version", CitadelMap.VERSION, "chunks", chunkCount, "palette", paletteSize);
            return new LoadResult(new CitadelBlueprint(palette, districts, chunks, positions), null);
        } catch (IOException | CommandSyntaxException | RuntimeException cause) {
            Diagnostics.error("CITADEL_BLUEPRINT_LOAD_FAILED", cause, "resource", RESOURCE);
            return new LoadResult(null, cause);
        }
    }

    private static byte[] readBytes(DataInputStream input, int length) throws IOException {
        byte[] bytes = input.readNBytes(length);
        if (bytes.length != length) throw new EOFException("Truncated Citadel blueprint");
        return bytes;
    }

    private static final class Entry {
        private final ChunkPos pos;
        private final byte[] encoded;
        private volatile Template decoded;
        private IOException failure;

        private Entry(ChunkPos pos, byte[] encoded) {
            this.pos = pos;
            this.encoded = encoded;
        }

        private Template template(BlockState[] palette) {
            Template current = decoded;
            return current != null ? current : decode(palette);
        }

        private synchronized Template decode(BlockState[] palette) {
            if (decoded != null) return decoded;
            if (failure != null) throw new Unavailable("Cannot decode Citadel map chunk " + pos, failure);
            try (DataInputStream input = new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(encoded)))) {
                Section[] sections = new Section[SECTION_COUNT];
                for (int section = 0; section < SECTION_COUNT; section++) {
                    int flags = input.readUnsignedByte();
                    if (flags == 0) continue;
                    if ((flags & ~3) != 0) throw new IOException("Unknown Citadel section flags");
                    byte[] states = (flags & 1) != 0 ? readBytes(input, SECTION_SIZE) : null;
                    if (states != null) for (byte state : states) {
                        if (Byte.toUnsignedInt(state) >= palette.length) throw new IOException("Invalid Citadel block palette index");
                    }
                    BitSet mask = (flags & 2) != 0 ? BitSet.valueOf(readBytes(input, SECTION_SIZE / 8)) : null;
                    sections[section] = new Section(states, mask);
                }
                if (input.read() != -1) throw new IOException("Trailing Citadel chunk data");
                decoded = new Template(palette, sections);
                return decoded;
            } catch (IOException cause) {
                failure = cause;
                Diagnostics.error("CITADEL_BLUEPRINT_CHUNK_FAILED", cause, "chunk", pos);
                throw new Unavailable("Cannot decode Citadel map chunk " + pos, cause);
            }
        }
    }

    private record Section(byte[] states, BitSet mask) {}

    static final class Template {
        private final BlockState[] palette;
        private final Section[] sections;

        private Template(BlockState[] palette, Section[] sections) {
            this.palette = palette;
            this.sections = sections;
        }

        boolean contains(int x, int y, int z) {
            Section section = sections[(y - MIN_Y) >> 4];
            return section != null && section.mask() != null && section.mask().get(index(x, y, z));
        }

        BlockState state(int x, int y, int z) {
            Section section = sections[(y - MIN_Y) >> 4];
            return section == null || section.states() == null ? palette[0]
                : palette[Byte.toUnsignedInt(section.states()[index(x, y, z)])];
        }

        boolean hasSection(int sectionY) {
            int index = sectionY - (MIN_Y >> 4);
            return index >= 0 && index < SECTION_COUNT && sections[index] != null && sections[index].states() != null;
        }

        void placeIn(ChunkAccess chunk) {
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
            for (int section = 0; section < SECTION_COUNT; section++) {
                if (sections[section] == null || sections[section].states() == null) continue;
                byte[] states = sections[section].states();
                int baseY = MIN_Y + section * 16;
                for (int index = 0; index < SECTION_SIZE; index++) {
                    int state = Byte.toUnsignedInt(states[index]);
                    if (state != 0) chunk.setBlockState(pos.set(minX + (index & 15), baseY + (index >> 8),
                        minZ + ((index >> 4) & 15)), palette[state], false);
                }
            }
        }

        private static int index(int x, int y, int z) {
            return ((y & 15) << 8) | ((z & 15) << 4) | (x & 15);
        }
    }

    Template chunk(int chunkX, int chunkZ) {
        Entry entry = chunks.get(ChunkPos.asLong(chunkX, chunkZ));
        return entry == null ? null : entry.template(palette);
    }

    List<ChunkPos> chunkPositions() {
        return chunkPositions;
    }

    int district(int x, int z) {
        int nearest = -1, best = Integer.MAX_VALUE;
        for (int district = 0; district < districts.size(); district++) {
            BlockPos center = districts.get(district);
            int dx = x - center.getX(), dz = z - center.getZ();
            int distance = dx * dx + dz * dz;
            if (distance < best) {
                nearest = district;
                best = distance;
            }
        }
        return nearest;
    }

    static boolean inHeight(int y) {
        return y >= MIN_Y && y < MIN_Y + HEIGHT;
    }
}
