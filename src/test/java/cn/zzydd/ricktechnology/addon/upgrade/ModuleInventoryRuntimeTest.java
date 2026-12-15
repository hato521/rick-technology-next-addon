package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.ricktechnology.addon.config.*;
import net.minecraft.SharedConstants;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.*;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import java.nio.file.*;
import java.lang.reflect.*;
import java.util.*;

/** Real transformed stack/transfer hooks + real Forge default adapters, isolated from FML.
 * Inventory's caller is the explicitly documented Forge-route fixture. Player/server supply only
 * inventory identity and tick count; no network, running world, game client or modpack is simulated.
 */
public final class ModuleInventoryRuntimeTest {
    private static sun.misc.Unsafe unsafe;
    private static PlayerFixture player;
    private static Field tickField;
    private static PortalGunItem gunItem;
    private static ProbeItem probe;
    private static Item module;
    private static long period;
    public static final class PlayerFixture extends ServerPlayer {
        Inventory inventory;
        PlannedRandom rng;
        private PlayerFixture(){super(null,null,null);}
        @Override public Inventory getInventory(){return inventory;}
        @Override public RandomSource getRandom(){return rng;}
        @Override public Level level(){return null;}
        @Override public UUID getUUID(){return new UUID(0,1);}
    }
    private static final class PlannedRandom extends net.minecraft.world.level.levelgen.LegacyRandomSource {
        int calls;
        PlannedRandom(){super(1);}
        @Override public int nextInt(int bound){calls++;return bound==1200?619:1%bound;}
    }
    public static final class ProbeItem extends Item {
        int nativeTicks;
        ProbeItem(){super(new Item.Properties());}
        @Override public void inventoryTick(ItemStack stack,Level level,Entity entity,int slot,boolean selected){nativeTicks++;}
    }
    public static void main(String[] args)throws Exception {
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        var config=com.electronwill.nightconfig.core.CommentedConfig.inMemory();
        cn.zzydd.mcmod.rick_technology.config.ServerConfig.SPEC.correct(config);
        cn.zzydd.mcmod.rick_technology.config.ServerConfig.SPEC.setConfig(config);
        ModuleOverload.registerBilling();
        var uf=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");uf.setAccessible(true);unsafe=(sun.misc.Unsafe)uf.get(null);
        // These methods/interfaces exist only when the build loads the transformed Forge fixture.
        assert Arrays.stream(ItemStack.class.getDeclaredMethods()).anyMatch(m->m.getName().contains("rtaddon$moduleTick"));
        var forgeTick=ItemStack.class.getMethod("onInventoryTick",Level.class,net.minecraft.world.entity.player.Player.class,int.class,int.class);
        assert forgeTick.getDeclaringClass().getName().equals("net.minecraftforge.common.extensions.IForgeItemStack");
        var registry=(MappedRegistry<Item>)BuiltInRegistries.ITEM;
        var frozen=MappedRegistry.class.getDeclaredField("frozen");frozen.setAccessible(true);
        var holders=MappedRegistry.class.getDeclaredField("unregisteredIntrusiveHolders");holders.setAccessible(true);
        frozen.setBoolean(registry,false);holders.set(registry,new IdentityHashMap<>());
        try {
            gunItem=Registry.register(registry,new ResourceLocation("rtaddon_test:tick_gun"),new PortalGunItem(PortalGunTier.RICK,new Item.Properties()));
            probe=Registry.register(registry,new ResourceLocation("rtaddon_test:tick_probe"),new ProbeItem());
            module=Registry.register(registry,new ResourceLocation(UpgradeKind.GREEN_REAGENT.id()),new UpgradeItem(UpgradeKind.GREEN_REAGENT));
            PortalFluidBillingIntegrationTest.register(registry);
        } finally {registry.freeze();}
        player=(PlayerFixture)unsafe.allocateInstance(PlayerFixture.class);player.inventory=new Inventory(player);player.rng=new PlannedRandom();
        var current=AddonConfig.class.getDeclaredField("current");current.setAccessible(true);
        var defaults=AddonConfigFile.DEFAULTS;
        current.set(null,new AddonConfigFile.Settings(false,256,15,20,Set.of(),defaults.emergencyChunkLoading(),3,Set.of(),5,15,new ModuleOptions(1,0,2,.2,false)));
        var server=unsafe.allocateInstance(DedicatedServer.class);
        var serverField=ServerPlayer.class.getDeclaredField("server");serverField.setAccessible(true);serverField.set(player,server);
        tickField=MinecraftServer.class.getDeclaredField("tickCount");tickField.setAccessible(true);
        try {
            verifyNativeRoute();PortalFluidBillingIntegrationTest.verify(player.inventory,gunItem,module);
            cn.zzydd.ricktechnology.addon.phase.VoidPolicyTest.verify(unsafe,gunItem);
            DynamicModuleRuntimeTest.verify(player,gunItem,module,tickField);
            CarriedContainerRuntimeTest.verify(player,gunItem,module,tickField);
        } finally {ModuleClock.clear();}
        String result="PASS transformed Forge module inventory: real IForgeItemStack/IForgeItem delegation, native callback preserved, main slot 0/35 and offhand local index, deadline queue/one pre-draw, quiet phase, repeated autosaves leave live NBT unchanged; armor bare guns/outside/unowned nested callbacks/clone/non-player ignored; physically carried container roots verified separately; native transfer/save/split/pause/resume/removal/logout; transformed void fuel accessors with 20 bills/saves and shared shot/refill/refund ledger, yellow-first resource eligibility; real Forge panel/interaction and kill/void-damage policy; fixture is not a complete FML/modpack run";
        Files.writeString(Path.of("build/test-module-inventory.result.txt"),result+"\n");System.out.println(result);
    }
    private static ItemStack gun() {
        ItemStack stack=new ItemStack(gunItem);var contents=NonNullList.withSize(ModuleStore.SLOT_COUNT,ItemStack.EMPTY);
        contents.set(0,new ItemStack(module));ModuleStore.writeContents(stack,contents);
        period=ModuleStore.data(stack).getLong("refillRemainingTicks");return stack;
    }
    private static long remaining(ItemStack gun){return ModuleStore.data(gun).getLong(RefillSchedule.REMAINING);}
    private static void tick(int tick)throws Exception {tickField.setInt(player.server,tick);player.inventory.tick();ModuleClock.serverTick(player.server);}
    private static ItemStack savedSlot(ListTag saved,int slot) {
        for(int i=0;i<saved.size();i++)if((saved.getCompound(i).getByte("Slot")&255)==slot)return ItemStack.of(saved.getCompound(i));
        throw new AssertionError("missing slot "+slot);
    }
    private static void verifyNativeRoute()throws Exception {
        Inventory inventory=player.inventory;
        ItemStack main=gun(),last=gun(),offhand=gun(),armor=gun(),outside=gun();
        PortalGunData.setFluid(main,0,PortalGunTier.RICK);PortalGunData.setEnergy(main,7,PortalGunTier.RICK);
        inventory.setItem(0,main);inventory.setItem(35,last);inventory.setItem(40,offhand);inventory.setItem(38,armor);
        inventory.setItem(9,new ItemStack(probe));
        var original=main.getTag().copy();tick(1);
        assert probe.nativeTicks==1&&player.rng.calls==6:"native callbacks preserved; two draws per eligible gun";
        for(int t=2;t<=200;t++) {
            tick(t);var saved=inventory.save(new ListTag());
            assert remaining(savedSlot(saved,0))==period-(t-1);
            assert main.getTag().equals(original):"saving or counting must not dirty the live gun";
        }
        assert player.rng.calls==6&&PortalGunData.fluid(main)==0;
        tick(200);assert player.rng.calls==6;
        assert remaining(armor)==period:"armor local index is not native main inventory";
        outside.inventoryTick(null,player,0,true);outside.inventoryTick(null,null,0,false);
        ItemStack clone=main.copy();clone.inventoryTick(null,player,0,true);
        assert player.rng.calls==6&&remaining(outside)==period;
        ItemStack chest=new ItemStack(Items.CHEST);chest.getOrCreateTag().put("storedGun",outside.save(new CompoundTag()));inventory.setItem(1,chest);
        ItemStack removed=inventory.removeItemNoUpdate(0);assert removed==main&&remaining(main)==1001;
        assert ModuleStore.data(main).getLong(RefillSchedule.DELAY)==421&&ModuleStore.data(main).getInt(RefillSchedule.AMOUNT)==1;
        for(int t=201;t<=1000;t++)tick(t);
        main.inventoryTick(null,player,0,true);assert remaining(main)==1001;
        inventory.setItem(0,main);tick(1001);assert player.rng.calls==6:"return must not reroll";
        var pausedTag=main.getTag().copy();
        for(int t=1002;t<1422;t++){tick(t);assert main.getTag().equals(pausedTag);}
        tick(1422);assert PortalGunData.fluid(main)==1&&PortalGunData.energy(main)==7;
        tick(1422);assert PortalGunData.fluid(main)==1:"same tick cannot refill twice";
        // Save now contains quiet phase; actual stack is still untouched by schedule persistence.
        ItemStack quiet=savedSlot(inventory.save(new ListTag()),0);
        assert !ModuleStore.data(quiet).getBoolean(RefillSchedule.PENDING)&&remaining(quiet)==580;
        ItemStack split=main.split(1);assert remaining(split)==580&&!ModuleStore.data(split).getBoolean(RefillSchedule.PENDING);
        inventory.setItem(0,ItemStack.EMPTY);
        for(int t=1423;t<=1700;t++)tick(t);
        inventory.setItem(0,split);tick(1701);int draws=player.rng.calls;
        for(int t=1702;t<2281;t++)tick(t);
        assert remaining(savedSlot(inventory.save(new ListTag()),0))==1&&player.rng.calls==draws;
        tick(2281);assert player.rng.calls==draws+2:"exactly one new plan at cycle end";
        assert PortalGunData.fluid(split)==1:"cycle boundary itself is not a refill";
        ModuleStore.writeContents(split,NonNullList.withSize(ModuleStore.SLOT_COUNT,ItemStack.EMPTY));
        assert !ModuleStore.data(split).contains(RefillSchedule.REMAINING);
        for(int t=2282;t<=3000;t++)tick(t);
        assert PortalGunData.fluid(split)==1:"module removal cancels pending refill immediately";
        ModuleClock.loggedOut(player);int before=player.rng.calls;
        tickField.setInt(player.server,100000);ModuleClock.serverTick(player.server);
        assert player.rng.calls==before:"logout cancels scheduled events";
    }
}
