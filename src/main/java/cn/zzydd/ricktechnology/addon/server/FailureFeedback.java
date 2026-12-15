/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 外部入口：Forge 事件订阅；维护事件优先级和注册位置时一并核对以下服务调用。
 * 本类直接引用：
 * {@code network/AddonNetwork.java}、{@code core/FailureWindow.java}、{@code core/FireOutcome.java}
 * {@code server/RefundService.java}、{@code client/FailureSmoke.java}、{@code Diagnostics.java}
 * {@code RickTechnologyAddon.java}、{@code upgrade/UpgradePower.java}
 * 本体 {@code cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling}、{@code weapon/WeaponService.java}：武器拒绝仅按本次耗液量判断，不沿用门户FE门。
 * {@code compat/CooldownAccess.java}：无持久坐标的Ping重复包也区分白色刷新/BTC惩罚。
 * 反向引用（改接口/语义时同步核对）：
 * {@code emergency/EmergencyHeat.java}、{@code server/EmergencyService.java}
 * {@code mixin/ModNetworkingMixin.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.server;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.mcmod.rick_technology.network.GunScreenPacket;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.core.FireOutcome;
import cn.zzydd.ricktechnology.addon.core.FailureWindow;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.compat.CooldownAccess;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradePower;
import cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;

/** Sound and smoke belong to an actual firing outcome, never to an arbitrary red message.
 * Linked to core/FailureWindow, network/AddonNetwork.PortalFailure and client/FailureSmoke;
 * the final accepted feedback edge owns both effects and their common 20-tick window.
 */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,bus=Mod.EventBusSubscriber.Bus.FORGE)
public final class FailureFeedback {
    private static final ThreadLocal<Attempt> ACTIVE=new ThreadLocal<>();
    // 本体每个玩家至多有一个活动开门请求；按玩家有界保存，旧回调不会删除或终结新请求。
    private static final Map<UUID,Attempt> PENDING=new ConcurrentHashMap<>();
    private static final Map<UUID,Feedback> FEEDBACK=new ConcurrentHashMap<>();
    private record Attempt(ServerPlayer player,ItemStack gun,FireOutcome outcome,long trace){}
    private record Feedback(ServerPlayer player,FailureWindow window){}
    private FailureFeedback(){}

    // 【主附属】包住实际发射及名单/Ping消费，保留本体判定，只观察最终失败。
    public static void fire(ServerPlayer player,ItemStack gun,Runnable original) {
        Attempt previous=ACTIVE.get(),attempt=new Attempt(player,gun,new FireOutcome(),Diagnostics.nextTrace());
        ACTIVE.set(attempt);
        Diagnostics.debug("FIRE_REQUEST","owner",player.getUUID(),"trace",attempt.trace());
        try {
            original.run();
            attempt.outcome().returned();
            emit(attempt,"fire_return");
        } catch(RuntimeException|Error error) {
            PENDING.remove(player.getUUID(),attempt);throw error;
        } finally {if(previous==null)ACTIVE.remove();else ACTIVE.set(previous);}
    }

    /**
     * 与 ModNetworkingMixin 的原生 cooldown/preparing 判定联动：只观察真正命中的去抖分支，
     * 不用“附近刚成功过”的时间窗猜测，也不终结另一个正在等待回调的请求。
     */
    public static boolean nativeGuard(boolean blocked,String reason) {
        Attempt attempt=ACTIVE.get();
        if(blocked&&attempt!=null) {
            attempt.outcome().ignore();
            Diagnostics.debug("FIRE_INPUT_IGNORED","owner",attempt.player().getUUID(),"trace",attempt.trace(),"reason",reason);
        }
        return blocked;
    }

    /** Linked to ModNetworkingMixin.selectedHasTarget, after all scoped target overrides.
     * A consumed one-shot Ping may leave no stored coordinate on its repeat packet; native
     * hasTarget returns before the refresh/busy checks. Observe those same guards here only
     * for that native missing-target return; genuine selection rejection never reaches it.
     */
    public static boolean targetGate(boolean hasTarget) {
        Attempt attempt=ACTIVE.get();
        if(!hasTarget&&attempt!=null) {
            var cooldowns=attempt.player().getCooldowns();var item=attempt.gun().getItem();
            if(cooldowns.isOnCooldown(item)) {
                if(!((CooldownAccess)cooldowns).rtaddon$isBtc(item))nativeGuard(true,"no_target_native_cooldown");
            } else if(PortalPairService.isPreparing(attempt.player()))nativeGuard(true,"no_target_native_preparing");
        }
        return hasTarget;
    }

