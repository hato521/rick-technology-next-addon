/** 联动：RickTechnologyAddon 注册、PortalBullet 实体、client/PortalBulletRenderer 渲染、WeaponService 发射。 */
package cn.zzydd.ricktechnology.addon.weapon;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.phase.VoidState;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class WeaponProjectiles {
    // Client registration is supplied by GrenadeFlightTrail after sprite providers are ready.
    // Keep common entity code free of Minecraft/client class references on dedicated servers.
    public static java.util.function.BiConsumer<PortalBullet,net.minecraft.world.phys.Vec3> clientFlight=(bullet,start)->{};
    private static final DeferredRegister<EntityType<?>> TYPES=DeferredRegister.create(ForgeRegistries.ENTITY_TYPES,RickTechnologyAddon.ID);
    public static final RegistryObject<EntityType<PortalBullet>> BULLET=TYPES.register("portal_bullet",()->EntityType.Builder
        .<PortalBullet>of(PortalBullet::new,MobCategory.MISC).sized(BulletBallistics.SINGLE_SIZE,BulletBallistics.SINGLE_SIZE).clientTrackingRange(12).updateInterval(1)
        .build(RickTechnologyAddon.ID+":portal_bullet"));
    private WeaponProjectiles(){}
    public static void register(IEventBus bus){TYPES.register(bus);}
    public static PortalBullet fire(ServerPlayer shooter,boolean blast){
        return fire(shooter,InteractionHand.MAIN_HAND,blast);
    }
    public static PortalBullet fire(ServerPlayer shooter,InteractionHand hand,boolean blast){
        PortalBullet bullet=new PortalBullet(BULLET.get(),shooter.level());
        bullet.configure(shooter,hand,blast,VoidState.active(shooter));
        if(!shooter.serverLevel().addFreshEntity(bullet))bullet.discard();
        return bullet;
    }
}
