package cn.zzydd.ricktechnology.addon.parallel.terrain;

import cn.zzydd.ricktechnology.addon.config.MultiverseOptions;
import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog;
import cn.zzydd.ricktechnology.addon.parallel.UniverseTraits;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;

/** ParallelChunkPreparation owns the unpublished chunk until resource edits and native lighting finish. */
public final class MacroTerrain {
    public enum Phase { BEFORE_RUINS, AFTER_RUINS }
    private MacroTerrain() {}

    /** 每个宇宙只有一种大地貌。无任务时返回 null，跳过区块快照、列数组和照明提交。
     * 局部地貌先改地面，洪水必须等小遗迹完成后才读屋顶和高度图。 */
    public static MacroTerrainTask begin(LevelChunk chunk, UniverseCatalog.Entry entry, CompoundTag state, Phase phase) {
        if (!(chunk.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread())
            throw new IllegalStateException("Macro initialization requires the server thread");
        var macro = entry.traits().macro();
        if (macro == UniverseTraits.Macro.NONE || !entry.traits().initialized()) return null;
        var selected = macro == UniverseTraits.Macro.FLOOD ? Phase.AFTER_RUINS : Phase.BEFORE_RUINS;
        if (phase != selected || state.getBoolean("complete") || state.getBoolean(MacroTerrainTask.marker(phase))
                || !level.dimension().location().equals(entry.dimension())) return null;

        // 首次准备在 planner 中固定边界和中心，未命中局部地貌的区块也要保留这一步。
        var sites = planner(level, entry).intersecting(chunk.getPos().x, chunk.getPos().z);
        if (phase == Phase.BEFORE_RUINS && sites.isEmpty()) return null;
        return new MacroTerrainTask(chunk, entry, state, phase, sites);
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