    // 【主附属】同步结果和异步回调共享同一个请求状态，不按提示文字猜测失败。
    public static PortalPairService.OpenResult open(ItemStack gun,Consumer<Boolean> callback,
            Function<Consumer<Boolean>,PortalPairService.OpenResult> original) {
        Attempt attempt=ACTIVE.get();
        if(attempt==null||attempt.gun()!=gun)return original.apply(callback);
        PENDING.put(attempt.player().getUUID(),attempt);
        try {
            PortalPairService.OpenResult result=original.apply(success->{
                Attempt previous=ACTIVE.get();ACTIVE.set(attempt);
                try {
                    // The native callback still runs on cancellation so the original shot can clean up.
                    boolean cancelled=GunScreenPacket.replyCancelled();
                    Diagnostics.debug("FIRE_NATIVE_CALLBACK","owner",attempt.player().getUUID(),"trace",attempt.trace(),
                            "success",success,"cancelled",cancelled);
                    if(success)attempt.outcome().success();
                    else if(cancelled)attempt.outcome().ignore();
                    else attempt.outcome().failure();
                    callback.accept(success);
                } finally {
                    try {emit(attempt,"async_result");PENDING.remove(attempt.player().getUUID(),attempt);}
                    finally {if(previous==null)ACTIVE.remove();else ACTIVE.set(previous);}
                }
            });
            Diagnostics.debug("FIRE_NATIVE_RESULT","owner",attempt.player().getUUID(),"trace",attempt.trace(),"result",result);
            switch(result) {
                case OPENED -> attempt.outcome().success();
                case PREPARING -> attempt.outcome().preparing();
                case FAILED -> attempt.outcome().failure();
            }
            if(!attempt.outcome().pending())PENDING.remove(attempt.player().getUUID(),attempt);
            return result;
        } catch(RuntimeException|Error error){PENDING.remove(attempt.player().getUUID(),attempt);throw error;}
    }

