package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import cn.zzydd.ricktechnology.addon.citadel.recovery.CitadelRecovery;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = LevelChunk.class, remap = false)
public abstract class CitadelChunkMutationMixin {
    @Inject(method = "m_6978_", at = @At("RETURN"), remap = false)
    private void rtaddon$trackCityMutation(BlockPos position, BlockState state, boolean moving,
                                          CallbackInfoReturnable<BlockState> callback) {
        BlockState before = callback.getReturnValue();
        LevelChunk chunk = (LevelChunk) (Object) this;
        if (before != null && chunk.getLevel() instanceof ServerLevel city && CitadelAccess.isCitadel(city.dimension())) {
            CitadelRecovery.blockChanged(city, position, before, chunk.getBlockState(position));
        }
    }
}
