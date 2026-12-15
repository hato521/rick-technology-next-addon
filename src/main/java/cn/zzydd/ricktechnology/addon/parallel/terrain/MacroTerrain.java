package cn.zzydd.ricktechnology.addon.parallel.terrain;

import cn.zzydd.ricktechnology.addon.config.MultiverseOptions;
import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog;
import cn.zzydd.ricktechnology.addon.parallel.UniverseDimension;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;

/** Integration facade for MirrorChunkPipeline / ParallelChunkRules.
 * BEFORE_RUINS -> existing small themes/resource policy -> AFTER_RUINS -> complete/publication.
 * The pipeline owns job scheduling, failure disposal and the final complete/materialized marker.
 * Never save/publish an unfinished job, nor call these APIs on a source or already published chunk.
 * A step is bounded; do not spin on step() or join an unfinished lighting future on the game thread. */
public final class MacroTerrain {
    public enum Phase { BEFORE_RUINS, AFTER_RUINS }
    private MacroTerrain() {}
    /** Stable ChunkRules entrypoint. Terrain data is ready when this returns; no light is submitted
     * yet, so existing small ruins can safely inspect final ground and write their own blocks. */
    public static MacroTerrainTask beforeSmallRuins(LevelChunk chunk, UniverseCatalog.Entry entry, CompoundTag state) {
        var task = begin(chunk, entry, state, Phase.BEFORE_RUINS);
        task.finishData(); return task;
    }
    /** Call after existing small ruins, BEFORE state.complete. Flood data is committed synchronously.
     * Return ready() into the ChunkMap FULL-conversion future using its chunkExecutor; NEVER join
     * it inside LevelChunk.runPostLoad. Then call Commit.finish() on that executor before publication.
     * The synchronous data variant is bounded per chunk but is deliberately not called cross-tick. */
    public static Commit afterSmallRuins(LevelChunk chunk, UniverseCatalog.Entry entry, CompoundTag state, MacroTerrainTask before) {
        var after = begin(chunk, entry, state, Phase.AFTER_RUINS);
        after.finishData();
        return commit(before, after);
    }
    /** Async FULL-conversion seam: both tasks must already be dataReady(). No extra scans. */
    public static Commit commit(MacroTerrainTask before, MacroTerrainTask after) {
        if (after == null) throw new IllegalArgumentException("Missing AFTER_RUINS task");
        return new Commit(before, after, after.submitCombinedLighting(before));
    }
    public record Commit(MacroTerrainTask before, MacroTerrainTask after, java.util.concurrent.CompletableFuture<Void> ready) {
        public void finish() {
            if (!ready.isDone()) throw new IllegalStateException("Macro publication before lighting");
            ready.join(); // completed-only
            if (before != null) before.finish();
            after.finish();
        }
    }

    public static MacroTerrainTask begin(LevelChunk chunk, UniverseCatalog.Entry entry, CompoundTag state, Phase phase) {
        if (!(chunk.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread())
            throw new IllegalStateException("Macro initialization requires the server thread");
        if (!level.dimension().location().equals(entry.dimension(UniverseDimension.OVERWORLD))
                || !entry.traits().initialized() || state.getBoolean("complete"))
            return MacroTerrainTask.skipped(chunk, state, phase);
        var kind = MacroPlanner.Kind.valueOf(entry.traits().macro().name());
        boolean selected = phase == Phase.AFTER_RUINS ? kind == MacroPlanner.Kind.FLOOD
            : kind != MacroPlanner.Kind.NONE && kind != MacroPlanner.Kind.FLOOD;
        if (!selected || state.getBoolean(MacroTerrainTask.marker(phase)))
            return MacroTerrainTask.skipped(chunk, state, phase);
        return new MacroTerrainTask(chunk, entry, state, phase, planner(level, entry));
    }

    /** No terrain reads. Saved center and radius fix fallback location when an administrator later moves
     * the ordinary border. Only the first preparation establishes this tiny generation record. */
    public static MacroPlanner planner(ServerLevel level, UniverseCatalog.Entry entry) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("Server thread required");
        PlanState saved = level.getDataStorage().computeIfAbsent(PlanState::load,
            () -> new PlanState(level.getWorldBorder().getSize() * .5, (int)level.getWorldBorder().getCenterX(),
                (int)level.getWorldBorder().getCenterZ()), "rick_addon_macro_plan");
        long seed = entry.seed() ^ entry.id().getMostSignificantBits() ^ entry.id().getLeastSignificantBits();
        return new MacroPlanner(seed, MacroPlanner.Kind.valueOf(entry.traits().macro().name()),
            parameters(entry.traits().generation()), saved.radius, saved.centerX, saved.centerZ);
    }
    public static MacroParameters parameters(MultiverseOptions o) {
        return new MacroParameters(o.macroRegionSize(), o.localMacroChance(),
            range(o.craterDiameterMin(), o.craterDiameterMax()), range(o.craterDepthMin(), o.craterDepthMax()),
            range(o.riftLengthMin(), o.riftLengthMax()), range(o.riftWidthMin(), o.riftWidthMax()),
            range(o.riftDepthMin(), o.riftDepthMax()), range(o.canopyDiameterMin(), o.canopyDiameterMax()),
            range(o.canopyHeightMin(), o.canopyHeightMax()), range(o.cutDiameterMin(), o.cutDiameterMax()),
            range(o.cutDepthMin(), o.cutDepthMax()), range(o.collapseDiameterMin(), o.collapseDiameterMax()),
            range(o.collapseDepthMin(), o.collapseDepthMax()));
    }
    private static MacroParameters.Range range(int low, int high) { return new MacroParameters.Range(low, high); }

    private static final class PlanState extends SavedData {
        final double radius;
        final int centerX, centerZ;
        PlanState(double radius, int centerX, int centerZ) {
            this.radius = Math.max(1, Math.min(29_999_984, radius));
            this.centerX = centerX;
            this.centerZ = centerZ;
            setDirty();
        }
        static PlanState load(CompoundTag tag) {
            if (tag.getInt("version") != MacroPlanner.VERSION || !Double.isFinite(tag.getDouble("radius"))
                    || tag.getDouble("radius") < 1) throw new IllegalStateException("Invalid saved macro plan");
            return new PlanState(tag.getDouble("radius"), tag.getInt("centerX"), tag.getInt("centerZ"));
        }
        @Override public CompoundTag save(CompoundTag tag) {
            tag.putInt("version", MacroPlanner.VERSION); tag.putDouble("radius", radius);
            tag.putInt("centerX", centerX); tag.putInt("centerZ", centerZ);
            return tag;
        }
    }
}
