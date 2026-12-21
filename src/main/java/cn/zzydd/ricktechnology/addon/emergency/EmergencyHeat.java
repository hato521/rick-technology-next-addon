/** 【主附属】由 NativePortalEvents.traversed 在门主首次穿过紧急门后计热。发射入口和冷请求复验均检查原枪的热锁。
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/AddonConfig.java}、{@code emergency/AftermathEffects.java}、{@code Diagnostics.java}
 * {@code server/EntityResolver.java}、{@code server/FailureFeedback.java}、{@code emergency/HeatLedger.java}
 * {@code portal/PortalHooks.java}、{@code server/RefundService.java}、{@code upgrade/UpgradePortals.java}
 * {@code emergency/EmergencyPassage.java}：真实门对的双端持久首次穿越认领。
 * 反向引用（改接口/语义时同步核对）：
 * {@code emergency/EmergencyEvents.java}、{@code mixin/ModNetworkingMixin.java}
 * {@code server/EmergencyService.java}：紧急发射预检优先显示热惩罚。
 * {@code weapon/WeaponService.java}：武器热拒绝按本次精确液耗反馈，不要求FE。
 * {@code mixin/ModuleStackMixin.java}、{@code portal/NativePortalEvents.java}
 * {@code portal/NativePortalEvents.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */

package cn.zzydd.ricktechnology.addon.emergency;

import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.portal.PortalHooks;
import cn.zzydd.ricktechnology.addon.server.EntityResolver;
import cn.zzydd.ricktechnology.addon.server.FailureFeedback;
import cn.zzydd.ricktechnology.addon.server.RefundService;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradePortals;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import java.util.UUID;
import cn.zzydd.ricktechnology.addon.research.Research;

/** Linked to HeatLedger (gun state), NativePortalEvents (owner's successful traversal),
 * ModuleStackMixin / EmergencyEvents (visible stacks), and FailureFeedback (rejected shots).
 * GunHeatDisplay uses only the synchronized HEAT key; gameplay never trusts that visual tag.
 */
