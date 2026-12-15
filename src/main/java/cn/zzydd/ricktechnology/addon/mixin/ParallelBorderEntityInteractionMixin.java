package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.UniverseBorders;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.border.WorldBorder;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;

/** Linked: UniverseBorders. Native reach, Forge events and all other entity checks remain downstream. */
@Mixin(value=ServerGamePacketListenerImpl.class, remap=false)
public abstract class ParallelBorderEntityInteractionMixin {
    @Shadow public ServerPlayer f_9743_;
    @WrapOperation(method="m_6946_", at=@At(value="INVOKE",
        target="Lnet/minecraft/world/level/border/WorldBorder;m_61937_(Lnet/minecraft/core/BlockPos;)Z"), remap=false)
    private boolean rtaddon$personalEntityInteraction(WorldBorder border, BlockPos pos, Operation<Boolean> original) {
        return original.call(border, pos) || UniverseBorders.exempt(f_9743_);
    }
}
