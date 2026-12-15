package cn.zzydd.ricktechnology.addon.weapon;

import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling;
import cn.zzydd.ricktechnology.addon.upgrade.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import java.util.*;

/** Runs within the transformed ItemStack fixture. Only inventory identity, time and prior accepted
 * fire-tick are supplied; this does not emulate projectile spawning, networking or a complete server.
 */
public final class WeaponLifecycleTest {
    private static final class World extends ServerLevel {
        long time;
        private World(){super(null,null,null,null,null,null,null,false,0,null,false,null);}
        @Override public long getGameTime(){return time;}
    }
    private static final class Player extends ServerPlayer {
        ItemStack held;boolean alive;
        private Player(){super(null,null,null);}
        @Override public boolean isAlive(){return alive;}
        @Override public boolean isSpectator(){return false;}
        @Override public UUID getUUID(){return new UUID(0,145);}
        @Override public ItemStack getItemInHand(InteractionHand hand){return hand==InteractionHand.MAIN_HAND?held:ItemStack.EMPTY;}
    }
    @SuppressWarnings("unchecked")
    public static void verify(ItemStack gun)throws Exception{
        var f=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");f.setAccessible(true);var unsafe=(sun.misc.Unsafe)f.get(null);
        var player=(Player)unsafe.allocateInstance(Player.class);player.alive=true;
        var world=(World)unsafe.allocateInstance(World.class);world.time=100;
        var server=(DedicatedServer)unsafe.allocateInstance(DedicatedServer.class);
        set(MinecraftServer.class,server,"levels",Map.of(Level.OVERWORLD,world));
        set(ServerPlayer.class,player,"server",server);
        PortalGunData.setFluid(gun,10,((PortalGunItem)gun.getItem()).tier());player.held=gun;
        var lastField=WeaponService.class.getDeclaredField("LAST_FIRED");lastField.setAccessible(true);
        var last=(Map<UUID,Long>)lastField.get(null);last.put(player.getUUID(),100L);
        try{
            WeaponService.input(player,true,-1);assert PortalFluidBilling.account(gun)==null;
            for (WeaponMode mode : List.of(WeaponMode.SINGLE, WeaponMode.BLAST)) {
                ModuleStore.setWeaponMode(gun,mode.id());
                WeaponService.input(player,true,0);
                assert PortalFluidBilling.account(gun)==null:"Integer attacks must not acquire a fractional lease";
                WeaponService.stop(player);
            }
            ModuleStore.setWeaponMode(gun,WeaponMode.LASER.id());
            for(int packet=0;packet<20;packet++){
                WeaponService.input(player,true,0);WeaponService.input(player,true,0);
                assert PortalFluidBilling.account(gun)!=null;
                WeaponService.input(player,false,0);assert PortalFluidBilling.account(gun)==null:"Repeated starts cannot leak a lease";
            }
            assert PortalGunData.fluid(gun)==10&&last.get(player.getUUID())==100:
                "STOP/START cannot clear the last accepted fire tick or bill repeated same-tick attacks";
            ModuleStore.setWeaponMode(gun,2);WeaponService.input(player,true,0);WeaponService.stop(player);
            ModuleStore.setWeaponMode(gun,0);WeaponService.input(player,true,0);WeaponService.stop(player);
            assert PortalGunData.fluid(gun)==10:"Changing shot shape does not bypass the accepted-tick guard";
            ModuleStore.setWeaponMode(gun,WeaponMode.LASER.id());
            var phase=PortalFluidBilling.begin(gun);WeaponService.input(player,true,0);WeaponService.stop(player);
            assert PortalFluidBilling.account(gun)==phase:"Stopping attacks must retain concurrent phase ownership";
            WeaponService.input(player,true,0);ItemStack copied=gun.copy();player.held=copied;
            assert PortalFluidBilling.account(copied)==null;
            WeaponService.tick(server);
            assert PortalFluidBilling.account(gun)==phase&&PortalFluidBilling.account(copied)==null:"Replacement stack stops the original session";
            PortalFluidBilling.finish(gun);assert PortalFluidBilling.account(gun)==null;
            player.held=gun;world.time=101;gun.getOrCreateTag().putLong(WeaponService.BLAST_UNTIL,200);
            WeaponService.input(player,true,0);WeaponService.tick(server);
            assert PortalGunData.fluid(gun)==10:"A new session must obey the persisted blast cooldown";
            WeaponService.modulesChanged(gun);assert PortalFluidBilling.account(gun)==null;
            assert gun.getTag().getLong(WeaponService.BLAST_UNTIL)==200:"Stopping/removing cannot clear blast cooldown";
            ModuleStore.setLethalEnabled(gun,false);
            WeaponService.input(player,true,0);
            assert PortalFluidBilling.account(gun)==null&&!WeaponService.blocksPortal(gun):"Disabled module restores portal input and cannot start an attack";
            assert WeaponService.blocksPortalCooldown(player,gun):"Master switch cannot bypass the persisted blast portal cooldown";
            ModuleStore.setLethalEnabled(gun,true);
            assert gun.getTag().getLong(WeaponService.BLAST_UNTIL)==200;
            gun.getOrCreateTag().remove(WeaponService.BLAST_UNTIL);gun.getOrCreateTag().putLong(WeaponService.NEXT,120);
            for(long now:new long[]{102,103,119}){
                world.time=now;WeaponService.input(player,true,0);WeaponService.tick(server);WeaponService.stop(player);
                assert PortalGunData.fluid(gun)==10:"Held ticks/restarts before cadence deadline cannot fire";
            }
            // A new ServerPlayer instance may reuse the same UUID. Old stop/logout callbacks must
            // neither release its account nor erase the accepted-tick spam guard.
            world.time=122;last.put(player.getUUID(),122L);WeaponService.input(player,true,0);
            var reconnected=(Player)unsafe.allocateInstance(Player.class);reconnected.alive=true;reconnected.held=gun.copy();
            set(ServerPlayer.class,reconnected,"server",server);
            try{
                WeaponService.input(reconnected,true,0);
                assert PortalFluidBilling.account(gun)==null&&PortalFluidBilling.account(reconnected.held)!=null:
                    "Replacing the player instance must finish the old gun account first";
                var current=PortalFluidBilling.account(reconnected.held);
                WeaponService.stop(player);WeaponService.logout(player);
                assert PortalFluidBilling.account(reconnected.held)==current&&Long.valueOf(122).equals(last.get(player.getUUID())):
                    "A stale stop/logout must preserve the reconnected session and accepted-tick guard";
            }finally{WeaponService.logout(reconnected);}
            assert PortalFluidBilling.account(reconnected.held)==null&&!last.containsKey(player.getUUID()):
                "The current player's own logout still clears its session, fuel lease and tick guard";
            player.alive=false;WeaponService.input(player,true,0);assert PortalFluidBilling.account(gun)==null;
        }finally{WeaponService.logout(player);PortalFluidBilling.finish(gun);}
        System.out.println("PASS transformed weapon lifetime: invalid hand, repeated start lease dedupe, same-tick STOP/START/mode rejection, held cadence deadline, shared phase ownership, exact stack identity, persisted blast cooldown, module/death stop, reconnect account replacement and stale-instance stop/logout protection");
    }
    private static void set(Class<?> owner,Object instance,String name,Object value)throws Exception{
        var f=owner.getDeclaredField(name);f.setAccessible(true);f.set(instance,value);
    }
}
