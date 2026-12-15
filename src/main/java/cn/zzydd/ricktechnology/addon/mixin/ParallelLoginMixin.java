package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.UniverseLogin;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Pause only the new-player placement; server ticks and existing players continue while a world mounts. */
@Mixin(value=PlayerList.class,remap=false)
public abstract class ParallelLoginMixin {
    @Inject(method="m_11286_",at=@At(value="INVOKE",target="Lnet/minecraft/server/players/PlayerList;m_6765_(Lnet/minecraft/server/level/ServerPlayer;)V"),remap=false)
    private void rtaddon$logoutPosition(ServerPlayer player,CallbackInfo ci) {
        cn.zzydd.ricktechnology.addon.parallel.UniverseTransitions.beforeLogoutSave(player);
    }
    @WrapMethod(method="m_11261_",remap=false)
    private void rtaddon$beforeLogin(Connection connection,ServerPlayer player,Operation<Void> original) {
        PlayerList list=(PlayerList)(Object)this;
        UniverseLogin.place(connection,player,()->list.load(player),()->original.call(connection,player));
    }
    @WrapOperation(method="m_11261_",at=@At(value="INVOKE",target="Lnet/minecraft/server/players/PlayerList;m_11224_(Lnet/minecraft/server/level/ServerPlayer;)Lnet/minecraft/nbt/CompoundTag;"),remap=false)
    private CompoundTag rtaddon$loaded(PlayerList list,ServerPlayer player,Operation<CompoundTag> original) {
        return UniverseLogin.loaded(player,()->original.call(list,player));
    }
}
