package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.UniverseBorders;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Linked: UniverseBorders. Vanilla sends the overworld border even for a dynamic destination. */
@Mixin(value=PlayerList.class, remap=false)
public abstract class ParallelBorderSyncMixin {
    @Inject(method="m_11229_", at=@At("RETURN"), remap=false)
    private void rtaddon$destinationBorder(ServerPlayer player, ServerLevel level, CallbackInfo ci) {
        UniverseBorders.sync(player, level);
    }
    @WrapOperation(method="m_11268_(Lnet/minecraft/network/protocol/Packet;)V", at=@At(value="INVOKE",
        target="Lnet/minecraft/server/network/ServerGamePacketListenerImpl;m_9829_(Lnet/minecraft/network/protocol/Packet;)V"), remap=false)
    private void rtaddon$borderBroadcast(ServerGamePacketListenerImpl connection, Packet<?> packet, Operation<Void> original) {
        original.call(connection, UniverseBorders.broadcast(connection.player, packet));
    }
}
