package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.UniverseBorders;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Linked: UniverseBorders. Preserve vanilla spawn protection; avoid BTC's redirect at the border call. */
@Mixin(value=ServerLevel.class, remap=false)
public abstract class ParallelBorderInteractionMixin {
    @Inject(method="m_7966_", at=@At("HEAD"), cancellable=true, remap=false)
    private void rtaddon$personalInteraction(Player player, BlockPos pos, CallbackInfoReturnable<Boolean> result) {
        ServerLevel level = (ServerLevel)(Object)this;
        if (player.level() == level && UniverseBorders.exempt(player))
            result.setReturnValue(!level.getServer().isUnderSpawnProtection(level, pos, player));
    }
}
