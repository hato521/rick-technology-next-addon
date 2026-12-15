package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.mcmod.rick_technology.api.PortalReferencesChanged;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.*;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Event routing only; lifecycle and mutations are owned by UniverseRuntime/UniverseTransitions. */
@Mod.EventBusSubscriber(modid = RickTechnologyAddon.ID)
public final class UniverseEvents {
    private UniverseEvents() {}
    @SubscribeEvent public static void commands(net.minecraftforge.event.RegisterCommandsEvent e) {
        cn.zzydd.ricktechnology.addon.parallel.terrain.MacroLocate.register(e.getDispatcher());
    }
    @SubscribeEvent public static void started(ServerStartedEvent e) { UniverseRuntime.get(e.getServer()); }
    @SubscribeEvent public static void permissions(net.minecraftforge.event.entity.player.PermissionsChangedEvent event) {
        // Vanilla OP changes can happen while a management tab is already open.
        if (event.getEntity() instanceof ServerPlayer player && (event.getOldLevel() >= 2) != (event.getNewLevel() >= 2))
            cn.zzydd.ricktechnology.addon.network.UniverseNetwork.refreshPanel(player);
    }
    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent e) {
        if (e.phase == TickEvent.Phase.END && e.getServer().overworld() != null) {
            ParallelRecovery.tick(e.getServer());
            ParallelEndAdmission.tick(e.getServer());
            UniverseLogin.tick(e.getServer());
            cn.zzydd.ricktechnology.addon.parallel.structure.ParallelLocate.tick(e.getServer());
            UniverseRuntime.get(e.getServer()).tick();
        }
    }
    @SubscribeEvent public static void stopping(ServerStoppingEvent e) { cn.zzydd.ricktechnology.addon.parallel.structure.ParallelLocate.clear(e.getServer()); UniverseLogin.stopping(e.getServer()); UniverseRuntime.stopping(e.getServer()); }
    @SubscribeEvent public static void stopped(ServerStoppedEvent e) { UniverseRuntime.stopped(e.getServer()); PortalDecaySessions.clear(); }
    @SubscribeEvent public static void referencesChanged(PortalReferencesChanged event) {
        UniverseRuntime.get(event.player.server).playerChanged(event.player, true);
    }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent e) {
        if (e.getEntity() instanceof ServerPlayer player) UniverseTransitions.loggedIn(player);
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e) {
        if (e.getEntity() instanceof ServerPlayer player) UniverseTransitions.loggedOut(player);
    }
    @SubscribeEvent public static void clone(PlayerEvent.Clone e) {
        if (e.getOriginal() instanceof ServerPlayer original && e.getEntity() instanceof ServerPlayer replacement)
            UniverseTransitions.clone(original, replacement);
    }
    @SubscribeEvent public static void respawn(PlayerEvent.PlayerRespawnEvent e) {
        if (e.getEntity() instanceof ServerPlayer player) UniverseTransitions.respawned(player);
    }
    @SubscribeEvent public static void joined(EntityJoinLevelEvent e) {
        if (e.getEntity() instanceof PortalEntity portal && e.getLevel() instanceof ServerLevel level && level.getServer().overworld() != null)
            UniverseRuntime.get(level.getServer()).portalAdded(portal);
    }
    @SubscribeEvent public static void left(EntityLeaveLevelEvent e) {
        if (e.getEntity() instanceof PortalEntity portal && e.getLevel() instanceof ServerLevel level && level.getServer().overworld() != null) {
            UniverseRuntime.get(level.getServer()).portalRemoved(portal);
        }
    }
}
