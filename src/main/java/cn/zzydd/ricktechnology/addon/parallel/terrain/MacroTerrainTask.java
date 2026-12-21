package cn.zzydd.ricktechnology.addon.parallel.terrain;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;

/** One unpublished chunk. Each call on the chunk executor processes 16 columns, one section,
 * or one metadata cleanup. The caller starts native lighting only after all writers finish. */
public final class MacroTerrainTask {
    private enum Stage { PLAN, SECTIONS, HEIGHTS, METADATA, DATA_READY, LIGHT, DONE }
    public record Stats(long cellVisits, int changedBlocks, int destroyedBlockEntities, int waterSeeds,
                        int metadataWork, int steps, long serverNanos) {}
    private final LevelChunk chunk;
    private final UniverseCatalog.Entry entry;
    private final CompoundTag state;
    private final MacroTerrain.Phase phase;
    private final MacroSectionEdit edits;
    private final List<MacroPlanner.Site> sites;
    private final int[] ground, lowestWater;
    private final MacroShape.Column[] profiles;
    private final boolean[] exposed;
    private final int waterHeight;
    private final boolean fungal;
    private Stage stage;
    private int column, section, metadataWork, steps;
    private long visits, nanos;
    private CompletableFuture<Void> lighting;

    MacroTerrainTask(LevelChunk chunk, UniverseCatalog.Entry entry, CompoundTag state,
                     MacroTerrain.Phase phase, List<MacroPlanner.Site> sites) {
        this.chunk = chunk; this.entry = entry; this.state = state; this.phase = phase;
        this.sites = sites;
        edits = new MacroSectionEdit(chunk);
        waterHeight = Math.max(chunk.getMinBuildHeight() + 1, Math.min(chunk.getMaxBuildHeight(), entry.traits().floodHeight()));
        fungal = entry.traits().fungal();
        section = chunk.getSectionsCount() - 1;
        // 洪水自顶向下看遮挡，不使用地面轮廓。两类任务只分配各自的列数据。
        if (phase == MacroTerrain.Phase.AFTER_RUINS) {
            stage = Stage.SECTIONS;
            exposed = new boolean[256]; Arrays.fill(exposed, true);
            lowestWater = new int[256]; Arrays.fill(lowestWater, Integer.MAX_VALUE);
            ground = null; profiles = null;
        } else {
            stage = Stage.PLAN;
            ground = new int[256]; profiles = new MacroShape.Column[256];
            exposed = null; lowestWater = null;
        }
    }
    public static String marker(MacroTerrain.Phase phase) {
        return phase == MacroTerrain.Phase.BEFORE_RUINS ? "macro_before_v1" : "macro_flood_v1";
    }
    public boolean complete() { return stage == Stage.DONE; }
    public boolean dataReady() { return stage == Stage.DATA_READY || stage == Stage.LIGHT || complete(); }
    public Stats stats() {
        return new Stats(visits, edits.changedBlocks(), edits.destroyedEntities(), edits.waterSeeds(), metadataWork, steps, nanos);
    }

