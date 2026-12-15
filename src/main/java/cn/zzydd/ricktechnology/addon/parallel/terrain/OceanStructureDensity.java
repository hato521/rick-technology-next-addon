package cn.zzydd.ricktechnology.addon.parallel.terrain;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog;
import cn.zzydd.ricktechnology.addon.parallel.UniverseDimension;
import cn.zzydd.ricktechnology.addon.parallel.UniverseTraits;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.QuartPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;

/** True STRUCTURE_STARTS candidate augmentation, not a post-mirror structure copier.
 * Linked: ParallelOceanPlacementMixin. Mount calls attach after the generator state exists;
 * detach before releasing it. Contexts contain immutable generation facts, no live world.
 * Native createStructures still performs biome/terrain/piece/weighted-entry checks and registers
 * actual starts. FULL mirror chunks never execute STRUCTURE_STARTS, so receive no supplementation.
 * The original generator sea level and all non-ocean structure sets are untouched. */
public final class OceanStructureDensity {
    private static final Set<ResourceLocation> SETS = Set.of(
        new ResourceLocation("minecraft", "ocean_monuments"), new ResourceLocation("minecraft", "shipwrecks"));
    private record Context(BiomeSource biomes, int seaLevel, double multiplier, Map<StructurePlacement, Integer> placements) {}
    private static final Map<ChunkGeneratorStructureState, Context> CONTEXTS =
        Collections.synchronizedMap(new IdentityHashMap<>());
    private OceanStructureDensity() {}

    public static void attach(ServerLevel level, UniverseCatalog.Entry entry) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("Ocean context requires server thread");
        detach(level);
        if (UniverseDimension.of(level) != UniverseDimension.OVERWORLD
                || !level.dimension().location().equals(entry.dimension())
                || !entry.traits().initialized() || entry.traits().macro() != UniverseTraits.Macro.FLOOD) return;
        double multiplier = entry.traits().generation().oceanStructureMultiplier();
        if (multiplier <= 1) return;
        var generator = level.getChunkSource().getGenerator();
        var state = level.getChunkSource().getGeneratorState();
        var placements = new IdentityHashMap<StructurePlacement, Integer>();
        for (var holder : state.possibleStructureSets()) {
            var key = holder.unwrapKey().orElse(null);
            if (key != null && SETS.contains(key.location()) && holder.value().placement() instanceof RandomSpreadStructurePlacement)
                placements.put(holder.value().placement(), key.location().hashCode());
        }
        CONTEXTS.put(state, new Context(generator.getBiomeSource(), generator.getSeaLevel(), multiplier,
            Collections.unmodifiableMap(placements)));
        Diagnostics.debug("PARALLEL_OCEAN_DENSITY_ATTACHED", "dimension", level.dimension().location(),
            "sets", placements.size(), "multiplier", multiplier);
    }
    public static void detach(ServerLevel level) {
        CONTEXTS.remove(level.getChunkSource().getGeneratorState());
    }

    /** Called by native placement on a generation worker; samples immutable noise biomes only.
     * It never accesses ServerLevel, a chunk, a registry mutation or a ticket. */
    public static boolean additional(StructurePlacement placement, ChunkGeneratorStructureState state, int x, int z) {
        Context context = CONTEXTS.get(state);
        if (context == null || !(placement instanceof RandomSpreadStructurePlacement spread)) return false;
        Integer salt = context.placements().get(placement);
        if (salt == null) return false;
        ChunkPos normal = spread.getPotentialStructureChunk(state.getLevelSeed(), x, z);
        if (!additionalCandidate(state.getLevelSeed() ^ salt, spread.spacing(), spread.separation(),
                normal.x, normal.z, x, z, context.multiplier())) return false;
        return context.biomes().getNoiseBiome(QuartPos.fromSection(x) + 2,
            QuartPos.fromBlock(context.seaLevel()), QuartPos.fromSection(z) + 2,
            state.randomState().sampler()).is(BiomeTags.IS_OCEAN);
    }

    /** Adds M-1 distinct opportunities per placement region in expectation; at M=1.25 this is
     * exactly one extra with 25% probability. Never duplicates the ordinary candidate.
     * Shape/frequency/exclusion acceptance remains native (the Mixin performs those gates). */
    public static boolean additionalCandidate(long seed, int spacing, int separation, int normalX, int normalZ,
            int x, int z, double multiplier) {
        if (spacing < 1 || separation < 0 || separation >= spacing || !Double.isFinite(multiplier)
                || multiplier <= 1 || multiplier > 4) return false;
        int width = spacing - separation, slots = width * width;
        if (slots < 2) return false;
        int rx = Math.floorDiv(x, spacing), rz = Math.floorDiv(z, spacing);
        if (Math.floorDiv(normalX, spacing) != rx || Math.floorDiv(normalZ, spacing) != rz) return false;
        int ox = Math.floorMod(x, spacing), oz = Math.floorMod(z, spacing);
        if (ox >= width || oz >= width) return false;
        int base = Math.floorMod(normalZ, spacing) * width + Math.floorMod(normalX, spacing);
        int current = oz * width + ox;
        if (current == base) return false;
        long salt = MacroPlanner.mix(seed ^ MacroPlanner.mix(rx + 0x0CEA01L) ^ MacroPlanner.mix(rz + 0x0CEA02L));
        double extra = multiplier - 1;
        int count = Math.min(slots - 1, (int)extra + (MacroPlanner.unit(salt) < extra - (int)extra ? 1 : 0));
        int start = MacroPlanner.bounded(salt ^ 0x50A1L, slots - 1);
        for (int i = 0; i < count; i++)
            if ((base + 1 + (start + i) % (slots - 1)) % slots == current) return true;
        return false;
    }
}
