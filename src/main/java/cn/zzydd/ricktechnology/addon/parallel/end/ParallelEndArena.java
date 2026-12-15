package cn.zzydd.ricktechnology.addon.parallel.end;

import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog.Kind;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.SpikeFeature;
import net.minecraft.world.level.levelgen.feature.configurations.SpikeConfiguration;
import net.minecraft.world.phys.AABB;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Bounded target-only bootstrap. One portal/gateway/pillar step per call; never invokes a kill callback. */
final class ParallelEndArena {
    private ParallelEndArena() {}

    static boolean advance(ServerLevel level, ParallelEndService.Context context) throws IOException {
        if (context.state.contains("ArenaMutationPending") && !context.arenaMutating)
            throw new IOException("Interrupted End arena mutation: inspect/repair before retry; source will not be resampled");
        for (ChunkPos pos : ParallelEndService.arenaChunks()) {
            if (level.getChunkSource().getChunkNow(pos.x, pos.z) == null
                    || !ParallelEndSource.entities(level).areEntitiesLoaded(pos.toLong())) return false;
        }
        var plan = context.prepared.plan();
        var gateways = plan.gatewaysToPlace();
        List<SpikeFeature.EndSpike> spikes = SpikeFeature.getSpikesForLevel(level);
        if (spikes.size() != 10) throw new IOException("Unexpected native End spike layout");
        int step = context.state.getInt("ArenaStep");
        int last = 1 + gateways.size() + spikes.size();
        if (step >= last) return true;
        // Keep one durable intent through ALL steps, including intervening vanilla autosaves.
        // Advancing only local-fight.dat before terrain/entities reach disk would commit lost mutations.
        if (!context.arenaMutating) {
            context.state.putInt("ArenaMutationPending", step);
            ParallelEndService.save(level);
            context.arenaMutating = true;
        }
        if (step == 0) portal(level, context);
        else if (step <= gateways.size()) {
            ((ParallelEndAccess.Fight)(Object)context.fight).rtaddon$endGateway(
                ParallelEndPlan.gatewayPosition(gateways.get(step - 1)));
        } else {
            SpikeFeature.EndSpike spike = spikes.get(step - 1 - gateways.size());
            if (plan.regenerateSpikes()) regenerate(level, spike);
            else if (plan.kind() == Kind.MIRROR) mirrorCrystal(level, context, spike);
        }
        context.state.putInt("ArenaStep", step + 1);
        if (step + 1 != last) return false;
        // One bootstrap-only native flush, not one whole-level save per pillar. All arena terrain and
        // entity sections were admitted above; this does not load or rescan source/target terrain.
        // The normal local-save redirect and metadata tail still see the pending intent during flush.
        if (level.noSave) throw new IOException("Cannot commit End arena while target saving is disabled");
        level.save(null, true, false);
        context.state.remove("ArenaMutationPending");
        ParallelEndService.save(level);
        context.arenaMutating = false;
        return true;
    }

    private static void portal(ServerLevel level, ParallelEndService.Context context) throws IOException {
        var location = context.fight.saveData().exitPortalLocation();
        if (location.isPresent() && (Math.abs((long)location.get().getX()) > 120
                || Math.abs((long)location.get().getZ()) > 120 || level.isOutsideBuildHeight(location.get())))
            throw new IOException("Source return portal outside bounded central arena");
        // EndPodiumFeature's local cleanup would otherwise delete an actually placed source egg above the fountain.
        // Preserve only eggs in the already-loaded local portal footprint, never scan the End for eggs.
        BlockPos base = location.orElseGet(() -> level.getHeightmapPos(
            net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, BlockPos.ZERO).below());
        List<BlockPos> eggs = new ArrayList<>();
        if (context.prepared.kind() == Kind.MIRROR)
            for (BlockPos pos : BlockPos.betweenClosed(base.offset(-4, -1, -4), base.offset(4, 33, 4)))
                if (!level.isOutsideBuildHeight(pos) && level.getBlockState(pos).is(Blocks.DRAGON_EGG)) eggs.add(pos.immutable());
        ((ParallelEndAccess.Fight)(Object)context.fight).rtaddon$endPortal(context.prepared.plan().fight().dragonKilled());
        for (BlockPos egg : eggs) level.setBlock(egg, Blocks.DRAGON_EGG.defaultBlockState(), 2);
    }

    private static void regenerate(ServerLevel level, SpikeFeature.EndSpike spike) throws IOException {
        // Clear target top crystals only. The four consumed ritual crystals were never imported.
        for (EndCrystal crystal : level.getEntitiesOfClass(EndCrystal.class, topBox(spike))) crystal.discard();
        if (!Feature.END_SPIKE.place(new SpikeConfiguration(false, List.of(spike), null), level,
                level.getChunkSource().getGenerator(), RandomSource.create(level.getSeed()),
                new BlockPos(spike.getCenterX(), 45, spike.getCenterZ())))
            throw new IOException("Native End spike regeneration rejected");
    }

    private static void mirrorCrystal(ServerLevel level, ParallelEndService.Context context,
                                      SpikeFeature.EndSpike spike) throws IOException {
        ChunkPos pos = new ChunkPos(new BlockPos(spike.getCenterX(), spike.getHeight() + 1, spike.getCenterZ()));
        CompoundTag snapshot = ParallelEndFiles.read(ParallelEndPreparation.arenaFile(context.prepared.endRoot(), pos));
        ParallelEndSource.terrainFromRecord(snapshot, pos);
        if (!snapshot.getBoolean("Present")) return; // genuinely ungenerated source uses normal new terrain/entities
        // A copied FULL chunk cannot authorize regenerating a removed crystal. Do not repair its pillar.
        for (Tag raw : snapshot.getList("SpecialEntities", Tag.TAG_COMPOUND)) {
            CompoundTag entity = (CompoundTag)raw;
            if (!atPillarTop(entity, spike)) continue;
            if (!level.getEntitiesOfClass(EndCrystal.class, topBox(spike)).isEmpty())
                throw new IOException("Unexpected target crystal before first mirror materialization");
            EndCrystal crystal = new EndCrystal(level, spike.getCenterX() + .5, spike.getHeight() + 1, spike.getCenterZ() + .5);
            crystal.setShowBottom(!entity.contains("ShowBottom") || entity.getBoolean("ShowBottom"));
            crystal.setBeamTarget(null); crystal.setInvulnerable(false);
            if (!level.addFreshEntity(crystal)) throw new IOException("Forge rejected mirrored pillar crystal");
            return; // a pillar position authorizes at most one local crystal
        }
    }

    static boolean atPillarTop(CompoundTag entity, SpikeFeature.EndSpike spike) {
        if (!entity.getString("id").equals("minecraft:end_crystal")) return false;
        ListTag position = entity.getList("Pos", Tag.TAG_DOUBLE);
        return position.size() == 3 && Math.abs(position.getDouble(0) - (spike.getCenterX() + .5)) < .01
            && Math.abs(position.getDouble(1) - (spike.getHeight() + 1)) < .01
            && Math.abs(position.getDouble(2) - (spike.getCenterZ() + .5)) < .01;
    }
    private static AABB topBox(SpikeFeature.EndSpike spike) {
        return new AABB(spike.getCenterX() - 2, spike.getHeight() - 1, spike.getCenterZ() - 2,
            spike.getCenterX() + 3, spike.getHeight() + 5, spike.getCenterZ() + 3);
    }
}
