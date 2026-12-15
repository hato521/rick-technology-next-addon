package cn.zzydd.ricktechnology.addon.citadel;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.citadel.map.CitadelMap;
import cn.zzydd.ricktechnology.addon.citadel.resident.CitadelResidents;
import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradeOffers;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.IdentityHashMap;
import java.util.Map;

@Mod.EventBusSubscriber(modid = RickTechnologyAddon.ID)
public final class CitadelEvents {
    private static final Map<MinecraftServer, Boolean> AVAILABLE = new IdentityHashMap<>();

    private CitadelEvents() {}

    public static void registerResidents(IEventBus modBus) {
        CitadelResidents.bind(CitadelAccess.KEY, (level, position) -> CitadelMap.district(position),
            level -> CitadelAccess.open(level.getServer()), CitadelTrading::open);
        CitadelResidents.register(modBus);
    }

    @SubscribeEvent public static void started(ServerStartedEvent event) {
        try { CitadelTradeOffers.validateCatalog(); }
        catch (RuntimeException error) { Diagnostics.error("CITADEL_TRADE_CATALOG_INVALID", error); }
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) { AVAILABLE.remove(event.getServer()); }

    @SubscribeEvent public static void joined(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player)
            AddonNetwork.send(player, new AddonNetwork.CitadelAvailability(CitadelAccess.open(player.server)));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST) public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer().overworld() == null) return;
        MinecraftServer server = event.getServer();
        boolean open = CitadelAccess.open(server);
        if (!Boolean.valueOf(open).equals(AVAILABLE.put(server, open))) {
            var packet = new AddonNetwork.CitadelAvailability(open);
            for (ServerPlayer player : server.getPlayerList().getPlayers()) AddonNetwork.send(player, packet);
        }
        var city = server.getLevel(CitadelAccess.KEY);
        if (city == null) return;
        for (ServerPlayer player : city.players()) CitadelAccess.recallIfOutside(city, player);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST) public static void travel(EntityTravelToDimensionEvent event) {
        if (!CitadelAccess.admits(event.getEntity(), event.getDimension())) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST) public static void breakBlock(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof net.minecraft.server.level.ServerLevel level && CitadelAccess.isCitadel(level.dimension()))
            event.setExpToDrop(0);
    }
}
