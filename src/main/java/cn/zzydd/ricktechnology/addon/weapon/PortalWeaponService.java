package cn.zzydd.ricktechnology.addon.weapon;

import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.CloseReason;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.Closing;
import cn.zzydd.mcmod.rick_technology.api.PortalSeverancePolicy;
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
import java.util.List;
import java.util.UUID;

/**
 * Native pair creation/animation/collision/severance remain authoritative.
 * Linked: PortalHooks/UpgradePower own the native successful charge; UpgradePortals supplies its
 * existing weak endpoint index; WeaponService/ModuleStore/WeaponEvents invalidate weapon authority.
 * RickTechnologyAddon registers the transmission veto. NativePortalEvents attaches one attack
 * to its own Closing event. The base keeps the real footprint, damage source and pair-wide deduplication.
 */
public final class PortalWeaponService {
    public static final String TRAP="weaponTrap",PAID="weaponTrapPaid",INVALID="weaponTrapInvalid";
    public static final int OPEN_USES=6,COOLDOWN_TICKS=120; // Native one-use charge + five extra; six seconds.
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
    /** Never fall back to native cutting on an unarmed, expired or replaced trap. */
    public static void closing(Closing event) {
        if (event.fullyFormed && event.reason == CloseReason.OWNER && event.closer instanceof ServerPlayer player) {
            UUID gun = armedGun(player, event.endpoints);
            if (gun != null) {
                var attack = new Attack(player, event.endpoints, gun);
                event.offerSeverance(attack);
                event.onSettlement(attack::revalidate);
                event.addScope(() -> attack::finish);
                return;
            }
        }
        event.protectFromSeverance((portal, mode) -> trap(portal) || UpgradePortals.protectsFromSeverance(portal, mode));
    }

    /** Snapshot the shot at input. All same-tick closes recheck their authority before the first
     * death callback can invalidate another pair. No ambient attack state can leak into a nested close. */
    private static final class Attack implements PortalSeverancePolicy {
        private final ServerPlayer player;
        private final List<PortalEntity> endpoints;
        private final UUID gun;
        private final boolean phased;
        private final WeaponOptions options;
        private boolean armed;
        private int attempts;

        Attack(ServerPlayer player, List<PortalEntity> endpoints, UUID gun) {
            this.player = player;
            this.endpoints = endpoints;
            this.gun = gun;
            phased = VoidState.active(player);
            options = AddonConfig.weapons();
        }

        void revalidate() {
            armed = gun.equals(armedGun(player, endpoints));
        }

        @Override public PortalClosingDamageMode mode(PortalEntity portal, PortalClosingDamageMode configured) {
            return armed && (portal == endpoints.get(0) || portal == endpoints.get(1))
                    ? PortalClosingDamageMode.MAX : PortalClosingDamageMode.OFF;
        }

        @Override public boolean useFullFace() { return true; }

        @Override public boolean canHit(PortalEntity portal, LivingEntity target) {
            return armed && portal.level() instanceof ServerLevel level
                    && WeaponDamage.canHit(level, player.getUUID(), target, phased)
                    && !ServerRuntime.get(level.getServer()).allowedEntity(player.getUUID(), target);
        }

        @Override public boolean hurt(PortalEntity portal, LivingEntity target, DamageSource source) {
            if (source.getEntity() != player || !canHit(portal, target)) return false;
            attempts++;
            return WeaponDamage.portalHit((ServerLevel) portal.level(), player.getUUID(), target, phased, options, source);
        }

        void finish() {
            if (!armed) return;
            armed = false;
            Diagnostics.info("PORTAL_WEAPON_CLOSED", "owner", player.getUUID(),
                    "pair", endpoints.get(0).pairId(), "targets", attempts);
        }
    }

    /** Check the exact endpoints captured by the base, not a fresh search through every live gun.
     * Only the actual original stack in the hotbar, inventory or offhand can arm this pair. */
    private static UUID armedGun(ServerPlayer player, List<PortalEntity> endpoints) {
        if (endpoints.size() != 2 || !player.isAlive() || player.isSpectator()
                || player.server.getPlayerList().getPlayer(player.getUUID()) != player) return null;
        var first = endpoints.get(0);
        var second = endpoints.get(1);
        if (!ready(first, player) || !ready(second, player) || !first.pairId().equals(second.pairId())
                || PortalPairService.partner(first) != second || PortalPairService.partner(second) != first) return null;

        UUID gun = UpgradePortals.registeredGun(player.server, first);
        if (gun == null || !gun.equals(UpgradePortals.registeredGun(player.server, second))) return null;
        for (var endpoint : endpoints) {
            var metadata = PortalHooks.data(endpoint);
            if (!metadata.hasUUID(UpgradePortals.GUN) || !gun.equals(metadata.getUUID(UpgradePortals.GUN))) return null;
        }
        for (int slot = 0; slot <= 40; slot++) {
            if (slot >= 36 && slot < 40) continue;
            ItemStack stack = player.getInventory().getItem(slot);
            if (mode(stack) && stack.hasTag() && stack.getTag().hasUUID(RefundService.GUN_ID)
                    && gun.equals(stack.getTag().getUUID(RefundService.GUN_ID))) return gun;
        }
        return null;
    }

    private static boolean ready(PortalEntity portal,ServerPlayer player){
        var tag=PortalHooks.data(portal);
        return !portal.isRemoved()&&portal.ownerId().equals(player.getUUID())
            &&tag.getBoolean(TRAP)&&tag.getBoolean(PAID)&&!tag.getBoolean(INVALID);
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
