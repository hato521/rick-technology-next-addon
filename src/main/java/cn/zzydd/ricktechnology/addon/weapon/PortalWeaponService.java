package cn.zzydd.ricktechnology.addon.weapon;

import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.Closing;
import cn.zzydd.mcmod.rick_technology.config.PortalClosingDamageMode;
import cn.zzydd.mcmod.rick_technology.portal.*;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.*;
import cn.zzydd.ricktechnology.addon.phase.VoidState;
import cn.zzydd.ricktechnology.addon.portal.PortalHooks;
import cn.zzydd.ricktechnology.addon.server.*;
import cn.zzydd.ricktechnology.addon.upgrade.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import java.util.*;

/**
 * Native pair creation/animation/collision/severance remain authoritative.
 * Linked: PortalHooks/UpgradePower own the native successful charge; UpgradePortals supplies its
 * existing weak endpoint index; WeaponService/ModuleStore/WeaponEvents invalidate weapon authority.
 * NativePortalEvents attaches the paid weapon close scope; PortalWeaponMixin applies its configured damage.
 */
public final class PortalWeaponService {
    public static final String TRAP="weaponTrap",PAID="weaponTrapPaid",INVALID="weaponTrapInvalid";
    public static final int OPEN_USES=6,COOLDOWN_TICKS=120; // Native one-use charge + five extra; six seconds.
    private record Close(ServerPlayer player,UUID pair,Set<UUID> endpoints,Set<UUID> attempted,
                         boolean phase,WeaponOptions options) {}
    private static final ThreadLocal<Close> CLOSING=new ThreadLocal<>();
    private PortalWeaponService(){}

