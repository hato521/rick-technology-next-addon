package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.terrain.OceanStructureDensity;
import java.util.Optional;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Only contexts explicitly attached by OceanStructureDensity can add a candidate.
 * Vanilla probability and exclusion restrictions are applied at the new candidate's coordinates,
 * not at the original candidate and not bypassed through tryGenerateStructure. */
@Mixin(value = StructurePlacement.class, remap = false)
public abstract class ParallelOceanPlacementMixin {
    @Shadow(remap = false) protected abstract StructurePlacement.FrequencyReductionMethod m_227073_();
    @Shadow(remap = false) protected abstract float m_227074_();
    @Shadow(remap = false) protected abstract int m_227075_();
    @Shadow(remap = false) protected abstract Optional<StructurePlacement.ExclusionZone> m_227076_();

    @Inject(method = "m_255071_", at = @At("RETURN"), cancellable = true, remap = false)
    private void rtaddon$oceanCandidate(ChunkGeneratorStructureState state, int x, int z, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() || !OceanStructureDensity.additional((StructurePlacement)(Object)this, state, x, z)) return;
        if (m_227074_() < 1 && !m_227073_().shouldGenerate(state.getLevelSeed(), m_227075_(), x, z, m_227074_())) return;
        var exclusion = m_227076_();
        if (exclusion.isPresent() && state.hasStructureChunkInRange(exclusion.get().otherSet(), x, z, exclusion.get().chunkCount())) return;
        cir.setReturnValue(true);
    }
}
