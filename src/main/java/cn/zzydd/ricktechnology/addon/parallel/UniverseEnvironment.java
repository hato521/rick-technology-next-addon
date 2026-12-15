package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ServerLevelData;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Linked: UniverseEvents.tick; UniverseEnvironmentEvents; Parallel*Environment/Time Mixins.
 * No scans of chunks/entities, no block reads, no world loads. The server cache is bounded by mounted levels
 * and is removed on unload/stopped; client state contains only the most recently authenticated dimension.
 */
public final class UniverseEnvironment {
    private static final Map<ServerLevel, UniverseTraits> SERVER = new ConcurrentHashMap<>();
    private record ClientTraits(ResourceLocation dimension, UniverseTraits traits) {}
    private static volatile ClientTraits client;
    private UniverseEnvironment() {}

    public static UniverseTraits traits(Level level) {
        if (level == null) return UniverseTraits.legacy();
        ResourceLocation dimension = level.dimension().location();
        // Extremely common native-world path: no UUID parsing, array allocation, registry or catalog access.
        if (!dimension.getNamespace().equals("rick_technology_addon") || !dimension.getPath().endsWith("/overworld"))
            return UniverseTraits.legacy();
        if (level.isClientSide) {
            ClientTraits state = client;
            return state != null && state.dimension().equals(level.dimension().location())
                ? state.traits() : UniverseTraits.legacy();
        }
        if (!(level instanceof ServerLevel serverLevel) || !WorldMountAdapter.owns(serverLevel)) return UniverseTraits.legacy();
        // Never query live SavedData from a rendering/worldgen worker or a not-yet-installed constructor.
        if (!serverLevel.getServer().isSameThread()) return UniverseTraits.legacy();
        UniverseTraits found = SERVER.get(serverLevel);
        if (found != null) return found;
        UniverseCatalog.Entry entry = UniverseRuntime.entry(serverLevel);
        if (entry == null) return UniverseTraits.legacy();
        found = entry.traits();
        SERVER.put(serverLevel, found);
        if (found.initialized()) Diagnostics.info("PARALLEL_ENVIRONMENT_READY",
            "dimension", level.dimension().location(), "traits", found.description(),
            "calendar", "local_dayTime", "gameTime", "vanilla", "gravity", found.gravityMultiplier());
        return found;
    }

    /** Called on the normal server tick; touching metadata only, not enumerating inhabitants. */
    public static void tick(MinecraftServer server) {
        WorldMountAdapter.requireServerThread(server);
        for (ServerLevel level : server.getAllLevels())
            if (WorldMountAdapter.owns(level) && UniverseDimension.of(level) == UniverseDimension.OVERWORLD) traits(level);
    }
    public static void unload(ServerLevel level) { SERVER.remove(level); }
    public static void stopped(MinecraftServer server) { SERVER.keySet().removeIf(level -> level.getServer() == server); }

    /** UniverseNetwork's authenticated S2C entry payload supplies the same saved traits used by the server. */
    public static void acceptClient(ResourceLocation dimension, UniverseTraits traits) {
        client = dimension != null && dimension.getNamespace().equals("rick_technology_addon")
            && UniverseDimension.of(dimension) == UniverseDimension.OVERWORLD
            && traits != null && traits.initialized() ? new ClientTraits(dimension, traits) : null;
    }
    public static void clearClient() { client = null; }
    public static long solarTime(Level level, long calendarTime) {
        return UniverseEnvironmentRules.solarTime(traits(level).time(), calendarTime);
    }
    public static long nextDayTime(Level level, long vanillaNext) {
        return UniverseEnvironmentRules.nextDayTime(traits(level).time(), vanillaNext, level.getGameTime());
    }
    public static int fixedMoonPhase(Level level) { return traits(level).fixedMoonPhase(); }

    /**
     * Invoked after vanilla captures the previous raining flag, before its weather calculation.
     * Keeping vanilla interpolation/broadcasts avoids instant flashes and global weather packets.
     * Refresh only near expiry or after a command, not a periodic disk/NBT write.
     */
    public static void weather(ServerLevel level) {
        UniverseTraits.Weather weather = traits(level).weather();
        if (weather == UniverseTraits.Weather.NORMAL) return;
        ServerLevelData data = (ServerLevelData)level.getLevelData();
        boolean rain = weather != UniverseTraits.Weather.CLEAR;
        boolean thunder = weather == UniverseTraits.Weather.THUNDER;
        if (!UniverseEnvironmentRules.weatherNeedsRefresh(weather, data.isRaining(), data.isThundering(),
                data.getClearWeatherTime(), data.getRainTime(), data.getThunderTime())) return;
        level.setWeatherParameters(rain ? 0 : 6000, 6000, rain, thunder);
    }
    public static boolean fixedWeather(ServerLevel level) { return traits(level).weather() != UniverseTraits.Weather.NORMAL; }
    public static boolean blocksSleep(Level level) { return traits(level).eternalNight(); }
}