    public void stepData() {
        if (dataReady()) return;
        if (!(chunk.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread())
            throw new IllegalStateException("Macro step requires the server thread");
        long started = System.nanoTime(); steps++;
        try {
            switch (stage) {
                case PLAN -> planColumns();
                case SECTIONS -> changeSection();
                case HEIGHTS -> repairColumns();
                case METADATA -> {
                    metadataWork = edits.metadataWork();
                    edits.cleanSchedulesAndPoi(level.getGameTime());
                    if (phase == MacroTerrain.Phase.AFTER_RUINS) seedWater(level.getGameTime());
                    stage = Stage.DATA_READY;
                }
            }
        } finally { nanos += System.nanoTime() - started; }
    }

    public CompletableFuture<Void> submitLighting() {
        if (stage != Stage.DATA_READY) throw new IllegalStateException("Macro data must be ready before lighting");
        lighting = edits.finishLighting();
        stage = Stage.LIGHT;
        return lighting;
    }

    /** Call on chunkExecutor after lighting completes, before publishing/setting complete. */
    public void finish() {
        if (complete()) return;
        if (stage != Stage.LIGHT || !lighting.isDone()) throw new IllegalStateException("Macro lighting is not ready");
        if (!(chunk.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread())
            throw new IllegalStateException("Macro finish requires server thread");
        lighting.join(); // already complete, propagates exception without waiting.
        edits.markLightCorrect();
        state.putBoolean(marker(phase), true); chunk.setUnsaved(true); stage = Stage.DONE;
        Diagnostics.debug("PARALLEL_MACRO_COMMITTED", "chunk", chunk.getPos(), "phase", phase,
            "macro", entry.traits().macro(), "blocks", edits.changedBlocks(), "destroyedBE",
            edits.destroyedEntities(), "waterSeeds", edits.waterSeeds(), "visits", visits);
    }
    private void planColumns() {
        for (int end = Math.min(256, column + 16); column < end; column++) {
            int x = column & 15, z = column >>> 4;
            // FULL chunks already have these maps. No Level.getHeight/getChunk neighbour access.
            ground[column] = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            MacroShape.Column selected = MacroShape.Column.NONE;
            for (var site : sites) {
                var candidate = MacroShape.column(site, chunk.getPos().getMinBlockX() + x, chunk.getPos().getMinBlockZ() + z);
                if (candidate.excavation() > selected.excavation() || candidate.rim() > selected.rim()
                        || candidate.crownTop() > selected.crownTop()) selected = candidate;
            }
            profiles[column] = selected;
        }
        if (column == 256) { column = 0; stage = Stage.SECTIONS; }
    }
    private void changeSection() {
        var data = chunk.getSection(section);
        int bottom = chunk.getSectionYFromSectionIndex(section) * 16;
        data.acquire();
        try {
            for (int y = 15; y >= 0; y--) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                int worldY = bottom + y, c = z * 16 + x;
                BlockState before = data.getBlockState(x, y, z); visits++;
                if (worldY < chunk.getMinBuildHeight() + 5 || before.is(Blocks.BEDROCK)) continue;
                BlockState after = phase == MacroTerrain.Phase.AFTER_RUINS ? flood(c, worldY, before)
                    : material(profiles[c], ground[c], worldY, before, fungal);
                edits.set(x, worldY, z, before, after);
            }
        } finally { data.release(); }
        if (--section < 0) stage = Stage.HEIGHTS;
    }
    private void repairColumns() {
        for (int end = Math.min(256, column + 16); column < end; column++) edits.repairColumn(column);
        if (column == 256) { edits.installHeights(); stage = Stage.METADATA; }
    }
    private BlockState flood(int column, int y, BlockState before) {
        var result = SurfaceFlood.step(before, y, waterHeight, exposed[column]);
        exposed[column] = result.exposedBelow();
        if (result.state() != before && result.state().getFluidState().getType() == Fluids.WATER)
            lowestWater[column] = Math.min(lowestWater[column], y);
        return result.state();
    }
    private void seedWater(long time) {
        for (int c = 0; c < 256; c++) {
            int x = c & 15, z = c >>> 4;
            if (lowestWater[c] == Integer.MAX_VALUE) continue;
            if (x == 0 || z == 0 || x == 15 || z == 15 || (x & 3) == 1 && (z & 3) == 1)
                edits.seedWater(x, lowestWater[c], z, time);
        }
    }
    public static BlockState material(MacroShape.Column profile, int ground, int y, BlockState before, boolean fungal) {
        if (profile.excavation() > 0 && y > ground - profile.excavation()) return Blocks.AIR.defaultBlockState();
        if (profile.rim() > 0 && y > ground && y <= ground + profile.rim()) return Blocks.STONE.defaultBlockState();
        if (profile.crownTop() > 0 && y > ground && y <= ground + profile.crownTop()) {
            if (profile.trunk() && y < ground + profile.crownBottom())
                return (fungal ? Blocks.MUSHROOM_STEM : Blocks.OAK_LOG).defaultBlockState();
            if (y >= ground + profile.crownBottom())
                return fungal ? Blocks.RED_MUSHROOM_BLOCK.defaultBlockState()
                    : Blocks.OAK_LEAVES.defaultBlockState().setValue(BlockStateProperties.PERSISTENT, true);
        }
        return before;
    }
}
