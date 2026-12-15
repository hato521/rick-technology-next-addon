package cn.zzydd.ricktechnology.addon.weapon;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.*;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.fml.common.Mod;

/** Linked to WeaponService: hold lifetime and vanilla melee/mining exclusion.
 * PortalWeaponService receives owner death/logout/dimension/stop events, never an attack scope.
 */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,bus=Mod.EventBusSubscriber.Bus.FORGE)
public final class WeaponEvents {
    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent e){if(e.phase==TickEvent.Phase.END)WeaponService.tick(e.getServer());}
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){if(e.getEntity() instanceof ServerPlayer p){PortalWeaponService.ownerLeft(p);WeaponService.logout(p);}}
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent e){if(e.getEntity() instanceof ServerPlayer p){PortalWeaponService.ownerLeft(p);WeaponService.stop(p);}}
    @SubscribeEvent public static void death(LivingDeathEvent e){
        if(e.getEntity() instanceof ServerPlayer p){PortalWeaponService.ownerLeft(p);WeaponService.stop(p);}
    }
    @SubscribeEvent public static void stopping(ServerStoppingEvent e){PortalWeaponService.stopping(e.getServer());WeaponService.shutdown(e.getServer());}
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void melee(AttackEntityEvent e){if(WeaponService.locked(e.getEntity().getMainHandItem()))e.setCanceled(true);}
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void mining(PlayerInteractEvent.LeftClickBlock e){if(WeaponService.locked(e.getItemStack()))e.setCanceled(true);}
}
