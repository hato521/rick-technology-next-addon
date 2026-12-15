package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.mcmod.rick_technology.menu.SplitIntData;
import cn.zzydd.ricktechnology.addon.config.ModuleOptions;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.minecraft.world.item.enchantment.*;
import java.util.*;

/** Native 1.20.1 module NBT, enchantment discovery and signed-short menu transport. */
public final class OverloadEnchantmentTest {
    private OverloadEnchantmentTest(){}
    static void enchant(ItemStack stack,int level){
        var list=new ListTag();var entry=new CompoundTag();entry.putString("id",OverloadEnchantment.ID);
        entry.putShort("lvl",(short)level);list.add(entry);stack.getOrCreateTag().put("Enchantments",list);
    }
    private static void install(ItemStack gun,ItemStack module){
        var contents=NonNullList.withSize(ModuleStore.SLOT_COUNT,ItemStack.EMPTY);contents.set(0,module);
        ModuleStore.writeContents(gun,contents);
    }
    public static void verify(Item greenGun,Item yellowGun,Item prototype,Item green,Item yellow,Item anti,sun.misc.Unsafe unsafe)throws Exception{
        var enchantment=new OverloadEnchantment();
        var registry=(MappedRegistry<Enchantment>)BuiltInRegistries.ENCHANTMENT;
        var frozen=MappedRegistry.class.getDeclaredField("frozen");frozen.setAccessible(true);frozen.setBoolean(registry,false);
        try{Registry.register(registry,new ResourceLocation(OverloadEnchantment.ID),enchantment);}finally{registry.freeze();}
        assert enchantment.getMaxLevel()==5&&enchantment.isTreasureOnly()&&!enchantment.isDiscoverable()&&enchantment.isTradeable();
        assert enchantment.canEnchant(new ItemStack(green))&&enchantment.canEnchant(new ItemStack(yellow));
        for(Item invalid:List.of(greenGun,yellowGun,prototype,anti,Items.DIAMOND_SWORD,Items.BOOK))
            assert !enchantment.canEnchant(new ItemStack(invalid));
        // Fishing uses enchant_with_levels with treasure=true; the actual native candidate builder excludes us.
        for(int power:new int[]{1,5,15,30,50,100})
            assert EnchantmentHelper.getAvailableEnchantmentResults(power,new ItemStack(Items.BOOK),true)
                .stream().noneMatch(entry->entry.enchantment==enchantment);
        var book=EnchantedBookItem.createForEnchantment(new EnchantmentInstance(enchantment,5));
        assert EnchantmentHelper.getEnchantments(ItemStack.of(book.save(new CompoundTag()))).get(enchantment)==5;
        for(var entry:List.of(Map.entry(greenGun,green),Map.entry(yellowGun,yellow))){
            var gun=new ItemStack(entry.getKey());var tier=((PortalGunItem)entry.getKey()).tier();
            var plain=new ItemStack(entry.getValue());install(gun,plain);
            PortalGunData.setFluid(gun,tier.defaultFuelCapacity()-1,tier);
            var refill=ModuleOverload.refill(gun,100,ModuleOptions.DEFAULTS);
            assert refill.base()==1&&refill.overload()==0&&ModuleOverload.capacity(gun,ModuleOptions.DEFAULTS)==0;
            ModuleStore.writable(gun).putInt(ModuleOverload.STOCK,8);enchant(gun,5);
            assert ModuleOverload.active(gun)==0&&ModuleOverload.refund(gun,1,ModuleOptions.DEFAULTS)==0:"Gun enchantment cannot authorize overload";
            for(int level=1;level<=5;level++){
                var module=new ItemStack(entry.getValue());enchant(module,level);install(gun,module);
                if(level==1)assert ModuleOverload.stored(gun)==0:"Legacy unenchanted stock cannot reappear";
                assert ModuleStore.overloadLevel(gun)==level&&ModuleOverload.capacity(gun,ModuleOptions.DEFAULTS)==10+2*level;
                ModuleOverload.refill(gun,100,ModuleOptions.DEFAULTS);
                assert ModuleOverload.active(gun)==10+2*level;
                var saved=ItemStack.of(gun.save(new CompoundTag()));
                assert ModuleStore.overloadLevel(saved)==level&&ModuleOverload.active(saved)==10+2*level;
                assert EnchantmentHelper.getItemEnchantmentLevel(enchantment,ModuleStore.load(saved).get(0))==level;
            }
            assert ModuleOverload.capacity(gun,new ModuleOptions(10,0,2,1,true,10,2,0))==10;
            var maximum=new ModuleOptions(10,0,2,1,true,10000,2,114514);
            assert ModuleOverload.capacity(gun,maximum)==582570;
            ModuleOverload.refill(gun,1000000,maximum);assert ModuleOverload.active(gun)==582570;
            install(gun,plain);assert ModuleOverload.active(gun)==0&&ModuleOverload.stored(gun)==0;
            assert PortalGunData.fluid(gun)==tier.defaultFuelCapacity():"Enchantment removal preserves native fluid";
        }
        var wrong=new ItemStack(greenGun);var yellowModule=new ItemStack(yellow);enchant(yellowModule,5);install(wrong,yellowModule);
        assert ModuleStore.overloadLevel(wrong)==0;
        var blue=new ItemStack(prototype);var greenModule=new ItemStack(green);enchant(greenModule,5);install(blue,greenModule);
        assert ModuleStore.overloadLevel(blue)==0;
        for(int malformed:new int[]{-1,0,6,32767}){
            var gun=new ItemStack(greenGun);var module=new ItemStack(green);enchant(module,malformed);install(gun,module);
            assert ModuleStore.overloadLevel(gun)==Math.max(0,Math.min(5,malformed));
        }
        for(int value:new int[]{0,1,32767,32768,65535,65536,582570}){
            var server=SplitIntData.server(()->value);var client=SplitIntData.client(0);
            client.lowSlot().set((short)server.lowSlot().get());client.highSlot().set((short)server.highSlot().get());
            assert client.get()==value:"Native split transport must survive signed packet shorts";
        }
        anvil(enchantment,green,greenGun,anti);
        String result="PASS overload enchantment: module-only/color/installed gate; I..V=12..20, increment0/max582570, ordinary unenchanted base refill, legacy-stock suppression, removal/NBT round-trip, malformed levels, treasure/fishing discovery exclusion/native trading, native SplitIntData signed-short boundaries; real Forge anvil preview cost7/material1/I..V/invalid-item and mixed-book policy, inputs unchanged (no live XP transaction claimed)";
        java.nio.file.Files.writeString(java.nio.file.Path.of("build/test-overload-enchantment.result.txt"),result+"\n");
        System.out.println(result);
    }
    private static void anvil(Enchantment enchantment,Item module,Item gun,Item anti)throws Exception{
        var apply=OverloadAnvil.class.getDeclaredMethod("apply",net.minecraftforge.event.AnvilUpdateEvent.class,Enchantment.class);
        apply.setAccessible(true);
        for(int current=0;current<5;current++){
            var left=new ItemStack(module);if(current>0)left.enchant(enchantment,current);
            left.setRepairCost(1000);var before=left.save(new CompoundTag());
            var right=EnchantedBookItem.createForEnchantment(new EnchantmentInstance(enchantment,Math.max(1,current)));
            var bookBefore=right.save(new CompoundTag());
            var event=new net.minecraftforge.event.AnvilUpdateEvent(left,right,"custom module",1000,null);
            apply.invoke(null,event,enchantment);
            assert !event.isCanceled()&&event.getCost()==7&&event.getMaterialCost()==1;
            assert EnchantmentHelper.getItemEnchantmentLevel(enchantment,event.getOutput())==current+1;
            assert event.getOutput().getHoverName().getString().equals("custom module");
            assert before.equals(left.save(new CompoundTag()))&&bookBefore.equals(right.save(new CompoundTag())):"Preview never mutates or pays from inputs";
        }
        var one=EnchantedBookItem.createForEnchantment(new EnchantmentInstance(enchantment,1));
        var combine=new net.minecraftforge.event.AnvilUpdateEvent(one,one.copy(),null,0,null);apply.invoke(null,combine,enchantment);
        assert combine.getCost()==7&&combine.getMaterialCost()==1&&EnchantmentHelper.getEnchantments(combine.getOutput()).get(enchantment)==2;
        var five=EnchantedBookItem.createForEnchantment(new EnchantmentInstance(enchantment,5));
        var max=new net.minecraftforge.event.AnvilUpdateEvent(five,five.copy(),null,0,null);apply.invoke(null,max,enchantment);
        assert max.isCanceled()&&max.getOutput().isEmpty();
        for(Item invalid:List.of(gun,anti,Items.DIAMOND_SWORD)){
            var event=new net.minecraftforge.event.AnvilUpdateEvent(new ItemStack(invalid),one,null,0,null);
            apply.invoke(null,event,enchantment);assert event.isCanceled()&&event.getOutput().isEmpty();
        }
        var mixed=one.copy();EnchantedBookItem.addEnchantment(mixed,new EnchantmentInstance(Enchantments.SHARPNESS,5));
        var onModule=new net.minecraftforge.event.AnvilUpdateEvent(new ItemStack(module),mixed,null,0,null);
        apply.invoke(null,onModule,enchantment);
        assert EnchantmentHelper.getEnchantments(onModule.getOutput()).equals(Map.of(enchantment,1))&&onModule.getCost()==7;
        var onBook=new net.minecraftforge.event.AnvilUpdateEvent(one,mixed,null,42,null);apply.invoke(null,onBook,enchantment);
        assert !onBook.isCanceled()&&onBook.getOutput().isEmpty()&&onBook.getCost()==42:"Mixed-book combination remains native";
    }
}
