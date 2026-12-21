package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling;

import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.ricktechnology.addon.config.*;
import cn.zzydd.ricktechnology.addon.phase.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.*;

/** Uses transformed ItemStack, Inventory and PortalGunData, not a replacement fuel API. */
public final class PortalFluidBillingIntegrationTest {
    private static Item yellow,phase,lethal;
    public static void register(Registry<Item> registry){
        yellow=Registry.register(registry,new ResourceLocation("rtaddon_test:phase_yellow"),new PortalGunItem(PortalGunTier.EVIL_MORTY,new Item.Properties()));
        phase=Registry.register(registry,new ResourceLocation(UpgradeKind.VOID.id()),new UpgradeItem(UpgradeKind.VOID));
        lethal=Registry.register(registry,new ResourceLocation(UpgradeKind.LETHAL.id()),new UpgradeItem(UpgradeKind.LETHAL));
    }
    private static ItemStack gun(Item item,Item... modules){
        ItemStack stack=new ItemStack(item);var items=NonNullList.withSize(ModuleStore.SLOT_COUNT,ItemStack.EMPTY);
        for(int i=0;i<modules.length;i++){
            var module=new ItemStack(modules[i]);
            if(OverloadEnchantment.module(module))OverloadEnchantmentTest.enchant(module,1);
            items.set(i,module);
        }
        ModuleStore.writeContents(stack,items);return stack;
    }
    private static void fluid(ItemStack gun,int value){PortalGunData.setFluid(gun,value,((PortalGunItem)gun.getItem()).tier());}
    public static void verify(Inventory inventory,Item green,Item reagent)throws Exception{
        ItemStack gun=gun(green,phase,reagent);
        fluid(gun,12);PortalGunData.setEnergy(gun,7,PortalGunTier.RICK);
        oldCreditIsIgnored(green);
        ModuleStore.writable(gun).putInt("overloadFluid",3);ModuleStore.writable(gun).putLong("fluidCreditUnits",5000);
        inventory.setItem(0,gun);CompoundTag unchanged=gun.getTag().copy();
        var account=PortalFluidBilling.begin(gun);
        for(int second=0;second<20;second++){
            assert PortalFluidBilling.payUnits(gun,1000)>=0;
            ListTag saved=inventory.save(new ListTag());ItemStack snapshot=ItemStack.of(saved.getCompound(0));
            assert ModuleOverload.available(snapshot)==ModuleOverload.available(gun);
            assert snapshot.getTag().getCompound("rick_technology:fluid_credit").getLong("units")==PortalFluidBilling.meter(gun).remainder();
            assert gun.getTag().equals(unchanged):"Phase billing and repeated autosave must not dirty held NBT";
            assert PortalFluidBilling.account(snapshot)==null&&PortalFluidBilling.account(gun.copy())==null:"Sync copies cannot inherit live accounts";
        }
        assert ModuleOverload.available(gun)==13&&PortalFluidBilling.meter(gun).remainder()==5000;
        assert PortalGunData.energy(gun)==7;
        // The unchanged native accessors see actual fuel; a shot, refill and refund share one account.
        var ordinaryOpening=PortalFluidBilling.debitWhole(gun,1);
        assert ordinaryOpening!=null && ordinaryOpening.ordinary()==0 && ordinaryOpening.reserve()==1;
        assert PortalFluidBilling.meter(gun).remainder()==5000:"Ordinary opening must retain every prepaid unit";
        assert ModuleOverload.available(gun)==12&&ModuleOverload.active(gun)==0;
        var refill=ModuleOverload.refill(gun,2,ModuleOptions.DEFAULTS);
        assert refill.added()==2&&PortalGunData.fluid(gun)==14;
        assert ModuleOverload.refund(gun,1,ModuleOptions.DEFAULTS)==1&&ModuleOverload.available(gun)==15;
        assert gun.getTag().equals(unchanged):"Other accessor transactions cannot silently restore stale NBT fuel";
        fluid(gun,-3);assert PortalGunData.fluid(gun)==0;
        fluid(gun,Integer.MAX_VALUE);assert PortalGunData.fluid(gun)==PortalGunTier.RICK.defaultFuelCapacity():"Keep native setter clamp";
        fluid(gun,9);
        ItemStack split=gun.split(1);
        assert PortalGunData.fluid(split)==9&&ModuleOverload.stored(split)==1&&split.getTag().getCompound("rick_technology:fluid_credit").getLong("units")==5000;
        assert PortalFluidBilling.account(split)==null;
        PortalFluidBilling.finish(gun);
        inventory.setItem(0,split);PortalFluidBilling.begin(split);
        ModuleStore.writeContents(split,NonNullList.withSize(ModuleStore.SLOT_COUNT,ItemStack.EMPTY));
        assert ModuleOverload.stored(split)==0:"Removing reagent clears live overload too";
        PortalFluidBilling.finish(split);
        assert PortalGunData.fluid(split)==9&&ModuleOverload.stored(split)==0&&PortalFluidBilling.account(split)==null;
        enchantmentRemoval(inventory,green,reagent);selection(inventory,green);sharedWeaponBilling(inventory,green,phase);
        var armed=gun(green,lethal);
        ModuleStore.setLethalEnabled(armed,true);
        cn.zzydd.ricktechnology.addon.weapon.WeaponLifecycleTest.verify(armed.copy());
        cn.zzydd.ricktechnology.addon.weapon.WeaponLaserBillingRuntimeTest.verify(armed);
        cn.zzydd.ricktechnology.addon.phase.PhaseResearchTest.physicalReceipts(inventory,gun(green,phase));
        System.out.println("PASS transformed void fuel: 20 prepaid fractional bills/autosaves, shared accounts, native-slot absolute-balance selection and armor exclusion");
    }
    private static void sharedWeaponBilling(Inventory inventory,Item green,Item phase){
        inventory.clearContent();ItemStack gun=gun(green,phase);fluid(gun,10);inventory.setItem(0,gun);
        ModuleStore.writable(gun).putLong("fluidCreditUnits",5000);
        CompoundTag untouched=gun.getTag().copy();
        var phaseAccount=PortalFluidBilling.begin(gun);var weaponAccount=PortalFluidBilling.begin(gun);
        assert phaseAccount==weaponAccount&&PortalFluidBilling.meter(gun).remainder()==5000;
        assert VoidGunSelection.richest(inventory)==0:"Weapon lease must not exclude void entry";
        assert PortalFluidBilling.pay(gun,.11)&&PortalFluidBilling.pay(gun,.11);
        assert PortalFluidBilling.payUnits(gun,1000)==0;
        assert ModuleOverload.available(gun)==10&&PortalFluidBilling.meter(gun).remainder()==1800;
        PortalFluidBilling.finish(gun);
        assert PortalFluidBilling.account(gun)==phaseAccount&&gun.getTag().equals(untouched):"One feature stopping must not close the other account";
        for(int tick=0;tick<110;tick++)assert PortalFluidBilling.pay(gun,.1/11):"Fractional laser bill";
        assert ModuleOverload.available(gun)==9&&PortalFluidBilling.meter(gun).remainder()==1800;
        var saved=ItemStack.of(inventory.save(new ListTag()).getCompound(0));
        assert PortalFluidBilling.canPay(saved,9.18)&&!PortalFluidBilling.canPay(saved,9.1801);
        assert gun.getTag().equals(untouched):"Concurrent shooting/phase/autosave must keep live NBT unchanged";
        PortalFluidBilling.finish(gun);
        assert PortalFluidBilling.account(gun)==null&&PortalFluidBilling.canPay(gun,9.18)&&!PortalFluidBilling.canPay(gun,9.1801);
        var resumed=PortalFluidBilling.begin(gun);assert PortalFluidBilling.pay(gun,9.18)&&!PortalFluidBilling.pay(gun,.0001);
        assert ModuleOverload.available(gun)==0&&PortalFluidBilling.meter(gun).remainder()==0;
        PortalFluidBilling.finish(gun);
        assert PortalGunData.energy(gun)==0:"Weapons spend fluid without energy";
    }
    private static void enchantmentRemoval(Inventory inventory,Item green,Item reagent){
        var gun=gun(green,phase,reagent);fluid(gun,9);
        ModuleStore.writable(gun).putInt("overloadFluid",3);
        inventory.setItem(0,gun);PortalFluidBilling.begin(gun);
        assert ModuleOverload.active(gun)==3;
        var modules=ModuleStore.load(gun);modules.get(1).removeTagKey("Enchantments");
        ModuleStore.writeContents(gun,modules);
        assert ModuleOverload.stored(gun)==0&&ModuleOverload.active(gun)==0&&PortalGunData.fluid(gun)==9;
        PortalFluidBilling.finish(gun);
        var saved=ItemStack.of(gun.save(new CompoundTag()));
        assert ModuleOverload.stored(saved)==0&&PortalGunData.fluid(saved)==9;
    }
    private static void selection(Inventory inv,Item green){
        inv.clearContent();inv.selected=0;
        ItemStack g=gun(green,phase),y=gun(yellow,phase);
        fluid(g,4);fluid(y,1);inv.setItem(0,g);inv.setItem(35,y);
        assert VoidGunSelection.richest(inv)==0:"Higher absolute balance beats color";
        fluid(y,0);ModuleStore.writable(y).putLong("fluidCreditUnits",9000);
        assert VoidGunSelection.richest(inv)==0;
        fluid(g,0);
        assert VoidGunSelection.richest(inv)==35:"Fractional-only wallet is selectable";
        fluid(g,4);
        inv.setItem(35,ItemStack.EMPTY);inv.setItem(40,y);fluid(y,4);
        assert VoidGunSelection.richest(inv)==40:"Sub-use change breaks a whole-use tie";
        inv.setItem(40,ItemStack.EMPTY);inv.setItem(38,y);
        assert VoidGunSelection.richest(inv)==0;
        ItemStack wrong=gun(yellow,lethal);fluid(wrong,5);inv.setItem(40,wrong);
        assert VoidGunSelection.richest(inv)==0;
        ModuleStore.writeContents(y,NonNullList.withSize(ModuleStore.SLOT_COUNT,ItemStack.EMPTY));inv.setItem(35,y);
        assert VoidGunSelection.richest(inv)==0;
        fluid(g,0);assert VoidGunSelection.richest(inv)==-1;
        assert VoidGunSelection.hasUpgrade(inv):"Zero fuel is not a missing upgrade";
        inv.setItem(0,ItemStack.EMPTY);
        assert !VoidGunSelection.hasUpgrade(inv):"Charged guns without phase do not qualify";
        inv.setItem(38,g);
        assert !VoidGunSelection.hasUpgrade(inv):"Armor slots are not phase sources";
        inv.setItem(38,ItemStack.EMPTY);inv.setItem(40,g);
        assert VoidGunSelection.hasUpgrade(inv):"An empty offhand gun still has phase";
        inv.setItem(40,ItemStack.EMPTY);inv.setItem(35,g);
        ModuleStore.writable(g).putLong("fluidCreditUnits",5805);
        assert VoidGunSelection.hasUpgrade(inv)&&!PortalFluidBilling.canPay(g,1.0):"Sub-use balance cannot fund a full second";
    }
    private static void oldCreditIsIgnored(Item green){
        var stack=gun(green,phase);fluid(stack,2);
        var tag=ModuleStore.writable(stack);tag.putLong("voidCreditHundredths",90);
        assert PortalFluidBilling.meter(stack).remainder()==0:"Removed hundredths format must not become current fuel";
        assert !PortalFluidBilling.canPay(stack,2.1):"Old credit cannot fund a current bill";
        tag.putLong("fluidCreditUnits",3210);tag.putDouble("fluidCreditSubunit",.375);
        CompoundTag before=stack.getTag().copy();
        assert PortalFluidBilling.canPay(stack,2.32103) && !PortalFluidBilling.canPay(stack,2.3211);
        assert stack.getTag().equals(before):"Read-only eligibility must not migrate the live item";
        PortalFluidBilling.begin(stack);
        assert PortalFluidBilling.meter(stack).remainder()==3210 && PortalFluidBilling.meter(stack).fractionalUnit()==.375;
        ItemStack snapshot=PortalFluidBilling.forSave(stack,stack);
        assert snapshot!=stack && stack.getTag().equals(before):"A saving copy must not migrate the held stack";
        assert snapshot.getTag().getCompound("rick_technology:fluid_credit").getLong("units")==3210;
        assert !ModuleStore.data(snapshot).contains("fluidCreditUnits") && !ModuleStore.data(snapshot).contains("fluidCreditSubunit");
        PortalFluidBilling.finish(stack);
        assert ModuleStore.data(stack).getLong("voidCreditHundredths")==90:"Retired field is neither converted nor cleaned";

        // Mixed data can appear after a downgrade or tooling edit. Canonical zero must also win.
        for(long expected:new long[]{3210L,0L}) {
            var conflict=stack.copy();
            var canonical=conflict.getOrCreateTagElement("rick_technology:fluid_credit");
            canonical.putLong("units",expected);canonical.putDouble("subunit",expected==0?0:.375);
            ModuleStore.writable(conflict).putLong("fluidCreditUnits",9000);
            ModuleStore.writable(conflict).putDouble("fluidCreditSubunit",.75);
            for(int restart=0;restart<2;restart++){
                var meter=PortalFluidBilling.meter(conflict);
                assert meter.remainder()==expected && meter.fractionalUnit()==(expected==0?0:.375):"Canonical balance wins on every load";
                PortalFluidBilling.begin(conflict);PortalFluidBilling.finish(conflict);
                conflict=ItemStack.of(conflict.save(new CompoundTag()));
            }
            assert !ModuleStore.data(conflict).contains("fluidCreditUnits");
            assert ModuleStore.data(conflict).getLong("voidCreditHundredths")==90;
        }
    }
}
