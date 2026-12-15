/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 注入注册见 src/main/resources/rick_technology_addon.mixins.json；方法名、描述符与位置见本类注解。
 * 本类直接引用：
 * {@code emergency/EmergencyHeat.java}、{@code server/EmergencyService.java}
 * {@code server/FailureFeedback.java}、{@code server/HeightFeedback.java}
 * {@code upgrade/ModuleOverload.java}、{@code server/SelectionService.java}
 * {@code server/ServerRuntime.java}、{@code upgrade/UpgradePower.java}
 * {@code parallel/UniverseTravel.java}：平行地址确认/随机坐标/实际开门共享模块与枪等级准入。
 * {@code compat/CooldownAccess.java}（BTC冷却拒绝不可当作普通白色刷新去抖）
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.network.FirePortalPayload;
import cn.zzydd.mcmod.rick_technology.network.RandomPortalTargetRequestPayload;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import cn.zzydd.ricktechnology.addon.server.SelectionService;
import cn.zzydd.ricktechnology.addon.server.EmergencyService;
import cn.zzydd.ricktechnology.addon.server.ServerRuntime;
import cn.zzydd.ricktechnology.addon.server.FailureFeedback;
import cn.zzydd.ricktechnology.addon.emergency.EmergencyHeat;
import cn.zzydd.ricktechnology.addon.compat.CooldownAccess;
import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import cn.zzydd.ricktechnology.addon.weapon.PortalWeaponService;
import cn.zzydd.mcmod.rick_technology.network.ClosePortalPayload;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemCooldowns;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.function.Consumer;

/** Remaining local hooks attach shot input, debounce, feedback and cooldown handling to the matching 1.0.2 packet handlers. */
@Mixin(targets="cn.zzydd.mcmod.rick_technology.network.ModNetworking",remap=false)
public abstract class ModNetworkingMixin {
    @WrapOperation(method={"fire","asyncFireResult"},at=@At(value="INVOKE",
        target="Lnet/minecraft/server/level/ServerPlayer;m_5661_(Lnet/minecraft/network/chat/Component;Z)V"),remap=false)
    private static void rtaddon$creationFailureMessage(ServerPlayer player,Component message,boolean actionbar,Operation<Void> original) {
        if (!FailureFeedback.suppressNativeFailure(player,message,actionbar) && !SelectionService.suppressNativeFailure(player,message,actionbar)) original.call(player,message,actionbar);
    }
    @WrapMethod(method="fire(Lcn/zzydd/mcmod/rick_technology/network/FirePortalPayload;Lnet/minecraft/server/level/ServerPlayer;)V",remap=false)
    private static void rtaddon$fireScope(FirePortalPayload payload, ServerPlayer player, Operation<Void> original) {
        if (player==null) { original.call(payload,player);return; }
        // 【本体】杀伤枪仅放行 EmergencyService 的受控紧急作用域。
        if(cn.zzydd.ricktechnology.addon.weapon.WeaponService.blocksPortal(player.getItemInHand(payload.hand()))
            ||cn.zzydd.ricktechnology.addon.weapon.WeaponService.blocksPortalCooldown(player,player.getItemInHand(payload.hand())))return;
        cn.zzydd.ricktechnology.addon.server.HeightFeedback.newShot(player);
        // 【本体】先消费本次名单/Ping意图，再拒绝过热；失败音效涵盖无提示的早退。
        cn.zzydd.ricktechnology.addon.upgrade.UpgradePower.withCostPolicy(() ->
            FailureFeedback.fire(player,player.getItemInHand(payload.hand()),() ->
                ServerRuntime.get(player.server).selections.fire(payload,player,() -> {
                    if(!EmergencyHeat.rejectFire(player,player.getItemInHand(payload.hand())))original.call(payload,player);
                })));
    }

    // 【本体】与 FailureFeedback.nativeGuard 联动，正常刷新与准备中
    // 的重复按键不算新发射失败；BTC专属禁用仍保留拒绝音，原判定与返回值完全保留。
    @WrapOperation(method="fire",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/ItemCooldowns;m_41519_(Lnet/minecraft/world/item/Item;)Z"),remap=false)
    private static boolean rtaddon$refreshGuard(ItemCooldowns cooldowns,Item item,Operation<Boolean> original,
            FirePortalPayload payload,ServerPlayer player) {
        boolean blocked=original.call(cooldowns,item);
        // User-authorized escape exception: the blast overlay never blocks an emergency portal.
        if(blocked&&EmergencyService.isActive(player.getItemInHand(payload.hand()))&&((CooldownAccess)cooldowns).rtaddon$isBlast(item))return false;
        if(blocked&&!((CooldownAccess)cooldowns).rtaddon$isBtc(item))FailureFeedback.nativeGuard(true,"native_cooldown");
        return blocked;
    }
    @WrapOperation(method="fire",at=@At(value="INVOKE",target="Lcn/zzydd/mcmod/rick_technology/portal/PortalPairService;isPreparing(Lnet/minecraft/server/level/ServerPlayer;)Z"),remap=false)
    private static boolean rtaddon$preparingGuard(ServerPlayer player,Operation<Boolean> original) {
        return FailureFeedback.nativeGuard(original.call(player),"native_preparing");
    }
    @WrapOperation(method="fire",at=@At(value="INVOKE",
        target="Lnet/minecraft/world/item/ItemCooldowns;m_41524_(Lnet/minecraft/world/item/Item;I)V"),remap=false)
    private static void rtaddon$weaponPortalCooldown(ItemCooldowns cooldowns,Item item,int ticks,Operation<Void> original,
            FirePortalPayload payload,ServerPlayer player){
        int effective=cn.zzydd.ricktechnology.addon.weapon.WeaponService.nativePortalCooldown(player,player.getItemInHand(payload.hand()),ticks);
        original.call(cooldowns,item,effective);
        if(effective>ticks)((CooldownAccess)cooldowns).rtaddon$markBlast(item);
    }

    // Target validation for both the panel and HUD is now observed in NativePortalEvents.selecting.
    @Inject(method="requestRandomTarget",at=@At("HEAD"),cancellable=true,remap=false)
    private static void rtaddon$parallelRandomTarget(RandomPortalTargetRequestPayload payload,ServerPlayer player,CallbackInfo ci) {
        if(player==null||!(player.containerMenu instanceof cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu menu)
                ||menu.hand()!=payload.hand())return;
        if(CitadelAccess.isCitadel(payload.dimension())&&!CitadelAccess.checkPortal(player,CitadelAccess.KEY)){ci.cancel();return;}
        if(!cn.zzydd.ricktechnology.addon.parallel.UniverseTravel.select(player,player.getItemInHand(payload.hand()),payload.dimension()))ci.cancel();
    }
}
