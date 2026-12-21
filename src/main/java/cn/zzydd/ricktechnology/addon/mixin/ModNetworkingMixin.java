package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu;
import cn.zzydd.mcmod.rick_technology.network.FirePortalPayload;
import cn.zzydd.mcmod.rick_technology.network.RandomPortalTargetRequestPayload;
import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import cn.zzydd.ricktechnology.addon.compat.CooldownAccess;
import cn.zzydd.ricktechnology.addon.parallel.UniverseTravel;
import cn.zzydd.ricktechnology.addon.server.EmergencyService;
import cn.zzydd.ricktechnology.addon.server.HeightFeedback;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradePower;
import cn.zzydd.ricktechnology.addon.weapon.WeaponService;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemCooldowns;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 本体 ModNetworking 的武器、选址和紧急例外。发射结果由 FailureFeedback 直接订阅 PortalFire.Result。 */
@Mixin(targets="cn.zzydd.mcmod.rick_technology.network.ModNetworking",remap=false)
public abstract class ModNetworkingMixin {
    @WrapMethod(method="fire(Lcn/zzydd/mcmod/rick_technology/network/FirePortalPayload;Lnet/minecraft/server/level/ServerPlayer;)V",remap=false)
    private static void rtaddon$fireScope(FirePortalPayload payload, ServerPlayer player, Operation<Void> original) {
        if (player==null) { original.call(payload,player);return; }
        var stack=player.getItemInHand(payload.hand());
        if (WeaponService.blocksPortal(stack) || WeaponService.blocksPortalCooldown(player,stack)) return;
        HeightFeedback.newShot(player);
        // Only the weapon gate and this call's price snapshot require a native-method boundary.
        try (var ignored=UpgradePower.enterCostPolicy()) { original.call(payload,player); }
    }

    // 紧急开门可以绕过爆破覆盖层，其余冷却照常交给本体判定。
    @WrapOperation(method="fire",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/ItemCooldowns;m_41519_(Lnet/minecraft/world/item/Item;)Z"),remap=false)
    private static boolean rtaddon$refreshGuard(ItemCooldowns cooldowns,Item item,Operation<Boolean> original,
            FirePortalPayload payload,ServerPlayer player) {
        boolean blocked=original.call(cooldowns,item);
        return blocked && !(EmergencyService.isActive(player.getItemInHand(payload.hand()))
            && ((CooldownAccess)cooldowns).rtaddon$isBlast(item));
    }

    @WrapOperation(method="opened",at=@At(value="INVOKE",
        target="Lnet/minecraft/world/item/ItemCooldowns;m_41524_(Lnet/minecraft/world/item/Item;I)V"),remap=false)
    private static void rtaddon$weaponPortalCooldown(ItemCooldowns cooldowns,Item item,int ticks,Operation<Void> original,
            ServerPlayer player,ItemStack gun){
        int effective=WeaponService.nativePortalCooldown(player,gun,ticks);
        original.call(cooldowns,item,effective);
        if(effective>ticks)((CooldownAccess)cooldowns).rtaddon$markBlast(item);
    }

    // Target validation for both the panel and HUD is now observed in NativePortalEvents.selecting.
    @Inject(method="requestRandomTarget",at=@At("HEAD"),cancellable=true,remap=false)
    private static void rtaddon$parallelRandomTarget(RandomPortalTargetRequestPayload payload,ServerPlayer player,CallbackInfo ci) {
        if(player==null||!(player.containerMenu instanceof PortalGunMenu menu)
                ||menu.hand()!=payload.hand())return;
        if(CitadelAccess.isCitadel(payload.dimension())&&!CitadelAccess.checkPortal(player,CitadelAccess.KEY)){ci.cancel();return;}
        if(!UniverseTravel.select(player,player.getItemInHand(payload.hand()),payload.dimension()))ci.cancel();
    }
}
