package cn.zzydd.ricktechnology.addon.portal;

import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import cn.zzydd.mcmod.rick_technology.api.PortalFire;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.*;
import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.mcmod.rick_technology.portal.*;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.advancement.PortalAdvancements;
import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import cn.zzydd.ricktechnology.addon.emergency.EmergencyHeat;
import cn.zzydd.ricktechnology.addon.parallel.*;
import cn.zzydd.ricktechnology.addon.research.TransitBonus;
import cn.zzydd.ricktechnology.addon.server.*;
import cn.zzydd.ricktechnology.addon.upgrade.*;
import cn.zzydd.ricktechnology.addon.weapon.*;
import net.minecraft.server.level.*;
import net.minecraftforge.eventbus.api.*;
import net.minecraftforge.fml.common.Mod;

/** The base owns the native request, account debit, pair and movement. These listeners attach the
 * addon's selected intent, placement policies, refund ledger, expedition and weapon semantics. */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID)
public final class NativePortalEvents {
    private NativePortalEvents() {}
    @SubscribeEvent public static void selecting(cn.zzydd.mcmod.rick_technology.api.PortalTargetCommitted.Selecting event) {
        var player=event.player;
        var gun=player.getItemInHand(event.hand);
        var dimension=event.target.dimension();
        if(cn.zzydd.ricktechnology.addon.weapon.WeaponService.locked(gun)
                || (CitadelAccess.isCitadel(dimension)
                    && !CitadelAccess.checkPortal(player,CitadelAccess.KEY))
                || !UniverseTravel.select(player,gun,dimension)) {event.setCanceled(true);return;}
        if(CitadelAccess.isCitadel(dimension)) event.target=CitadelAccess.redirect(event.target);
    }

