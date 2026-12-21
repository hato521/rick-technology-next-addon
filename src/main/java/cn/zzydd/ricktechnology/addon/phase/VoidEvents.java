/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 外部入口：Forge 事件订阅；维护事件优先级和注册位置时一并核对以下服务调用。
 * 本类直接引用：
 * {@code network/AddonNetwork.java}、{@code Diagnostics.java}、{@code upgrade/ModuleStore.java}
 * {@code RickTechnologyAddon.java}、{@code phase/VoidPhase.java}、{@code phase/VoidState.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.phase;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.*;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.VanillaGameEvent;
import net.minecraftforge.event.entity.living.*;
import net.minecraftforge.event.entity.player.*;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.server.*;
import net.minecraftforge.eventbus.api.*;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,bus=Mod.EventBusSubscriber.Bus.FORGE)
public final class VoidEvents {
    @SubscribeEvent public static void tick(TickEvent.PlayerTickEvent e){
        if(e.phase!=TickEvent.Phase.END||!(e.player instanceof ServerPlayer p))return;
        if(VoidState.active(p))VoidPhase.tick(p);
        PhaseResearch.tick(p);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void beforePursuit(LivingEvent.LivingTickEvent e){
        if(e.getEntity() instanceof Mob mob)PhaseTargeting.beforeMobTick(mob);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void acquireTarget(LivingChangeTargetEvent e){
        if(e.getEntity() instanceof Mob&&PhaseTargeting.hidden(e.getNewTarget()))e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void attack(LivingAttackEvent e){if(VoidState.protectedFrom(e.getEntity(),e.getSource()))e.setCanceled(true);}
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void hurt(LivingHurtEvent e){if(VoidState.protectedFrom(e.getEntity(),e.getSource()))e.setCanceled(true);}
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void damage(LivingDamageEvent e){if(VoidState.protectedFrom(e.getEntity(),e.getSource()))e.setCanceled(true);}
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void reflex(LivingDamageEvent e){
        if(e.getAmount()>0&&e.getEntity() instanceof ServerPlayer p&&PhaseResearch.reflect(p,e.getSource()))e.setCanceled(true);
    }
    @SubscribeEvent public static void copyCharge(PlayerEvent.Clone e){
        if(e.getEntity() instanceof ServerPlayer p)PhaseResearch.clone(e.getOriginal(),p);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void death(LivingDeathEvent e){
        if(VoidState.protectedFrom(e.getEntity(),e.getSource())){e.setCanceled(true);e.getEntity().setHealth(Math.max(1,e.getEntity().getHealth()));}
    }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent e){if(e.getEntity() instanceof ServerPlayer p){VoidPhase.login(p);PhasePolicy.send(p);}}
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){if(e.getEntity() instanceof ServerPlayer p)VoidPhase.logout(p);}
    @SubscribeEvent public static void changed(PlayerEvent.PlayerChangedDimensionEvent e){if(e.getEntity() instanceof ServerPlayer p)VoidPhase.changedDimension(p);}
    @SubscribeEvent public static void respawn(PlayerEvent.PlayerRespawnEvent e){
        if(e.getEntity() instanceof ServerPlayer p){
            VoidPhase.resetInput(p);
            if(VoidState.active(p))VoidPhase.clear(p);
            VoidPhase.rescueNotice(p);
        }
    }
    @SubscribeEvent public static void track(PlayerEvent.StartTracking e){
        if(e.getEntity() instanceof ServerPlayer observer&&e.getTarget() instanceof ServerPlayer target)AddonNetwork.send(observer,VoidPhase.snapshot(target));
    }
    @SubscribeEvent public static void untrack(PlayerEvent.StopTracking e){
        if(e.getEntity() instanceof ServerPlayer observer&&e.getTarget() instanceof ServerPlayer target&&VoidState.active(target))AddonNetwork.send(observer,new AddonNetwork.VoidSync(target.getUUID(),VoidState.OFF,8,false));
    }
    @SubscribeEvent public static void attackEntity(AttackEntityEvent e){if(VoidState.active(e.getEntity()))e.setCanceled(true);}
    /** PASS lets the native client fall through to Item.use (panel or self-consumption), once.
     * Cancel before binding listeners; never invoke block/entity interaction or open a second menu.
     */
    private static void cancelWorldUse(PlayerInteractEvent e){
        if(!VoidState.active(e.getEntity()))return;
        e.setCancellationResult(fallbackResult(e));e.setCanceled(true);
    }
    private static InteractionResult fallbackResult(PlayerInteractEvent e){
        // A canceled main-hand attempt must still reach food/drink in the offhand. Returning
        // PASS does not run the canceled block/entity/item operation; vanilla tries the next hand.
        return allowedItem(e)||(e.getHand()==InteractionHand.MAIN_HAND&&selfUseItem(e.getEntity().getItemInHand(InteractionHand.OFF_HAND)))
            ?InteractionResult.PASS:InteractionResult.FAIL;
    }
    private static boolean allowedItem(PlayerInteractEvent e){
        return selfUseItem(e.getItemStack())||(e.getHand()==InteractionHand.MAIN_HAND&&ModuleStore.supported(e.getItemStack()));
    }
    private static boolean selfUseItem(ItemStack stack){
        if(stack.isEmpty())return false;
        Item item=stack.getItem();
        // 1.20.1 splash/lingering potions inherit PotionItem's DRINK animation. Animation alone
        // does not establish self-use; retain native food support, but reject throwable potions.
        return !(item instanceof ThrowablePotionItem)&&(stack.isEdible()||item instanceof PotionItem||item instanceof MilkBucketItem);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void useBlock(PlayerInteractEvent.RightClickBlock e){cancelWorldUse(e);}
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void useItem(PlayerInteractEvent.RightClickItem e){
        if(VoidState.active(e.getEntity())&&!allowedItem(e)){e.setCancellationResult(fallbackResult(e));e.setCanceled(true);}
    }
    @SubscribeEvent public static void selfUseStarted(LivingEntityUseItemEvent.Start e){
        if(Diagnostics.isDetailed()&&e.getEntity() instanceof ServerPlayer p&&VoidState.active(p)&&selfUseItem(e.getItem()))
            Diagnostics.debug("VOID_SELF_USE","owner",p.getUUID(),"item",e.getItem().getItem());
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void selfUseVibration(VanillaGameEvent e){
        if(!VoidState.active(e.getCause()))return;
        // allowedItem permits only the personal effect. Do not let consumption events,
        // including ChorusFruitItem's player-sourced teleport, notify external sculk listeners.
        GameEvent event=e.getVanillaEvent();
        if(event==GameEvent.EAT||event==GameEvent.DRINK||event==GameEvent.ITEM_INTERACT_START
                ||event==GameEvent.ITEM_INTERACT_FINISH||event==GameEvent.TELEPORT)e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void interact(PlayerInteractEvent.EntityInteract e){cancelWorldUse(e);}
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void interactAt(PlayerInteractEvent.EntityInteractSpecific e){cancelWorldUse(e);}
    @SubscribeEvent public static void leftBlock(PlayerInteractEvent.LeftClickBlock e){if(!VoidState.mayBreak(e.getEntity()))e.setCanceled(true);}
    @SubscribeEvent public static void breaking(BlockEvent.BreakEvent e){if(!VoidState.mayBreak(e.getPlayer()))e.setCanceled(true);}
    @SubscribeEvent public static void pickup(EntityItemPickupEvent e){if(VoidState.active(e.getEntity()))e.setCanceled(true);}
    @SubscribeEvent public static void stopping(ServerStoppingEvent e){for(ServerPlayer p:e.getServer().getPlayerList().getPlayers())if(VoidState.active(p))VoidPhase.logout(p);}
    @SubscribeEvent public static void stopped(ServerStoppedEvent e){VoidPhase.stop();}
}
