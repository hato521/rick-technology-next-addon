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

/** One unpublished chunk, no world-sized volume or per-BlockPos change map.
 * step(units) performs at most units work slices: 16 planning/height columns or one 4096-cell
 * section. Schedule/POI cleanup is one native chunk-local metadata slice (cost exposed in stats).
 * Native mod BE callbacks and lighting cannot be preempted; these are operation budgets, NOT a
 * promise of a fixed millisecond/TPS cost. Pipeline may enqueue stepData(1) on chunkExecutor;
 * this allows native managedBlock pumping, and deliberately does not promise one slice per tick.
 * Both phase markers remain in the same NBT as their contents. Only the owner sets complete. */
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
    private final int[] ground = new int[256], lowestWater = new int[256];
    private final MacroShape.Column[] profiles = new MacroShape.Column[256];
    private final boolean[] exposed = new boolean[256];
    private final int waterHeight;
    private final boolean fungal;
    private Stage stage;
    private int column, section, metadataWork, steps;
    private long visits, nanos;
    private CompletableFuture<Void> lighting = CompletableFuture.completedFuture(null);

    MacroTerrainTask(LevelChunk chunk, UniverseCatalog.Entry entry, CompoundTag state, MacroTerrain.Phase phase, MacroPlanner planner) {
        this.chunk = chunk; this.entry = entry; this.state = state; this.phase = phase;
        edits = new MacroSectionEdit(chunk);
        sites = planner.intersecting(chunk.getPos().x, chunk.getPos().z);
        waterHeight = Math.max(chunk.getMinBuildHeight() + 1, Math.min(chunk.getMaxBuildHeight(), entry.traits().floodHeight()));
        fungal = entry.traits().fungal(); stage = Stage.PLAN;
        section = chunk.getSectionsCount() - 1;
        Arrays.fill(exposed, true); Arrays.fill(lowestWater, Integer.MAX_VALUE);
        if (phase == MacroTerrain.Phase.BEFORE_RUINS && sites.isEmpty()) stage = Stage.DONE;
    }
    private MacroTerrainTask(LevelChunk chunk, CompoundTag state, MacroTerrain.Phase phase) {
        this.chunk = chunk; this.state = state; this.phase = phase; entry = null; edits = null;
        sites = List.of(); waterHeight = 0; fungal = false; stage = Stage.DONE;
    }
    static MacroTerrainTask skipped(LevelChunk chunk, CompoundTag state, MacroTerrain.Phase phase) {
        return new MacroTerrainTask(chunk, state, phase);
    }
    public static String marker(MacroTerrain.Phase phase) {
        return phase == MacroTerrain.Phase.BEFORE_RUINS ? "macro_before_v1" : "macro_flood_v1";
    }
    public boolean complete() { return stage == Stage.DONE; }
    public boolean dataReady() { return stage == Stage.DATA_READY || stage == Stage.LIGHT || complete(); }
    public boolean awaitingLight() { return stage == Stage.LIGHT && !lighting.isDone(); }
    public CompletableFuture<Void> lighting() { return lighting; }
    public Stats stats() {
        return new Stats(visits, edits == null ? 0 : edits.changedBlocks(), edits == null ? 0 : edits.destroyedEntities(),
            edits == null ? 0 : edits.waterSeeds(), metadataWork, steps, nanos);
    }
    /** Synchronous, one-chunk variant for the existing runPostLoad callback. This is NOT
     * cross-tick work: it finishes a fixed 16+sectionCount+16+1 slices without waiting on I/O.
     * The caller may place small ruins after this, then submit lighting only after all writers. */
    public void finishData() {
        int bound = chunk.getSectionsCount() + 34;
        for (int i = 0; i < bound && !dataReady(); i++) stepData(1);
        if (!dataReady()) throw new IllegalStateException("Macro chunk data budget exceeded");
    }
    public boolean stepData(int workUnits) { return advance(workUnits, false); }
    public boolean step(int workUnits) { return advance(workUnits, true); }

    private boolean advance(int workUnits, boolean startLight) {
        if (workUnits < 1 || workUnits > 64) throw new IllegalArgumentException("Macro work units must be 1..64");
        if (complete()) return true;
        if (!(chunk.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread())
            throw new IllegalStateException("Macro step requires the server thread");
        long started = System.nanoTime(); steps++;
        try {
            for (int unit = 0; unit < workUnits && !complete(); unit++) {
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
                    case DATA_READY -> {
                        if (!startLight) return false;
                        lighting = edits.finishLighting(); stage = Stage.LIGHT;
                    }
                    case LIGHT -> {
                        if (!lighting.isDone()) return false;
                        finish();
                    }
                    case DONE -> {}
                }
            }
            return complete();
        } finally { nanos += System.nanoTime() - started; }
    }
    CompletableFuture<Void> submitCombinedLighting(MacroTerrainTask earlier) {
        if (!dataReady() || earlier != null && !earlier.dataReady()) throw new IllegalStateException("Unfinished macro data");
        var earlierBits = earlier == null || earlier.edits == null ? new java.util.BitSet() : earlier.edits.changedPositions();
        lighting = edits == null ? earlier == null || earlier.edits == null ? CompletableFuture.completedFuture(null)
            : earlier.edits.finishLighting() : edits.finishLighting(earlierBits);
        if (stage != Stage.DONE) stage = Stage.LIGHT;
        if (earlier != null) { earlier.lighting = lighting; if (!earlier.complete()) earlier.stage = Stage.LIGHT; }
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
                if (after != before && after.getFluidState().getType() == Fluids.WATER)
                    lowestWater[c] = Math.min(lowestWater[c], worldY);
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
