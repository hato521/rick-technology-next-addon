package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Linked: UniverseEnvironment/UniverseGravity. Constant work in existing entity ticks; never scan a world. */
@Mod.EventBusSubscriber(modid = RickTechnologyAddon.ID)
public final class UniverseEnvironmentEvents {
    private UniverseEnvironmentEvents() {}
    @SubscribeEvent public static void livingTick(LivingEvent.LivingTickEvent event) {
        LivingEntity entity = event.getEntity();
        if (!entity.level().isClientSide)
            UniverseGravity.update(entity, UniverseEnvironment.traits(entity.level()).gravityMultiplier());
    }
    @SubscribeEvent public static void joined(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide && event.getEntity() instanceof LivingEntity entity)
            UniverseGravity.update(entity, UniverseEnvironment.traits(event.getLevel()).gravityMultiplier());
    }
    @SubscribeEvent public static void left(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide && event.getEntity() instanceof LivingEntity entity)
            UniverseGravity.remove(entity);
    }
    @SubscribeEvent public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) UniverseEnvironment.unload(level);
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) { UniverseEnvironment.stopped(event.getServer()); }
}
