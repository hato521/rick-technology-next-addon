package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.ParallelRecovery;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;

/** Player.doTick wraps failures in ReportedException. Match the original addon cause only. */
@Mixin(value=ServerPlayer.class,remap=false)
public abstract class ParallelPlayerTickMixin {
    @WrapMethod(method="m_9240_",remap=false)
    private void rtaddon$tick(Operation<Void> original) {
        var player=(ServerPlayer)(Object)this;var level=player.serverLevel();
        if(!ParallelRecovery.recovering(level)) {
            try{original.call();}
            catch(RuntimeException failure){if(!ParallelRecovery.handles(level,failure))throw failure;}
        }
        ParallelRecovery.returnPlayer(player);
    }
}
