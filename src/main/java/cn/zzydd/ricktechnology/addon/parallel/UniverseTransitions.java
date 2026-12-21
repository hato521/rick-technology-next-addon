package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import cn.zzydd.ricktechnology.addon.network.UniverseNetwork;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import java.util.IdentityHashMap;
import java.util.Map;

/** Observe actual migration once, including nested vanilla overloads; never restore inventory snapshots. */
public final class UniverseTransitions {
    private static final Map<ServerPlayer, Attempt> ACTIVE = new IdentityHashMap<>();
    public record Attempt(ResourceLocation from, ExpeditionService.Prepared snapshot, NativeReturnPoints.Point departure) {}
    private UniverseTransitions() {}
    public static Attempt before(ServerPlayer player, ServerLevel destination) {
        if (ACTIVE.containsKey(player)) return null;
        ResourceLocation from = player.level().dimension().location();
        if (from.equals(destination.dimension().location())) return null;
        if (WorldMountAdapter.id(from) == null && WorldMountAdapter.id(destination) == null
            && !CitadelAccess.isCitadel(from) && !CitadelAccess.isCitadel(destination.dimension())) return null;
        UniverseRespawns.capture(player);
        cn.zzydd.ricktechnology.addon.citadel.CitadelPlayerLocation.remember(player);
        boolean departure = settlementPoint(player, from) && WorldMountAdapter.id(destination) != null;
        ExpeditionService.Prepared snapshot = departure && !ExpeditionService.active(player) ? ExpeditionService.prepare(player) : null;
        var point = new NativeReturnPoints.Point(from, player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot());
        Attempt attempt = new Attempt(from, snapshot, point); ACTIVE.put(player, attempt); return attempt;
    }
    public static void after(ServerPlayer original, ServerPlayer arrived, Attempt attempt) {
        if (attempt == null) return;
        if (!ACTIVE.remove(original, attempt)) return;
        // Personal service travel confirms the actual destination registration before
        // consuming its price. Never retire the trip on a failed join or recovery move.
        if (cn.zzydd.mcmod.rick_technology.portal.PortalPairService.awaitingPersonalArrival(original)) return;
        if (arrived == null || attempt.from().equals(arrived.level().dimension().location())) return;
        // Entity's support-block cache contains coordinates from the departed world. Vanilla's
        // onGround setter clears it; the next normal movement recalculates destination support.
        arrived.setOnGround(false);
        UniverseRespawns.arrived(arrived);
        var universe=WorldMountAdapter.id(arrived.level());
        if (universe != null && settlementPoint(arrived, attempt.from())) {
            if (NativeReturnPoints.nativeDimension(attempt.from()))
                NativeReturnPoints.departed(cn.zzydd.ricktechnology.addon.compat.EntityIdentity.data(arrived), attempt.departure());
            if (ExpeditionService.confirm(arrived, attempt.snapshot()))
                NativeReturnPoints.expedition(cn.zzydd.ricktechnology.addon.compat.EntityIdentity.data(arrived),
                        attempt.departure(), external(arrived, attempt.from()));
        } else if (WorldMountAdapter.id(attempt.from()) != null && settlementPoint(arrived, arrived.level().dimension().location())) {
            var destination=arrived.level().dimension().location();
            // 海关也接收三维资料。先取本次远征的凭据，结算会清账。登录、复活清账不走授点分支。
            var trip=ExpeditionService.record(arrived);
            boolean active=trip.active();
            boolean home=NativeReturnPoints.nativeDimension(destination)||external(arrived,destination);
            boolean surveyed=trip.surveyed();
            if(settle(arrived)&&active){
                if(home)cn.zzydd.ricktechnology.addon.advancement.AddonAdvancement.RETURN.award(arrived);
                cn.zzydd.ricktechnology.addon.research.Research.returned(arrived,home,surveyed);
            }
        }
        // Linked: the last genuinely reached dimension completes this expedition criterion.
        if(universe!=null&&WorldMountAdapter.owns(arrived.serverLevel())) {
            var child=UniverseDimension.of(arrived.level());
            if(child!=null)ExpeditionService.visited(arrived,universe,child);
        }
        UniverseRuntime.get(arrived.server).entered(arrived);
        presentation(arrived);
    }
    public static void loggedIn(ServerPlayer player) {
        UniverseRuntime.get(player.server).removeDeletedWaypoints(player);
        UniverseRespawns.loggedIn(player);
        if (settlementPoint(player, player.level().dimension().location())) settle(player);
        UniverseRuntime.get(player.server).entered(player);
        presentation(player);
    }
    public static void loggedOut(ServerPlayer player) {
        UniverseTravel.forget(player); ACTIVE.remove(player);
        UniverseRespawns.forget(player);
        UniversePortals.forget(player);
    }
    /** PlayerList.remove calls this after all logout event handlers and immediately before saving. */
    public static void beforeLogoutSave(ServerPlayer player) {
        UniverseRespawns.capture(player);
        ResourceLocation dimension = player.level().dimension().location();
        if (NativeReturnPoints.nativeDimension(dimension)) NativeReturnPoints.loggedOut(cn.zzydd.ricktechnology.addon.compat.EntityIdentity.data(player),
            new NativeReturnPoints.Point(dimension, player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot()));
        UniverseRuntime.get(player.server).playerChanged(player, false);
    }
    public static void clone(ServerPlayer original, ServerPlayer replacement) {
        ExpeditionService.copyOnClone(original, replacement);
        NativeReturnPoints.copyTo(cn.zzydd.ricktechnology.addon.compat.EntityIdentity.data(original), cn.zzydd.ricktechnology.addon.compat.EntityIdentity.data(replacement));
        UniverseRespawns.copyTo(cn.zzydd.ricktechnology.addon.compat.EntityIdentity.data(original), cn.zzydd.ricktechnology.addon.compat.EntityIdentity.data(replacement));
    }
    public static void respawned(ServerPlayer player) {
        UniverseRespawns.arrived(player);
        if (settlementPoint(player, player.level().dimension().location())) settle(player);
        UniverseRuntime.get(player.server).entered(player);
        presentation(player);
    }
    private static void presentation(ServerPlayer player) {
        cn.zzydd.ricktechnology.addon.network.UniverseNetwork.enter(player);
        UniverseBorders.sync(player, player.serverLevel());
    }
    private static boolean external(ServerPlayer player, ResourceLocation dimension) {
        return cn.zzydd.ricktechnology.addon.compat.BtcEmergencyBridge.available(player.server)
                && cn.zzydd.mcmod.rick_technology.api.RickTechnologyApi.isExternalDimension(dimension);
    }
    private static boolean settlementPoint(ServerPlayer player, ResourceLocation dimension) {
        return NativeReturnPoints.nativeDimension(dimension) || CitadelAccess.isCitadel(dimension) || external(player, dimension);
    }
    private static boolean settle(ServerPlayer player) {
        try {
            var result = ExpeditionService.settle(player, UniverseRuntime.options());
            if (result.saved()!=null) UniverseNetwork.toast(player, Component.translatable("message.rt.customs.saved",UniverseNetwork.noticeName(result.saved())), true);
            if (!result.receipts().isEmpty()) UniverseNetwork.decay(player, result.receipts());
            return !result.skipped();
        } catch (RuntimeException failure) {
            ExpeditionService.abandon(player);
            Diagnostics.error("EXPEDITION_RETURN_FAILED", failure, "player", player.getUUID());
            return false;
        }
    }
}
