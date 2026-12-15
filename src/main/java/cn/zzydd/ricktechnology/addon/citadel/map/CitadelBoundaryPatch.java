package cn.zzydd.ricktechnology.addon.citadel.map;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import cn.zzydd.ricktechnology.addon.citadel.recovery.CitadelRecovery;
import cn.zzydd.ricktechnology.addon.parallel.ParallelChunkState;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/** Applies shipped map deltas as affected chunks load. ChunkSerializer persists progress with the block data. */
@Mod.EventBusSubscriber(modid = RickTechnologyAddon.ID)
public final class CitadelBoundaryPatch {
    private static final String BOUNDARY = "citadel_boundary_v1";
    private static final String SHELL = "citadel_shell_v1";
    private static final int CELLS_PER_TICK = 512;
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    private static final Map<ServerLevel, Map<ChunkPos, ArrayDeque<Pending>>> PENDING = new IdentityHashMap<>();

    private CitadelBoundaryPatch() {}

    @SubscribeEvent public static void load(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !CitadelAccess.isCitadel(level.dimension())
            || !(event.getChunk() instanceof LevelChunk chunk)) return;
        var state = ParallelChunkState.state(chunk);
        var work = new ArrayDeque<Pending>();
        for (var patch : Data.PATCHES) {
            Changes changes = patch.get(chunk.getPos());
            if (changes == null || state.getBoolean(changes.stamp())) continue;
            if (event.isNewChunk()) markApplied(chunk, changes.stamp());
            else work.add(new Pending(chunk, changes));
        }
        if (!work.isEmpty()) PENDING.computeIfAbsent(level, key -> new LinkedHashMap<>()).put(chunk.getPos(), work);
    }

    @SubscribeEvent public static void unload(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var jobs = PENDING.get(level);
        if (jobs != null) jobs.remove(event.getChunk().getPos());
    }

    @SubscribeEvent public static void unloadLevel(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) PENDING.remove(level);
    }

    @SubscribeEvent public static void tick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        var jobs = PENDING.get(level);
        if (jobs == null || jobs.isEmpty()) return;
        var recovery = CitadelRecovery.get(level.getServer());
        int budget = CELLS_PER_TICK;
        for (var iterator = jobs.values().iterator(); iterator.hasNext() && budget > 0;) {
            var queue = iterator.next();
            var job = queue.element();
            var pos = job.chunk.getPos();
            if (level.getChunkSource().getChunkNow(pos.x, pos.z) != job.chunk) continue;
            budget -= job.apply(recovery, level, budget);
            if (job.done()) {
                markApplied(job.chunk, job.changes.stamp());
                queue.remove();
                if (queue.isEmpty()) iterator.remove();
                Diagnostics.debug("CITADEL_BOUNDARY_PATCH", "patch", job.changes.stamp(), "chunk", pos, "changed", job.changed);
            }
        }
    }

    private static void markApplied(LevelChunk chunk, String stamp) {
        ParallelChunkState.state(chunk).putBoolean(stamp, true);
        chunk.setUnsaved(true);
    }

    private record Changes(String stamp, int[] cells, BlockState[] before) {
        boolean matches(int index, BlockState actual, BlockState target) {
            if (actual == target) return false;
            if (!stamp.equals(BOUNDARY)) return actual == before[index];
            return before[index].isAir() ? actual.isAir() && target.is(Blocks.BARRIER)
                : actual == before[index] && target.isAir();
        }
    }

    private static final class Pending {
        final LevelChunk chunk;
        final Changes changes;
        int cursor;
        int changed;

        Pending(LevelChunk chunk, Changes changes) {
            this.chunk = chunk;
            this.changes = changes;
        }

        int apply(CitadelRecovery recovery, ServerLevel level, int budget) {
            int start = cursor;
            var chunkPos = chunk.getPos();
            var pos = new BlockPos.MutableBlockPos();
            while (!done() && cursor - start < budget) {
                int packed = changes.cells()[cursor];
                pos.set(chunkPos.getMinBlockX() + (packed & 15), (packed >>> 8) + CitadelBlueprint.MIN_Y,
                    chunkPos.getMinBlockZ() + ((packed >>> 4) & 15));
                var before = chunk.getBlockState(pos);
                var expected = CitadelMap.baseline(pos);
                if (changes.matches(cursor, before, expected)) {
                    if (!recovery.replace(level, pos, before, expected, FLAGS)) return budget;
                    changed++;
                }
                cursor++;
            }
            return cursor - start;
        }

        boolean done() { return cursor == changes.cells().length; }
    }

    private static final class Data {
        static final List<Map<ChunkPos, Changes>> PATCHES = List.of(
            read(BOUNDARY, "boundary_patch_v1.bin.gz", 0x43425031),
            read(SHELL, "shell_patch_v1.bin.gz", 0x43534831));

        private static Map<ChunkPos, Changes> read(String stamp, String file, int signature) {
            String path = "/data/rick_technology_addon/citadel/" + file;
            try (var raw = CitadelBoundaryPatch.class.getResourceAsStream(path)) {
                if (raw == null) throw new IOException("Missing " + path);
                try (var input = new DataInputStream(new GZIPInputStream(raw))) {
                    if (input.readInt() != signature) throw new IOException("Invalid map patch signature");
                    boolean shell = stamp.equals(SHELL);
                    BlockState[] palette = shell ? readPalette(input) : null;
                    Map<ChunkPos, Changes> chunks = new HashMap<>();
                    int count = input.readUnsignedShort();
                    for (int i = 0; i < count; i++) {
                        var pos = new ChunkPos(input.readShort(), input.readShort());
                        int removes = shell ? 0 : input.readUnsignedShort();
                        int[] cells = new int[removes + input.readUnsignedShort()];
                        BlockState[] before = new BlockState[cells.length];
                        for (int cell = 0; cell < cells.length; cell++) {
                            cells[cell] = input.readInt();
                            if (cells[cell] < 0 || cells[cell] >= (CitadelBlueprint.HEIGHT << 8))
                                throw new IOException("Boundary cell outside build height");
                            if (shell) {
                                int index = input.readUnsignedByte();
                                if (index >= palette.length) throw new IOException("Invalid map patch palette index");
                                before[cell] = palette[index];
                            } else {
                                before[cell] = cell < removes ? Blocks.BARRIER.defaultBlockState() : Blocks.AIR.defaultBlockState();
                            }
                        }
                        chunks.put(pos, new Changes(stamp, cells, before));
                    }
                    if (input.read() != -1) throw new IOException("Unexpected boundary patch data");
                    return Map.copyOf(chunks);
                }
            } catch (IOException | CommandSyntaxException error) {
                Diagnostics.error("CITADEL_BOUNDARY_PATCH_UNAVAILABLE", error, "patch", stamp);
                return Map.of();
            }
        }

        private static BlockState[] readPalette(DataInputStream input) throws IOException, CommandSyntaxException {
            BlockState[] palette = new BlockState[input.readUnsignedShort()];
            for (int index = 0; index < palette.length; index++) {
                palette[index] = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), input.readUTF(), false).blockState();
            }
            return palette;
        }
    }
}
