package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.ricktechnology.addon.config.*;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.*;
import java.lang.reflect.Field;
import java.nio.file.*;
import java.util.*;

/** Uses the same actual transformed stack/Inventory save hooks as ModuleInventoryRuntimeTest. */
public final class CarriedContainerRuntimeTest {
    public static void verify(ServerPlayer player,PortalGunItem gunItem,Item module,Field tick)throws Exception {
        ModuleClock.clear();player.getInventory().clearContent();
        Field config=AddonConfig.class.getDeclaredField("current");config.setAccessible(true);
        Object previous=config.get(null);var defaults=AddonConfigFile.DEFAULTS;
        config.set(null,new AddonConfigFile.Settings(false,256,15,20,Set.of(),defaults.emergencyChunkLoading(),
            3,Set.of(),5,15,new ModuleOptions(1,1,1,.2,false)));
        try {
            ItemStack gun=new ItemStack(gunItem);var modules=NonNullList.withSize(ModuleStore.SLOT_COUNT,ItemStack.EMPTY);
            modules.set(0,new ItemStack(module));ModuleStore.writeContents(gun,modules);
            PortalGunData.setFluid(gun,0,PortalGunTier.RICK);
            ItemStack bundle=new ItemStack(Items.BUNDLE);var bundleItems=new ListTag();
            bundleItems.add(gun.save(new CompoundTag()));bundle.getOrCreateTag().put("Items",bundleItems);
            ItemStack root=new ItemStack(Items.SHULKER_BOX);var contents=new ListTag();
            CompoundTag entry=bundle.save(new CompoundTag());entry.putByte("Slot",(byte)0);contents.add(entry);
            root.getOrCreateTagElement("BlockEntityTag").put("Items",contents);
            root.getOrCreateTag().putInt("externalCounter",0);
            player.getInventory().setItem(0,root);advance(player,tick,1);
            var session=((CarriedContainerAccess)(Object)root).rtaddon$containerSession();
            assert session!=null:"A carried shulker/bundle tree discovers its installed gun";
            CompoundTag live=root.getTag().copy();
            long initialRemaining=ModuleStore.data(nested(saved(player),0)).getLong(RefillSchedule.REMAINING);
            long delay=ModuleStore.data(nested(saved(player),0)).getLong(RefillSchedule.DELAY);
            assert initialRemaining==1200&&delay>100;
            for(int at=2;at<=101;at++) {
                root.getTag().putInt("externalCounter",at);live=root.getTag().copy();
                advance(player,tick,at);ItemStack savedRoot=saved(player),saved=nested(savedRoot,0);
                assert ModuleStore.data(saved).getLong(RefillSchedule.REMAINING)==1200-(at-1);
                assert savedRoot.getTag().getInt("externalCounter")==at:"Saved timer updates preserve unrelated current metadata";
                assert root.getTag().equals(live):"Autosaves never periodically write live container NBT";
                assert ((CarriedContainerAccess)(Object)root).rtaddon$containerSession()==session:"Unchanged contents are cached";
            }
            ItemStack removed=player.getInventory().removeItemNoUpdate(0);
            long paused=ModuleStore.data(nested(removed,0)).getLong(RefillSchedule.REMAINING);
            assert paused==1100;
            for(int at=102;at<1000;at++)advance(player,tick,at);
            assert ModuleStore.data(nested(removed,0)).getLong(RefillSchedule.REMAINING)==paused;
            // A third-party callback cannot claim an item sitting outside the actual inventory.
            removed.inventoryTick(null,player,0,false);
            assert ((CarriedContainerAccess)(Object)removed).rtaddon$containerSession()==null;
            player.getInventory().setItem(0,removed);advance(player,tick,1000);
            assert ModuleStore.data(nested(saved(player),0)).getLong(RefillSchedule.REMAINING)==paused:"Resume retains the original random plan";
            int due=1000+(int)delay-100;
            for(int at=1001;at<due;at++)advance(player,tick,at);
            assert PortalGunData.fluid(nested(removed,0))==0;
            advance(player,tick,due);
            assert PortalGunData.fluid(nested(removed,0))==1:"A reached nested deadline commits one actual refill";
            assert removed.getTag().getInt("externalCounter")==101:"A real refill must not overwrite newer external metadata";
            advance(player,tick,due);
            assert PortalGunData.fluid(nested(removed,0))==1:"Repeated observation in one tick cannot refill twice";
            var after=removed.getTag().copy();
            ItemStack capSaved=ItemStack.of(CarriedContainers.savePlayerCaps(()->removed.save(new CompoundTag())));
            assert !ModuleStore.data(nested(capSaved,0)).getBoolean(RefillSchedule.PENDING);
            assert removed.getTag().equals(after):"Equipment capability saves also modify only the saved copy";
            CarriedContainers.beforeMenu(player);
            assert ((CarriedContainerAccess)(Object)removed).rtaddon$containerSession()==null:"A real menu transfer checkpoints before mutation";
            ItemStack remote=new ItemStack(Items.ENDER_CHEST);remote.setTag(removed.getTag().copy());
            player.getInventory().setItem(0,remote);advance(player,tick,due+1);
            assert ((CarriedContainerAccess)(Object)remote).rtaddon$containerSession()==null:"An ender chest is not a carried remote inventory";
            String pass="PASS carried containers: shulker/bundle nesting, cached observation, deadline refill, save-copy persistence, transfer/pause/resume, remote exclusion";
            Files.writeString(Path.of("build/test-carried-containers.result.txt"),pass+"\n");System.out.println(pass);
        } finally {ModuleClock.clear();player.getInventory().clearContent();config.set(null,previous);}
    }
    private static void advance(ServerPlayer player,Field tick,int at)throws Exception {
        tick.setInt(player.server,at);player.getInventory().tick();ModuleClock.serverTick(player.server);
    }
    private static ItemStack saved(ServerPlayer player) {
        var saved=player.getInventory().save(new ListTag());
        for(int i=0;i<saved.size();i++)if((saved.getCompound(i).getByte("Slot")&255)==0)return ItemStack.of(saved.getCompound(i));
        throw new AssertionError("Missing carried container");
    }
    private static ItemStack nested(ItemStack root,int slot) {
        ItemStack bundle=ItemStack.of(root.getTagElement("BlockEntityTag").getList("Items",10).getCompound(slot));
        return ItemStack.of(bundle.getTag().getList("Items",10).getCompound(0));
    }
}
