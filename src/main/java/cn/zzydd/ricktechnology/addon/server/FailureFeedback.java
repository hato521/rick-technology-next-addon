package cn.zzydd.ricktechnology.addon.server;

import cn.zzydd.mcmod.rick_technology.api.PortalFire;
import cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.ScreenBlock;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.mcmod.rick_technology.network.GunScreenPacket;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.compat.CooldownAccess;
import cn.zzydd.ricktechnology.addon.core.FailureWindow;
import cn.zzydd.ricktechnology.addon.core.FireOutcome;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradePower;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** 发射结果、武器和紧急拒绝共用每人一个 20 刻窗口。一次 PortalFailure 同步声音与枪口烟雾。 */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,bus=Mod.EventBusSubscriber.Bus.FORGE)
public final class FailureFeedback {
    private static final Map<UUID,Feedback> FEEDBACK=new ConcurrentHashMap<>();
    private record Feedback(ServerPlayer player,FailureWindow window){}
    private FailureFeedback(){}

    /** 本体只发终局。已处理的过热等例外保留各自的直接反馈，不能在回调后再播一次。 */
    @SubscribeEvent public static void result(PortalFire.Result result) {
        if (Diagnostics.isDetailed()) Diagnostics.debug("FIRE_NATIVE_RESULT","owner",result.player.getUUID(),
            "pair",result.request==null?null:result.request.id,"reason",result.reason,"handled",result.handled);
        if (!FireOutcome.permitsFeedback(result.reason,result.handled)) return;
        if (result.request!=null && !result.request.current()) return;
        if (result.reason==PortalFire.Reason.COOLDOWN
                && !((CooldownAccess)result.player.getCooldowns()).rtaddon$isBtc(result.stack.getItem())) return;
        sound(result.player,result.stack,result.reason.name());
    }

    /** 过热告警由 EmergencyHeat 发给玩家，保留专用枪屏。 */
    public static void overheated(ServerPlayer player,ItemStack gun) { sound(player,gun,"overheated"); }

    /** 本体终局和直接拒绝的紧急、名单等发射都核对门户整笔费用。 */
    public static void sound(ServerPlayer player,ItemStack gun,String reason) {
        if (UpgradePower.canPayForShot(gun)) play(player,gun,reason,Diagnostics.nextTrace());
    }

    /** Universe admission rejection is already a real attempt; its feedback is independent of resource balance. */
    public static void universeSound(ServerPlayer player,ItemStack gun,String reason){play(player,gun,reason,Diagnostics.nextTrace());}
    public static boolean universeFailure(ServerPlayer player,ItemStack gun,String reason){
        if(gun.getItem() instanceof PortalGunItem item&&(item.tier()==PortalGunTier.RICK||item.tier()==PortalGunTier.EVIL_MORTY))
            return play(player,gun,reason,Diagnostics.nextTrace());
        return beginFeedback(player);
    }
    /** WeaponService / EmergencyHeat pass the same tick's actual price. Weapons do not need FE;
     * insufficient fluid is silent and cannot occupy the shared sound/smoke replay window.
     * The weapon price is independent of the portal price even on the same gun.
     */
    public static void weaponSound(ServerPlayer player,ItemStack gun,String reason,double cost){
        boolean laser = cn.zzydd.ricktechnology.addon.upgrade.ModuleStore.weaponMode(gun)
            == cn.zzydd.ricktechnology.addon.weapon.WeaponMode.LASER.id();
        if (laser ? PortalFluidBilling.canPay(gun, cost) : PortalFluidBilling.availableWhole(gun) >= cost)
            play(player,gun,reason,Diagnostics.nextTrace());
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
        if (!reason.equals("overheated")) GunScreenPacket.reject(player,gun,ScreenBlock.UNAVAILABLE);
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
        if(event.getEntity() instanceof ServerPlayer player)
            FEEDBACK.computeIfPresent(player.getUUID(),(id,feedback)->feedback.player()==player?null:feedback);
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        FEEDBACK.entrySet().removeIf(entry->entry.getValue().player().server==event.getServer());
    }
}