    @SubscribeEvent public static void committed(cn.zzydd.mcmod.rick_technology.api.PortalTargetCommitted event) {
        ServerRuntime.get(event.player.server).selections.panelCommitted(event.player,event.hand);
    }
    @SubscribeEvent public static void intent(PortalFire.Intent event) {
        var stack = event.stack;
        if (EmergencyService.isActive(stack)) {
            event.offer(PortalFire.Kind.EMERGENCY, 0, EmergencyService.target(stack,event.target()));
        } else if (SelectionService.hasTarget(stack, false)) {
            event.offer(PortalFire.Kind.EXPLICIT, SelectionService.selectionSequence(stack), SelectionService.target(stack,event.target()));
        }
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void feedback(PortalFire.Intent event) {
        FailureFeedback.targetGate(event.target() != null);
    }
    @SubscribeEvent public static void route(PortalFire.Route event) {
        var stack = event.stack;
        event.append((target, callback, next) -> FailureFeedback.open(stack, callback, failure ->
                EmergencyService.observeOpen(stack, failure, emergency ->
                SelectionService.open(stack, emergency, selected ->
                UniverseTravel.open(event.player, stack, target, event.hand, selected, next::open)))));
    }
    @SubscribeEvent public static void validate(PortalFire.Revalidate event) {
        var stack = event.request.stack;
        event.current = EmergencyService.asyncTarget(stack, SelectionService.asyncValidationTarget(stack,
                UniverseTravel.asyncTarget(stack,event.current)));
    }
    @SubscribeEvent public static void request(Requested request) {
        var p = request.player;
        var stack = request.stack;
        var target = CitadelAccess.redirect(request.target);
        // The native target remains the async validation baseline. Resolve only the ordinary trip
        // home; explicit emergency, entity, ping and Citadel destinations keep their own routes.
        if (!request.emergency && !SelectionService.hasTarget(stack, false)
                && cn.zzydd.ricktechnology.addon.parallel.NativeReturnPoints.nativeDimension(target.dimension())
                && cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter.owns(p.serverLevel())
                && cn.zzydd.ricktechnology.addon.parallel.ExpeditionService.active(p)) {
            var departure = cn.zzydd.ricktechnology.addon.parallel.NativeReturnPoints.externalDeparture(
                    cn.zzydd.ricktechnology.addon.compat.EntityIdentity.data(p)).orElse(null);
            if (departure != null) {
                var pos = net.minecraft.core.BlockPos.containing(departure.x(), departure.y(), departure.z());
                target = new PortalGunData.Target(pos.getX(), pos.getY(), pos.getZ(), departure.dimension(), target.horizontal());
            }
        }
        if (WeaponService.blocksPortal(stack) || WeaponService.blocksPortalCooldown(p,stack)
                || CitadelAccess.isCitadel(target.dimension()) && !CitadelAccess.checkPortal(p,CitadelAccess.KEY)) {
            request.reject();
            return;
        }
        var scope = PortalHooks.opening(p, stack, target);
        // 紧急传送不改面板的长期目标。名单、标点和重定向即使同址也不能继承面板收藏的照片归属。
        if (request.emergency) request.waypoint = EmergencyService.waypoint(p, stack);
        else if (SelectionService.hasTarget(stack, false)) request.waypoint = null;
        if (!target.equals(request.target)) {
            request.waypoint = null;
            scope.metadata.remove(PortalAdvancements.PING);
        }
        request.target = target;
        scope.pair = request.id;
        request.addScope(UpgradePower::enterCostPolicy);
        request.addScope(() -> PortalHooks.enter(scope));
        Diagnostics.info("PORTAL_REQUEST","trace",scope.trace(),"pair",request.id,"owner",p.getUUID(),
                "target",target,"waypoint",request.waypoint);
    }
    @SubscribeEvent public static void placement(InitialPlacement event) {
        event.source = EmergencyFall.source(event.source, PortalHooks.active(), PlayerPortalTarget.distance(event.request.player));
        event.destination = PortalHooks.initialPlacement(event.destination);
    }
    @SubscribeEvent public static void prepare(PreparingDestination event) {
        var scope = PortalHooks.active();
        var r = event.request;
        if (!CitadelAccess.readyPortal(r.player, event.to, event.target)
                || event.resumed && (!PortalWeaponService.pendingAllowed(scope) || EmergencyHeat.rejectFire(r.player,r.stack))) {
            event.reject();
            return;
        }
        var resolved = PortalHooks.destination(event.to, event.target, event.destination, scope);
        if (!resolved.usable()) { event.reject(); return; }
        HeightCorrection.prepare(scope, event.target, event.from, event.source,
                PortalStyle.fromTier(r.gun.tier()), r.gun.tier().bypassesInterference());
        event.destination = resolved.placement();
        event.target = resolved.target();
    }
    @SubscribeEvent public static void ticketed(TicketedDestination event) {
        var scope = PortalHooks.active();
        if (scope == null || scope.heightRequest == null) return;
        try {
            if (event.rejected()) return;
            var placement = HeightCorrection.resolve((ServerLevel)event.portal.level(),event.placement,scope);
            if (placement == null) event.reject();
            else event.placement = placement;
        }
        finally { scope.heightRequest = null; }
    }
    @SubscribeEvent public static void history(RecordingHistory event) { event.entry = PortalHooks.history(event.entry); }
    @SubscribeEvent public static void account(SelectAccount event) {
        if (ModuleStore.supported(event.stack)) event.offer(ModuleOpeningAccount.INSTANCE);
    }
    @SubscribeEvent public static void charged(Charged event) {
        var r = event.request;
        var paid = event.receipt;
        PortalHooks.chargedReceipt(r.player, r.stack, paid.energy(), paid.fluid(),
                paid.additional().getOrDefault(ModuleOpeningAccount.OVERLOAD,0), PortalHooks.active().refundOverload);
    }
    @SubscribeEvent public static void ready(Ready event) {
        var scope = PortalHooks.active();
        if(scope!=null)BoundArrival.ready(event.destination,scope.boundEntity);
        EmergencyOpening.pairReady(scope);
        PortalWeaponService.deployed(scope);
        PortalAdvancements.created(scope);
    }
    @SubscribeEvent public static void emergencyAccepted(EmergencyAccepted event) {
        EmergencyService.accepted(event.request.player,event.request.stack);
    }
    @SubscribeEvent public static void finished(Finished event) {
        Diagnostics.info("PORTAL_OPEN_RESULT","pair",event.request.id,"owner",event.request.player.getUUID(),"opened",event.opened);
    }
    @SubscribeEvent public static void entering(Traversing event) {
        var entity = event.traveller;
        var source = event.source;
        if (!CitadelAccess.allowsPortal(entity,source) || !UniversePortalAccess.allowed(entity,source)
                || !PortalHooks.allowed(entity,source)) {
            event.reject();
            if (Diagnostics.isDetailed() && ((PortalAccess)(Object)source).rtaddon$logDenial(source.level().getGameTime()))
                Diagnostics.info("PORTAL_POLICY_BLOCKED","pair",source.pairId(),"entity",entity.getUUID());
            return;
        }
        event.addScope(() -> {
            var previous = PortalDecaySessions.enter(entity,source);
            return () -> PortalDecaySessions.exit(previous);
        });
    }
    @SubscribeEvent public static void traversed(Traversed event) {
        var source = event.source;
        var entity = event.traveller;
        RefundService.traversed(((ServerLevel)source.level()).getServer(),source.pairId());
        EmergencyHeat.traversed(entity,source,event.destination);
        UniverseBorders.traversed(entity,source,event.destination);
        if (entity instanceof ServerPlayer p) {
            PortalAdvancements.traversed(p,source,event.destination);
            TransitBonus.traversed(p,source,event.destination);
        }
        Diagnostics.info("PORTAL_TRAVERSED","pair",source.pairId(),"entity",entity.getUUID());
    }
    @SubscribeEvent public static void closing(Closing event) {
        if (event.reason == CloseReason.OWNER && event.closer instanceof ServerPlayer player) {
            var pair = event.endpoints.get(0).pairId();
            if (event.fullyFormed) PortalWeaponService.ownerClosing(event,player,pair);
            if (event.endpoints.stream().noneMatch(PortalWeaponService::trap))
                event.protectPeeks(() -> event.endpoints.stream().allMatch(UpgradePortals::antiCrush));
        }
    }
    @SubscribeEvent public static void closed(Closed event) {
        var portal = event.close.endpoints.get(0);
        // 【迁移】Retire the original unused receipt when 1.0.1 endpoints close safely.
        if (event.close.reason == CloseReason.LEGACY_1_0_1_MIGRATION) {
            PortalLedger.get(((ServerLevel)portal.level()).getServer()).retireLegacy(portal.pairId());
        } else {
            PortalHooks.closed(portal);
        }
    }
}

