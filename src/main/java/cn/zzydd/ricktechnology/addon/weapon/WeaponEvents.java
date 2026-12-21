package cn.zzydd.ricktechnology.addon.weapon;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.server.RefundService;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.*;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingEquipmentChangeEvent;
import net.minecraftforge.fml.common.Mod;

/** Linked to WeaponService: hold lifetime and vanilla melee/mining exclusion.
 * PortalWeaponService receives owner death/logout/dimension/stop events, never an attack scope.
 */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,bus=Mod.EventBusSubscriber.Bus.FORGE)
public final class WeaponEvents {
    /** 预装枪可能没走升级菜单。首个扣液快照会换掉客户端栈，WeaponInput 和 WeaponPresentation
     * 需要在开火前就能认出同一把枪，不能按物品类型或槽位忽略真实换枪。 */
    @SubscribeEvent public static void equipLaser(LivingEquipmentChangeEvent event) {
        if(event.getSlot()!=EquipmentSlot.MAINHAND || !(event.getEntity() instanceof ServerPlayer player))return;
        var gun=player.getMainHandItem();
        if(!gun.hasTag() || gun.getTag().hasUUID(RefundService.GUN_ID))return;
        if(ModuleStore.lethalActive(gun) && ModuleStore.weaponMode(gun)==WeaponMode.LASER.id())
            RefundService.identify(gun);
    }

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
