package cn.zzydd.ricktechnology.addon.portal;

import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import cn.zzydd.mcmod.rick_technology.api.PortalFire;
import cn.zzydd.mcmod.rick_technology.api.WaypointNoteAccess;
import cn.zzydd.ricktechnology.addon.network.UniverseNetwork;
import cn.zzydd.ricktechnology.addon.network.UniverseSelectionPolicy;
import net.minecraft.network.chat.Component;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.*;
import cn.zzydd.mcmod.rick_technology.item.gun.*;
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

    /** 本体纸条只携带固定地址。按真实 UUID 查询目录，不能用可复用的显示号挂载或重建世界。 */
    @SubscribeEvent public static void note(WaypointNoteAccess event) {
        var player = event.player;
        var gun = player.getItemInHand(event.hand);
        var dimension = event.dimension;
        // 缺失先于个人使用资格。只读纸条不广播目录、不授予到访，也不唤醒休眠世界。
        boolean parallel = UniverseTravel.isParallel(dimension);
        var catalog = parallel ? UniverseCatalog.get(player.server) : null;
        var entry = parallel ? catalog.forDimension(dimension).orElse(null) : null;
        if (parallel && (entry == null || !entry.exists())) {
            event.missing(Component.translatable("message.rick_technology_addon.universe.missing"));
            return;
        }
        if (event.action == WaypointNoteAccess.Action.READ) return;
        if (WeaponService.locked(gun)) {
            event.reject(Component.translatable("message.rick_technology_addon.weapon_locked"));
            return;
        }
        if (CitadelAccess.isCitadel(dimension)) {
            if (!CitadelAccess.admits(player,CitadelAccess.KEY))
                event.reject(Component.translatable("message.rick_technology_addon.citadel.closed"));
            else event.describe("","dimension.rick_technology_addon.citadel");
            return;
        }
        if (UniverseTravel.isDiscovery(dimension)) {
            event.reject(Component.translatable("message.rick_technology_addon.universe.invalid_address"));
            return;
        }
        if (!parallel) return;
        var child = UniverseDimension.of(dimension);
        String error = UniverseSelectionPolicy.error(entry,child.ordinal(),
                UniverseNetwork.visitedMask(catalog,player.getUUID(),entry.id()));
        if (error == null && !dimension.equals(entry.dimension(child))) error = "invalid_address";
        if (error == null && event.action != WaypointNoteAccess.Action.PRINT)
            error = UniverseTravel.accessError(player,gun,dimension,catalog);
        if (error != null) {
            event.reject(Component.translatable("message.rick_technology_addon.universe." +
                    error.toLowerCase(java.util.Locale.ROOT)));
            return;
        }
        event.describe(entry.address(),"gui.rick_technology_addon.universe.dimension." + child.suffix());
        if (event.action != WaypointNoteAccess.Action.PRINT) UniverseNetwork.noteName(player,entry);
    }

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
        if (event.rejected() || !event.current()) return;
        if (!EmergencyService.offer(event) && event.hand != null)
            ServerRuntime.get(event.player.server).selections.offer(event);
        // Consume the one-shot selection before heat, and heat before ordinary cooldown.
        if (event.hand != null && !event.rejected() && event.current() && EmergencyHeat.rejectFire(event.player,event.stack))
            event.reject();
    }
    @SubscribeEvent public static void route(PortalFire.Route event) {
        event.append((target, callback, next) -> UniverseTravel.open(event, target, callback, next));
    }
    @SubscribeEvent public static void validate(PortalFire.Revalidate event) {
        var request = event.request;
        event.current = EmergencyService.asyncTarget(request, SelectionService.asyncValidationTarget(request,
                UniverseTravel.asyncTarget(request, event.current)));
    }
    // The authoritative result carries the winning shot through cold preparation. A cancelled
    // marker cannot replace a later action or swallow a native resource/provider explanation.
    @SubscribeEvent public static void result(PortalFire.Result event) {
        if (event.handled || event.request == null || !event.request.current()) return;
        if (event.reason != PortalFire.Reason.DENIED && event.reason != PortalFire.Reason.FAILED) return;
        if (SelectionService.suppressNativeFailure(event.request.source)) event.suppressGenericFailure();
    }
    @SubscribeEvent public static void request(Requested request) {
        var p = request.player;
        var stack = request.stack;
        var target = CitadelAccess.redirect(request.target);
        // The native target remains the async validation baseline. Resolve only the ordinary trip
        // home; explicit emergency, entity, ping and Citadel destinations keep their own routes.
        if (request.panel && !request.emergency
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
        if (WeaponService.blocksPortal(stack) || WeaponService.blocksPortalCooldown(p,stack)) {
            request.reject();
            return;
        }
        if (CitadelAccess.isCitadel(target.dimension()) && !CitadelAccess.checkPortal(p,CitadelAccess.KEY)) {
            citadelRefusal(request);
            request.reject();
            return;
        }
        var scope = PortalHooks.opening(request, target);
        // No inference from equal coordinates. Only the winning panel or pinned point owns a photo.
        if (request.emergency) request.waypoint = EmergencyService.waypoint(request, target);
        else if (!request.panel || !target.equals(request.selected)) request.waypoint = null;
        request.target = target;
        scope.pair = request.id;
        if (!UniverseTravel.reserveOpening(request, scope)) {
            request.reject();
            return;
        }
        request.addScope(UpgradePower::enterCostPolicy);
        request.addScope(() -> PortalHooks.enter(scope));
        Diagnostics.info("PORTAL_REQUEST","trace",scope.trace(),"pair",request.id,"owner",p.getUUID(),
                "target",target,"waypoint",request.waypoint);
    }
    private static void citadelRefusal(Requested request) {
        // checkPortal already displayed the rejection, but the ordinary resource gate still owns sound.
        request.feedbackHandled();
        FailureFeedback.sound(request.player, request.stack, "citadel_closed");
    }
    @SubscribeEvent public static void placement(InitialPlacement event) {
        event.source = EmergencyFall.source(event.source, PortalHooks.active(), PlayerPortalTarget.distance(event.request.player));
        event.destination = PortalHooks.initialPlacement(event.destination);
    }
    @SubscribeEvent public static void prepare(PreparingDestination event) {
        var scope = PortalHooks.active();
        var r = event.request;
        if (!CitadelAccess.readyPortal(r.player, event.to, event.target)) {
            if (!CitadelAccess.admits(r.player, event.to.dimension())) citadelRefusal(r);
            event.reject();
            return;
        }
        if (event.resumed && !PortalWeaponService.pendingAllowed(scope)) { event.reject(); return; }
        if (event.resumed && EmergencyHeat.rejectFire(r.player,r.stack)) {
            r.feedbackHandled();
            event.reject();
            return;
        }
        var resolved = PortalHooks.destination(event.to, event.target, event.destination, scope);
        if (!resolved.usable()) { event.reject(); return; }
        HeightCorrection.prepare(scope, event.target);
        event.destination = resolved.placement();
        event.target = resolved.target();
    }
    @SubscribeEvent public static void ticketed(TicketedDestination event) {
        var scope = PortalHooks.active();
        if (scope == null) return;
        // 第三方先认领了整笔收费时，不能用不支持附属报价的账户建首门或紧急门。
        if (scope.foreignAccount) event.reject();
        if (scope.heightTarget == null) return;
        try {
            if (event.rejected()) return;
            var placement = HeightCorrection.resolve((ServerLevel)event.portal.level(),event.placement,scope);
            if (placement == null) event.reject();
            else event.placement = placement;
        }
        finally { scope.heightTarget = null; }
    }
    @SubscribeEvent public static void history(RecordingHistory event) { event.entry = PortalHooks.history(event.entry); }
    @SubscribeEvent public static void account(SelectAccount event) {
        if (!ModuleStore.supported(event.stack)) return;
        event.offer(ModuleOpeningAccount.INSTANCE);
        var scope = PortalHooks.active();
        if (scope != null && scope.gun == event.stack && (scope.openingUses > 1 || scope.metadata.getBoolean("emergency"))
                && event.account() != ModuleOpeningAccount.INSTANCE) scope.foreignAccount = true;
    }
    @SubscribeEvent public static void charged(Charged event) {
        var r = event.request;
        var paid = event.receipt;
        var scope = PortalHooks.active();
        if (scope == null || scope.gun != r.stack || !r.id.equals(scope.pair)) return;
        if ((scope.openingUses > 1 || scope.metadata.getBoolean("emergency")) && scope.debit != paid) return;
        int reserve = paid.additional().getOrDefault(ModuleOpeningAccount.OVERLOAD,0);
        if (scope.openingUniverse != null && !UniverseTravel.settleOpening(scope, paid, reserve)) return;
        PortalHooks.chargedReceipt(r.player, r.stack, paid.energy(), paid.fluid(), reserve, scope.refundOverload);
        if (scope.openingUniverse != null) {
            String key = scope.fuelCost > 0 ? "opening_fuel" : "opening_paid";
            UniverseRuntime.notify(r.player, Component.translatable("message.rick_technology_addon.universe."+key,
                paid.fluid()+reserve, paid.energy(), scope.openingUses-1), true);
        } else if (scope.emergencyQuote > 0) {
            Diagnostics.info("EMERGENCY_CHARGED", "pair", r.id, "gun", RefundService.identify(r.stack),
                "quote", scope.emergencyQuote, "spent", paid.fluid()+reserve, "energy", paid.energy(), "reserve", reserve);
            UniverseRuntime.notify(r.player, Component.translatable("message.rick_technology_addon.emergency.heat_charge",
                scope.emergencyQuote, paid.fluid()+reserve, paid.energy()), true);
        }
    }
    @SubscribeEvent public static void ready(Ready event) {
        var scope = PortalHooks.active();
        // BoundPlacement already chose one position. Only the actual destination can still
        // overlap the selected entity. No new lookup ticket, retargeting or travel receipt.
        if (scope != null && scope.boundEntity != null && event.protectInitialOverlap(scope.boundEntity))
            Diagnostics.debug("BOUND_ARRIVAL_ARMED", "pair", event.destination.pairId(), "entity", scope.boundEntity);
        EmergencyOpening.pairReady(scope);
        PortalWeaponService.deployed(scope);
        PortalAdvancements.created(scope);
    }
    @SubscribeEvent public static void emergencyAccepted(EmergencyAccepted event) {
        EmergencyService.accepted(event.request);
    }
    @SubscribeEvent public static void finished(Finished event) {
        UniverseTravel.finished(event.request);
        Diagnostics.info("PORTAL_OPEN_RESULT","pair",event.request.id,"owner",event.request.player.getUUID(),"opened",event.opened,"reason",event.reason);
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
        for (var endpoint : event.endpoints) {
            if (PortalWeaponService.trap(endpoint)) {
                PortalWeaponService.closing(event);
                return;
            }
        }
        // Passive ordinary closes still honor the original gun's live guard at impact.
        event.protectFromSeverance(UpgradePortals::protectsFromSeverance);
        if (event.reason == CloseReason.OWNER && event.closer instanceof ServerPlayer)
            event.protectPeeks(() -> event.endpoints.stream().allMatch(UpgradePortals::antiCrush));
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

