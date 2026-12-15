package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.ParallelMovement;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only owned universes: correct movement before vanilla synchronously reads an unavailable chunk. */
@Mixin(value = ServerGamePacketListenerImpl.class, remap = false)
public abstract class ParallelMovementMixin {
    @Shadow public ServerPlayer f_9743_;

    @Inject(method = "m_7185_", at = @At(value = "INVOKE_ASSIGN",
        target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;m_143609_(D)D", ordinal = 1),
        cancellable = true, remap = false)
    private void rtaddon$readyPlayer(ServerboundMovePlayerPacket packet, CallbackInfo ci,
            @Local(ordinal = 0) double x, @Local(ordinal = 1) double y, @Local(ordinal = 2) double z) {
        if (f_9743_.isPassenger() || ParallelMovement.ready(f_9743_, x, y, z)) return;
        f_9743_.connection.teleport(f_9743_.getX(), f_9743_.getY(), f_9743_.getZ(),
            f_9743_.getYRot(), f_9743_.getXRot());
        ci.cancel();
    }

    @Inject(method = "m_5659_", at = @At(value = "INVOKE_ASSIGN",
        target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;m_143609_(D)D", ordinal = 1),
        cancellable = true, remap = false)
    private void rtaddon$readyVehicle(ServerboundMoveVehiclePacket packet, CallbackInfo ci,
            @Local Entity vehicle, @Local(ordinal = 3) double x,
            @Local(ordinal = 4) double y, @Local(ordinal = 5) double z) {
        if (ParallelMovement.ready(vehicle, x, y, z)) return;
        f_9743_.connection.send(new ClientboundMoveVehiclePacket(vehicle));
        ci.cancel();
    }
}
