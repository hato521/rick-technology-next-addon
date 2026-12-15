package cn.zzydd.ricktechnology.addon.server;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import net.minecraft.SharedConstants;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import java.nio.file.*;

/** Real native inventory and base gun classes; no player/world construction or mod backpack API. */
public final class PingGunPresenceTest {
    public static void main(String[] args)throws Exception {
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        var inventory=new Inventory(null);
        // The standalone bootstrap freezes vanilla registries before Forge's registration phase exists.
        // Open that phase only inside this isolated test JVM, register real base item instances, then freeze again.
        var registry=(MappedRegistry<Item>)BuiltInRegistries.ITEM;
        var frozen=MappedRegistry.class.getDeclaredField("frozen");frozen.setAccessible(true);
        var holders=MappedRegistry.class.getDeclaredField("unregisteredIntrusiveHolders");holders.setAccessible(true);
        frozen.setBoolean(registry,false);holders.set(registry,new java.util.IdentityHashMap<>());
        ItemStack green,yellow,prototype;
        try {
            green=gun(PortalGunTier.RICK,"green");yellow=gun(PortalGunTier.EVIL_MORTY,"yellow");
            prototype=gun(PortalGunTier.PROTOTYPE,"prototype");
        } finally {registry.freeze();}
        assert !EntityResolver.hasSupportedGun(inventory);
        inventory.setItem(0,green);assert EntityResolver.hasSupportedGun(inventory);inventory.setItem(0,ItemStack.EMPTY);
        inventory.setItem(35,green);assert EntityResolver.hasSupportedGun(inventory);inventory.setItem(35,ItemStack.EMPTY);
        inventory.setItem(40,yellow);assert EntityResolver.hasSupportedGun(inventory);inventory.setItem(40,ItemStack.EMPTY);
        inventory.setItem(36,green);assert !EntityResolver.hasSupportedGun(inventory);inventory.setItem(36,ItemStack.EMPTY);
        inventory.setItem(0,prototype);assert !EntityResolver.hasSupportedGun(inventory);
        var bag=new ItemStack(Items.CHEST);bag.getOrCreateTag().putString("nestedGun","rick_technology:green_portal_gun");
        inventory.setItem(0,bag);assert !EntityResolver.hasSupportedGun(inventory);
        inventory.selected=8;inventory.setItem(8,yellow);assert EntityResolver.hasSupportedGun(inventory);
        inventory.setItem(8,ItemStack.EMPTY);assert !EntityResolver.hasSupportedGun(inventory);
        String result="PASS ping gun gate: empty inventory, selected main hand, slot 35, offhand, unsupported prototype, armor/nested contents ignored, gun removal; native inventory and base item classes";
        Files.writeString(Path.of("build/test-ping-gun.result.txt"),result+"\n");System.out.println(result);
    }
    private static ItemStack gun(PortalGunTier tier,String id) {
        return new ItemStack(Registry.register(BuiltInRegistries.ITEM,new ResourceLocation("rtaddon_test",id),
            new PortalGunItem(tier,new Item.Properties())));
    }
}