public final class EmergencyHeat {
    public static final String HEAT="rick_technology_addon:heat";
    private EmergencyHeat(){}
    /** 按持有者的实际层数计价，满层惩罚仍只在 traversed 的首次本人通行时决定。 */
    public static int surcharge(ServerPlayer player, ItemStack stack) {
        var options = AddonConfig.settings().emergencyAftermath();
        UUID gun = id(stack);
        if (!options.enabled() || gun == null || !EntityResolver.supportedGun(stack)) return 0;
        var ledger = HeatLedger.get(player.server);
        if (!ledger.contains(gun)) return 0;
        var state = ledger.read(gun, player.server.overworld().getGameTime(), options);
        var meter = state.forHolder(Research.heat(player));
        return surcharge(meter.layers(), meter.capacity());
    }
    static int surcharge(int layers, int capacity) {
        return 2 * (int)Math.min(2, 3L * Math.max(0, Math.min(layers, capacity)) / capacity);
    }
    /** NativePortalEvents supplies the actual live partner captured before native traversal.
     * Only the owner's first TELEPORTED on this pair counts; both endpoint NBTs retain it.
     */
    public static void traversed(Entity entity,PortalEntity portal,PortalEntity partner) {
        if(!(entity instanceof ServerPlayer player)||!portal.ownerId().equals(player.getUUID()))return;
        CompoundTag meta=PortalHooks.data(portal);
        if(!meta.getBoolean("emergency")||!meta.getBoolean("heatSupported")||!meta.hasUUID(UpgradePortals.GUN))return;
        var options=AddonConfig.settings().emergencyAftermath();if(!options.enabled())return;
        CompoundTag peer=partner!=null&&portal.pairId().equals(partner.pairId())&&portal.ownerId().equals(partner.ownerId())
            &&portal.partnerId().equals(partner.getUUID())&&partner.partnerId().equals(portal.getUUID())?PortalHooks.data(partner):null;
        var passage=EmergencyPassage.claim(player.getUUID(),portal.ownerId(),options.enabled(),meta,peer);
        if(passage!=EmergencyPassage.Result.FIRST) {
            reportPassage(passage,portal,meta,peer);return;
        }
        long now=player.server.overworld().getGameTime();UUID gun=meta.getUUID(UpgradePortals.GUN);HeatLedger ledger=HeatLedger.get(player.server);
        int path=Research.heat(player);
        var next=ledger.read(gun,now,options).crossed(path,options,now);
        var meter=next.meter();long penalty=next.penalty();boolean overheated=meter.debt()==0;
        if(overheated)AftermathEffects.apply(player,options);
        ledger.put(gun,next);
        // Only FIRST above can reach this line. An actual overheat resets the meter to zero.
        if (meter.overheats()) cn.zzydd.ricktechnology.addon.network.AddonNetwork.OwnerCue.FULL_HEAT.notifyOwner(player);
        for (var hand:net.minecraft.world.InteractionHand.values()) {
            var held=player.getItemInHand(hand);
            if (gun.equals(id(held))) cn.zzydd.mcmod.rick_technology.api.GunDisplay.operated(player,held,
                    cn.zzydd.ricktechnology.addon.server.AddonGunDisplay.HEAT);
        }
        // Linked to advancement: an applied aftermath with a live firing penalty, not just a full meter.
        if(overheated&&penalty>now)cn.zzydd.ricktechnology.addon.advancement.AddonAdvancement.AFTERMATH.award(player);
        for(int i=0;i<36;i++)refresh(player,player.getInventory().getItem(i));refresh(player,player.getOffhandItem());
        Diagnostics.info(overheated?"EMERGENCY_OVERHEATED":"EMERGENCY_HEAT_ADDED","owner",player.getUUID(),"gun",gun,"pair",portal.pairId(),
            "layers",meter.layers(),"capacity",meter.capacity(),"research",path,"opacity",meter.opacity(),"penaltyUntil",penalty,"passage","first_owner_per_pair");
    }
    private static void reportPassage(EmergencyPassage.Result result,PortalEntity portal,CompoundTag source,CompoundTag target) {
        if(!Diagnostics.isDetailed())return;
        if(result==EmergencyPassage.Result.REPEATED) {
            if(EmergencyPassage.reportOnce(source,target,"emergencyHeatRepeatReported"))
                Diagnostics.debug("EMERGENCY_HEAT_SKIPPED","pair",portal.pairId(),"owner",portal.ownerId(),
                    "reason","pair_already_counted","sample","once_per_pair","heatChanged",false);
        } else if(result==EmergencyPassage.Result.REPAIRED||result==EmergencyPassage.Result.INVALID_PAIR) {
            if(EmergencyPassage.reportOnce(source,target,"emergencyHeatInvalidReported"))
                Diagnostics.warn("EMERGENCY_HEAT_PAIR_STATE_INVALID","pair",portal.pairId(),"portal",portal.getUUID(),
                    "owner",portal.ownerId(),"reason",result,"decision","skip_duplicate_or_unverifiable_heat","sample","once_per_pair");
        }
    }
    /** ModNetworkingMixin / pending preparation recheck this gun before native firing. */
    public static boolean rejectFire(ServerPlayer player,ItemStack stack) {
        return rejectFire(player,stack,()->FailureFeedback.overheated(player,stack));
    }
    /** WeaponService already selected this tick's price from its immutable configuration. */
    public static boolean rejectWeaponFire(ServerPlayer player,ItemStack stack,double cost) {
        return rejectFire(player,stack,()->FailureFeedback.weaponSound(player,stack,"overheated",cost));
    }
    private static boolean rejectFire(ServerPlayer player,ItemStack stack,Runnable feedback) {
        if(!EntityResolver.supportedGun(stack)||!AddonConfig.settings().emergencyAftermath().enabled())return false;
        UUID gun=id(stack);if(gun==null)return false;
        var state=HeatLedger.get(player.server).read(gun,player.server.overworld().getGameTime(),AddonConfig.settings().emergencyAftermath());
        writeVisual(stack,state.forHolder(Research.heat(player)).opacity());if(state.penalty()==0)return false;
        player.displayClientMessage(Component.translatable("message.rick_technology_addon.overheated").withStyle(ChatFormatting.RED),true);
        feedback.run();return true;
    }
    /** ModuleStackMixin forwards the native callback; bags cannot impersonate a vanilla slot. */
    public static void inventoryTick(ServerPlayer player,ItemStack stack,int slot) {
        if(!EntityResolver.supportedGun(stack))return;
        if((slot>=0&&slot<36&&player.getInventory().getItem(slot)==stack)||(slot==40&&player.getOffhandItem()==stack))refresh(player,stack);
    }
    public static void refresh(ServerPlayer player,ItemStack stack) {
        if(!EntityResolver.supportedGun(stack))return;
        UUID gun=id(stack);if(gun==null){writeVisual(stack,0);GunThermalSync.update(player,stack,null,null,null,0);return;}
        HeatLedger ledger=HeatLedger.get(player.server);
        if(!ledger.contains(gun)){writeVisual(stack,0);GunThermalSync.update(player,stack,gun,null,null,0);return;}
        long now=player.server.overworld().getGameTime();
        var state=ledger.read(gun,now,AddonConfig.settings().emergencyAftermath());
        var display=state.forHolder(Research.heat(player));
        writeVisual(stack,display.opacity());
        GunThermalSync.update(player,stack,gun,state,display,now);
    }
    public record PanelReading(int percent,int lockSeconds,boolean atLimit) {
        private static final PanelReading COLD=new PanelReading(0,0,false);
    }
    public static PanelReading panelReading(ServerPlayer player, ItemStack stack) {
        UUID gun = id(stack);
        if (gun == null) return PanelReading.COLD;
        var ledger=HeatLedger.get(player.server);
        if(!ledger.contains(gun))return PanelReading.COLD;
        long now = player.server.overworld().getGameTime();
        var state = ledger.read(gun, now, AddonConfig.settings().emergencyAftermath());
        int seconds=(int)Math.min(Integer.MAX_VALUE, Math.max(0L,state.penalty()-now+19L)/20L);
        var display=state.forHolder(Research.heat(player));
        return new PanelReading(display.percent(),seconds,display.overheats());
    }
    public static int remainingSeconds(ServerPlayer player, ItemStack stack) {
        return panelReading(player,stack).lockSeconds();
    }
    private static UUID id(ItemStack stack){return stack.hasTag()&&stack.getTag().hasUUID(RefundService.GUN_ID)?stack.getTag().getUUID(RefundService.GUN_ID):null;}
    public static void writeVisual(ItemStack stack,int heat) {
        if(!EntityResolver.supportedGun(stack))return;
        CompoundTag tag=stack.getTag();int previous=tag==null?0:tag.getInt(HEAT);
        if(heat==0){if(tag!=null&&tag.contains(HEAT)){tag.remove(HEAT);if(tag.isEmpty())stack.setTag(null);}return;}
        if(previous!=heat)stack.getOrCreateTag().putInt(HEAT,heat);
    }
}
