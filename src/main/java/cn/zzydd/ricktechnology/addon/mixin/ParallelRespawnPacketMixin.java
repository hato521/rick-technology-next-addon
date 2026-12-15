package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.UniverseRespawns;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ServerGamePacketListenerImpl.class, remap = false)
public abstract class ParallelRespawnPacketMixin {
    @Inject(method = "m_6272_", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerPlayer;m_9243_()V"), cancellable = true, remap = false)
    private void rtaddon$awaitRespawn(ServerboundClientCommandPacket packet, CallbackInfo ci) {
        if (UniverseRespawns.deferCommand(((ServerGamePacketListenerImpl) (Object) this).player, packet)) ci.cancel();
    }
}