    public static boolean mode(ItemStack gun){
        return ModuleStore.lethalActive(gun)&&ModuleStore.weaponMode(gun)==WeaponMode.PORTAL.id();
    }
    /** UpgradeMenu's wheel warning uses the same paid, live endpoints invalidated on a mode change. */
    public static boolean hasTrap(ServerPlayer owner,ItemStack gun){
        if(!mode(gun)||!gun.hasTag()||!gun.getTag().hasUUID(RefundService.GUN_ID))return false;
        var id=gun.getTag().getUUID(RefundService.GUN_ID);
        for(var portal:UpgradePortals.gun(owner.server,id))if(ready(portal,owner))return true;
        return false;
    }
    public static boolean trap(PortalEntity portal){return PortalHooks.data(portal).getBoolean(TRAP);}
    public static boolean trap(PortalHooks.Scope scope){return scope!=null&&scope.metadata.getBoolean(TRAP);}
    public static void configured(PortalHooks.Scope scope,PortalEntity portal){
        if(!trap(scope))return;
        if(scope.weaponSource==null)scope.weaponSource=portal;else scope.weaponTarget=portal;
        portal.setTransmissionEnabled(false);
    }
    /** Called only after the native createPair/completePendingPair actually returned success. */
    public static void deployed(PortalHooks.Scope scope){
        if(!trap(scope)||scope.metadata.getBoolean(PAID))return;
        var a=scope.weaponSource;var b=scope.weaponTarget;
        if(a==null||b==null||PortalPairService.partner(a)!=b||PortalPairService.partner(b)!=a)
            throw new IllegalStateException("Successful weapon deployment has no registered native pair");
        scope.metadata.putBoolean(PAID,true);
        PortalHooks.data(a).putBoolean(PAID,true);PortalHooks.data(b).putBoolean(PAID,true);
        WeaponService.portalDeployed(scope.player,scope.gun);
        Diagnostics.info("PORTAL_WEAPON_DEPLOYED","owner",scope.player.getUUID(),"pair",a.pairId(),
            "gun",PortalHooks.data(a).getUUID(UpgradePortals.GUN),"cooldownTicks",COOLDOWN_TICKS,
            "armed","after_both_native_opening_phases","refundEligible",false);
    }
    /** An old ordinary pending portal cannot become a weapon by switching the gun's current mode. */
    public static boolean pendingAllowed(PortalHooks.Scope scope){
        return trap(scope)?mode(scope.gun)&&!scope.metadata.getBoolean(INVALID)
            :!ModuleStore.lethalActive(scope.gun)||scope.metadata.getBoolean("emergency")&&!mode(scope.gun);
    }
    /** Capture phase at input, then revalidate paid authority before any same-tick terminal strikes. */
    public static void ownerClosing(Closing event, ServerPlayer player, UUID pair) {
        Set<UUID> endpoints = armedEndpoints(player, pair);
        if (endpoints.isEmpty()) return;
        Close active = new Close(player, pair, endpoints, new HashSet<>(), VoidState.active(player), AddonConfig.weapons());
        var check = new CloseAuthority();
        event.onSettlement(() -> check.armed = endpoints.equals(armedEndpoints(player, pair)));
        event.addScope(() -> {
            Close previous = CLOSING.get();
            if (check.armed) CLOSING.set(active); else CLOSING.remove();
            return () -> {
                try {
                    if (check.armed) Diagnostics.info("PORTAL_WEAPON_CLOSED","owner",player.getUUID(),
                        "pair",pair,"targets",active.attempted().size());
                } finally { restore(previous); }
            };
        });
    }
    private static final class CloseAuthority { private boolean armed; }
    private static void restore(Close previous){if(previous==null)CLOSING.remove();else CLOSING.set(previous);}
    private static Set<UUID> armedEndpoints(ServerPlayer player,UUID pair){
        if(!player.isAlive()||player.isSpectator()||player.server.getPlayerList().getPlayer(player.getUUID())!=player)return Set.of();
        List<PortalEntity> portals=UpgradePortals.pair(player.server,pair);
        if(portals.size()!=2)return Set.of();
        var a=portals.get(0);var b=portals.get(1);
        if(!ready(a,player)||!ready(b,player)||PortalPairService.partner(a)!=b||PortalPairService.partner(b)!=a)return Set.of();
        var tag=PortalHooks.data(a);var other=PortalHooks.data(b);
        if(!tag.hasUUID(UpgradePortals.GUN)||!other.hasUUID(UpgradePortals.GUN)
                ||!tag.getUUID(UpgradePortals.GUN).equals(other.getUUID(UpgradePortals.GUN)))return Set.of();
        UUID gunId=tag.getUUID(UpgradePortals.GUN);
        // Native creation owns an inventory/offhand stack, not a copied item or a second gun's mode.
        for(int slot=0;slot<=40;slot++){
            if(slot>=36&&slot<40)continue;
            ItemStack gun=player.getInventory().getItem(slot);
            if(mode(gun)&&gun.hasTag()&&gun.getTag().hasUUID(RefundService.GUN_ID)
                    &&gunId.equals(gun.getTag().getUUID(RefundService.GUN_ID)))
                return Set.of(a.getUUID(),b.getUUID());
        }
        return Set.of();
    }
    private static boolean ready(PortalEntity portal,ServerPlayer player){
        var tag=PortalHooks.data(portal);
        return !portal.isRemoved()&&portal.ownerId().equals(player.getUUID())
            &&tag.getBoolean(TRAP)&&tag.getBoolean(PAID)&&!tag.getBoolean(INVALID);
    }
    private static Close attack(PortalEntity portal){
        Close close=CLOSING.get();
        // A synchronous callback from the first selected pair cannot disarm an already captured pair.
        return close!=null&&portal.pairId().equals(close.pair())&&close.endpoints().contains(portal.getUUID())?close:null;
    }
    /** Gates all final severance candidates, including the native per-target predicate. */
    public static PortalClosingDamageMode closingMode(PortalEntity portal,PortalClosingDamageMode original){
        if(!trap(portal))return original;
        return attack(portal)!=null?PortalClosingDamageMode.MAX:PortalClosingDamageMode.OFF;
    }
    public static boolean canSever(PortalEntity portal,LivingEntity target){
        Close close=attack(portal);
        return close!=null&&portal.level() instanceof ServerLevel level
            &&WeaponDamage.canHit(level,close.player().getUUID(),target,close.phase())
            &&!ServerRuntime.get(level.getServer()).allowedEntity(close.player().getUUID(),target);
    }
    /** Native geometry selected this candidate; common WeaponDamage owns permissions and damage policy. */
    public static boolean hurt(PortalEntity portal,LivingEntity target,DamageSource source){
        Close close=attack(portal);
        // A synchronous death/cleanup callback can close the partner before this active call returns.
        // Its null/different native closer must not borrow the outstanding weapon attack scope.
        if(close==null||source.getEntity()!=close.player()||!canSever(portal,target)||!close.attempted().add(target.getUUID()))return false;
        return WeaponDamage.portalHit((ServerLevel)portal.level(),close.player().getUUID(),target,
            close.phase(),close.options(),source);
    }
    public static void modulesChanged(ServerPlayer owner,ItemStack gun){
        if(mode(gun)||!gun.hasTag()||!gun.getTag().hasUUID(RefundService.GUN_ID))return;
        UUID id=gun.getTag().getUUID(RefundService.GUN_ID);
        for(PortalEntity portal:UpgradePortals.gun(owner.server,id))invalidate(portal,"module_or_mode_changed");
    }
    public static void ownerLeft(ServerPlayer owner){
        for(PortalEntity portal:UpgradePortals.owner(owner.server,owner.getUUID()))invalidate(portal,"owner_unavailable");
    }
    public static void stopping(MinecraftServer server){
        for(PortalEntity portal:UpgradePortals.all(server))invalidate(portal,"server_stopping");
    }
    private static void invalidate(PortalEntity portal,String reason){
        if(!trap(portal)||portal.isRemoved()||PortalHooks.data(portal).getBoolean(INVALID))return;
        PortalHooks.data(portal).putBoolean(INVALID,true);
        PortalEntity partner=PortalPairService.partner(portal);
        if(partner!=null&&trap(partner))PortalHooks.data(partner).putBoolean(INVALID,true);
        PortalPairService.beginClosing(portal,null);
        Diagnostics.debug("PORTAL_WEAPON_INVALIDATED","pair",portal.pairId(),"reason",reason);
    }
    public static void removed(PortalEntity portal){
        if(portal.phase()!=PortalEntity.PHASE_CLOSING||portal.hasClosingPassage())invalidate(portal,"endpoint_removed");
    }
    /** Paid traps reloaded after a world/chunk unload must never regain attack authority. */
    public static void joined(PortalEntity portal){
        if(portal.level().isClientSide||!trap(portal)||!PortalHooks.data(portal).getBoolean(PAID))return;
        PortalHooks.data(portal).putBoolean(INVALID,true);
        portal.beginClosing(null);
    }
}