    /** Only the rejected shot sounds; adding the heat penalty itself must stay silent. */
    public static void overheated(ServerPlayer player,ItemStack gun){reject(player,gun,"overheated",true);}
    public static void sound(ServerPlayer player,ItemStack gun,String reason){reject(player,gun,reason,false);}
    /** Universe admission rejection is already a real attempt; its feedback is independent of resource balance. */
    public static void universeSound(ServerPlayer player,ItemStack gun,String reason){play(player,gun,reason,Diagnostics.nextTrace());}
    public static boolean universeFailure(ServerPlayer player,ItemStack gun,String reason){
        if(gun.getItem() instanceof PortalGunItem item&&(item.tier()==PortalGunTier.RICK||item.tier()==PortalGunTier.EVIL_MORTY))
            return play(player,gun,reason,Diagnostics.nextTrace());
        return beginFeedback(player);
    }
    /** WeaponService / EmergencyHeat pass the same tick's actual price. Weapons do not need FE;
     * insufficient fluid is silent and cannot occupy the shared sound/smoke replay window.
     * This route is separate from native portal ACTIVE/PENDING requests, even on the same gun.
     */
    public static void weaponSound(ServerPlayer player,ItemStack gun,String reason,double cost){
        boolean laser = cn.zzydd.ricktechnology.addon.upgrade.ModuleStore.weaponMode(gun)
            == cn.zzydd.ricktechnology.addon.weapon.WeaponMode.LASER.id();
        if (laser ? PortalFluidBilling.canPay(gun, cost) : PortalFluidBilling.availableWhole(gun) >= cost)
            play(player,gun,reason,Diagnostics.nextTrace());
    }
    private static void reject(ServerPlayer player,ItemStack gun,String reason,boolean asyncHeatCheck) {
        Attempt attempt=ACTIVE.get();
        if(attempt==null||attempt.player()!=player||attempt.gun()!=gun) {
            // 只有最终异步热量复核属于旧pending；新按键的busy/冷却失败绝不能消费旧请求的结果。
            attempt=asyncHeatCheck?PENDING.get(player.getUUID()):null;
        }
        if(attempt!=null&&attempt.player()==player&&attempt.gun()==gun) {
            if(asyncHeatCheck)attempt.outcome().overheated();else attempt.outcome().failure();
            emit(attempt,reason);
        } else if(UpgradePower.canPayForShot(gun))play(player,gun,reason,Diagnostics.nextTrace());
    }
    /** Linked to ModNetworkingMixin: an async generic failure must not overwrite the precise heat notice. */
    public static boolean suppressNativeFailure(ServerPlayer player,net.minecraft.network.chat.Component message,boolean actionbar) {
        Attempt attempt=ACTIVE.get();
        return actionbar&&attempt!=null&&attempt.player()==player&&attempt.outcome().heatFailure()
            &&message.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents text
            &&text.getKey().equals("message.rick_technology.portal_failed");
    }
    private static void emit(Attempt attempt,String reason) {
        if(attempt.outcome().takeFailure()&&UpgradePower.canPayForShot(attempt.gun()))
            play(attempt.player(),attempt.gun(),reason,attempt.trace());
    }
    private static boolean play(ServerPlayer player,ItemStack gun,String reason,long trace) {
        if(!(gun.getItem() instanceof PortalGunItem item)
                ||(item.tier()!=PortalGunTier.RICK&&item.tier()!=PortalGunTier.EVIL_MORTY))return false;
        // Callers already checked resources for the actual portal or weapon operation; an installed
        // lethal module never exempts a native/emergency portal from its energy and fluid gates.
        if(!beginFeedback(player))return false;
        int hand=player.getOffhandItem()==gun?1:0;
        boolean identified=gun.hasTag()&&gun.getTag().hasUUID(RefundService.GUN_ID);
        UUID gunId=RefundService.identify(gun);
        if(!identified){
            player.getInventory().setChanged();
            // The native portal menu has no inventory Slots. As in UpgradeMenu.syncGun, use the
            // -2 inventory-index packet so a new main/offhand identity arrives before the effect.
            if(player.getItemInHand(hand==0?net.minecraft.world.InteractionHand.MAIN_HAND:net.minecraft.world.InteractionHand.OFF_HAND)==gun)
                player.connection.send(new net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket(
                    -2,0,hand==1?40:player.getInventory().selected,gun));
        }
        if (!reason.equals("overheated"))
            GunScreenPacket.reject(player,gun,
                cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.ScreenBlock.UNAVAILABLE);
        AddonNetwork.portalFailure(player,gunId,hand,item.tier()==PortalGunTier.EVIL_MORTY);
        // FailureSmoke receives this same accepted edge for both effects. Its per-owner SoundInstance
        // stops the previous full-length clip before replay. Only observers use 16-block attenuation;
        // the triggering player's own clip is listener-relative and does not fade as they move.
        Diagnostics.info("PORTAL_FAILURE_SOUND","owner",player.getUUID(),"trace",trace,"reason",reason,
            "tier",item.tier(),"smoke",true,"windowTicks",FailureWindow.TICKS,"radius",16);
        return true;
    }
    private static boolean beginFeedback(ServerPlayer player) {
        if(player.server.getPlayerList().getPlayer(player.getUUID())!=player)return false;
        Feedback feedback=FEEDBACK.compute(player.getUUID(),(id,old)->old!=null&&old.player()==player?old:new Feedback(player,new FailureWindow()));
        return feedback.window().begin(player.server.overworld().getGameTime());
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if(event.getEntity() instanceof ServerPlayer player){
            PENDING.entrySet().removeIf(entry->entry.getValue().player()==player);
            FEEDBACK.entrySet().removeIf(entry->entry.getValue().player()==player);
        }
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        PENDING.entrySet().removeIf(entry->entry.getValue().player().server==event.getServer());
        FEEDBACK.entrySet().removeIf(entry->entry.getValue().player().server==event.getServer());
    }
}
