package cn.zzydd.ricktechnology.addon.citadel.map;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraft.world.level.dimension.LevelStem;
import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;

@Mod.EventBusSubscriber(modid = RickTechnologyAddon.ID)
public final class CitadelDimension {
    public static final ResourceLocation ID = new ResourceLocation(RickTechnologyAddon.ID, "citadel");
    public static final ResourceKey<Level> KEY = ResourceKey.create(Registries.DIMENSION, ID);

    private CitadelDimension() {}

    @SubscribeEvent
    public static void mount(ServerStartingEvent event) {
        var server = event.getServer();
        var registries = server.registryAccess();
        var type = registries.registryOrThrow(Registries.DIMENSION_TYPE).getHolderOrThrow(ResourceKey.create(Registries.DIMENSION_TYPE, ID));
        var biome = registries.registryOrThrow(Registries.BIOME).getHolderOrThrow(ResourceKey.create(Registries.BIOME, ID));
        WorldMountAdapter.mountFixed(server, KEY, new LevelStem(type, new CitadelChunkGenerator(biome)));
    }

    public static void clearWeather(Level level) {
        if (KEY.equals(level.dimension())) {
            level.setRainLevel(0);
            level.setThunderLevel(0);
        }
    }
}
