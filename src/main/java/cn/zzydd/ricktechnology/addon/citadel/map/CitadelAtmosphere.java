package cn.zzydd.ricktechnology.addon.citadel.map;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterDimensionSpecialEffectsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = RickTechnologyAddon.ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class CitadelAtmosphere extends DimensionSpecialEffects {
    private static final Vec3 WHITE = new Vec3(1, 1, 1);

    private CitadelAtmosphere() {
        super(Float.NaN, false, SkyType.NONE, false, false);
    }

    @SubscribeEvent
    public static void registerEffects(RegisterDimensionSpecialEffectsEvent event) {
        event.register(CitadelDimension.ID, new CitadelAtmosphere());
    }

    @Override
    public Vec3 getBrightnessDependentFogColor(Vec3 biomeColor, float brightness) {
        return WHITE;
    }

    @Override
    public boolean isFoggyAt(int x, int z) {
        return false;
    }
}
