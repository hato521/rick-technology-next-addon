package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.LoginAdmission;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.login.ClientboundGameProfilePacket;
import net.minecraft.network.protocol.login.ClientboundLoginDisconnectPacket;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = ServerLoginPacketListenerImpl.class, remap = false)
public abstract class PreparedLoginMixin implements LoginAdmission {
    @Unique private Runnable rtaddon$success;

    @WrapOperation(method = "m_10055_", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/network/Connection;m_129512_(Lnet/minecraft/network/protocol/Packet;)V"), remap = false)
    private void rtaddon$sendAfterPreparation(Connection connection, Packet<?> packet, Operation<Void> original) {
        if (packet instanceof ClientboundGameProfilePacket) {
            rtaddon$success = () -> original.call(connection, packet);
        } else if (rtaddon$awaitingPlacement() && packet instanceof ClientboundDisconnectPacket disconnect) {
            rtaddon$success = null;
            original.call(connection, new ClientboundLoginDisconnectPacket(disconnect.getReason()));
        } else original.call(connection, packet);
    }

    public boolean rtaddon$awaitingPlacement() { return rtaddon$success != null; }

    public void rtaddon$admit() {
        Runnable send = rtaddon$success;
        rtaddon$success = null;
        if (send != null) send.run();
    }
}
