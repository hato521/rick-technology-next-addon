package cn.zzydd.ricktechnology.addon.weapon;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** RickTechnologyAddon registers these sprite sets; GrenadeExplosionVisuals creates the local
 * instances after the server's single impact packet. No particle is a damaging world entity. */
public final class GrenadeParticles {
    private static final DeferredRegister<net.minecraft.core.particles.ParticleType<?>> TYPES=
        DeferredRegister.create(ForgeRegistries.PARTICLE_TYPES,RickTechnologyAddon.ID);
    public static final RegistryObject<SimpleParticleType> FIRE_STAR=TYPES.register("fire_star",()->new SimpleParticleType(true));
    public static final RegistryObject<SimpleParticleType> FLARE=TYPES.register("custom_flare",()->new SimpleParticleType(true));
    public static final RegistryObject<SimpleParticleType> DEBRIS=TYPES.register("explosion_debris",()->new SimpleParticleType(true));
    public static final RegistryObject<SimpleParticleType> CLOUD=TYPES.register("custom_cloud",()->new SimpleParticleType(false));
    private GrenadeParticles(){}
    public static void register(IEventBus bus){TYPES.register(bus);}
}
