package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.UniverseTransitions;
import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.common.util.ITeleporter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Native transfers own movement. This observes their committed world change once. */
@Mixin(value=ServerPlayer.class,remap=false)
public abstract class ParallelPlayerTransitionMixin {
    @Inject(method="m_7380_",at=@At("RETURN"),remap=false)
    private void rtaddon$citySave(net.minecraft.nbt.CompoundTag tag, CallbackInfo callback) {
        cn.zzydd.ricktechnology.addon.citadel.CitadelPlayerLocation.save((ServerPlayer)(Object)this, tag);
    }
    @Inject(method="m_9158_",at=@At("RETURN"),remap=false)
    private void rtaddon$respawnReference(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,
            net.minecraft.core.BlockPos pos,float angle,boolean forced,boolean notify,CallbackInfo ci) {
        ServerPlayer player=(ServerPlayer)(Object)this;
        // Player.load and the replacement player's respawn setup call this before registration.
        // Neither path establishes an online residence until placement actually succeeds.
        if(player.server.getPlayerList().getPlayer(player.getUUID())==player)
            cn.zzydd.ricktechnology.addon.parallel.UniverseRuntime.get(player.server).playerChanged(player,true);
    }
    @WrapMethod(method="changeDimension(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraftforge/common/util/ITeleporter;)Lnet/minecraft/world/entity/Entity;",remap=false)
    private Entity rtaddon$dimension(ServerLevel target, ITeleporter teleporter, Operation<Entity> original) {
        ServerPlayer player=(ServerPlayer)(Object)this;
        if (!CitadelAccess.admits(player, target.dimension())) return null;
        var attempt=UniverseTransitions.before(player,target); Entity arrived=null;
        try { arrived=original.call(target,teleporter); return arrived; }
        finally { UniverseTransitions.after(player,arrived instanceof ServerPlayer result?result:player,attempt); }
    }
    @WrapMethod(method="m_8999_",remap=false)
    private void rtaddon$teleport(ServerLevel target,double x,double y,double z,float yaw,float pitch,Operation<Void> original) {
        ServerPlayer player=(ServerPlayer)(Object)this;
        if (!CitadelAccess.admits(player, target.dimension())) return;
        var bounded=CitadelAccess.bound(target.dimension(),x,y,z);
        var attempt=UniverseTransitions.before(player,target);
        try { original.call(target,bounded.x,bounded.y,bounded.z,yaw,pitch); }
        finally { UniverseTransitions.after(player,player,attempt); }
    }
}
