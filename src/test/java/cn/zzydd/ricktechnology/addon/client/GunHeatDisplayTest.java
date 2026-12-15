package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.item.gun.*;
import com.electronwill.nightconfig.core.CommentedConfig;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.*;
import java.nio.file.*;
import java.util.*;

/** Real item/NBT behavior, with a draw-call recorder at the public GuiGraphics boundary (no OpenGL). */
public final class GunHeatDisplayTest {
    private static final String HEAT="rick_technology_addon:heat";
    public static void main(String[] args)throws Exception {
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        var config=CommentedConfig.inMemory();ServerConfig.SPEC.correct(config);ServerConfig.SPEC.setConfig(config);
        var registry=(MappedRegistry<Item>)BuiltInRegistries.ITEM;
        var frozen=MappedRegistry.class.getDeclaredField("frozen");frozen.setAccessible(true);
        var holders=MappedRegistry.class.getDeclaredField("unregisteredIntrusiveHolders");holders.setAccessible(true);
        frozen.setBoolean(registry,false);holders.set(registry,new IdentityHashMap<>());
        Item green,yellow,blue;
        try {
            green=register("green",PortalGunTier.RICK);yellow=register("yellow",PortalGunTier.EVIL_MORTY);
            blue=register("blue",PortalGunTier.PROTOTYPE);
        } finally {registry.freeze();}
        verify(green,yellow,blue);
        String result="PASS heat display: real green/yellow/blue ItemStacks; zero/full/intermediate red opacity and 16px background-only draw call; no original stack mutation; heat add/change/remove excludes slot/item/count/other-NBT changes. No OpenGL, HUD/JEI visual run or real Forge capability runtime claimed.";
        Path output=Path.of("build/test-gun-heat-display.result.txt");Files.createDirectories(output.getParent());Files.writeString(output,result+"\n");
        System.out.println(result);
    }

    public static void verify(Item green,Item yellow,Item blue) {
        for(Item item:List.of(green,yellow)) {
            ItemStack cold=new ItemStack(item),warm=heated(item,5000);
            assert GunHeatDisplay.supported(cold);
            assert GunHeatDisplay.heat(cold)==0&&GunHeatDisplay.heat(warm)==5000;
            assert GunHeatDisplay.onlyHeatChanged(cold,warm,false):"First heat metadata addition";
            assert GunHeatDisplay.onlyHeatChanged(warm,cold,false):"Clearing heat must not lower the held gun";
            assert !cold.hasTag()&&warm.getTag().getInt(HEAT)==5000:"Comparison must not mutate either live stack";
            assert !GunHeatDisplay.onlyHeatChanged(cold,warm,true):"Actual hotbar slot changes retain reequip";
            assert !GunHeatDisplay.onlyHeatChanged(warm,warm,false);
            assert !GunHeatDisplay.onlyHeatChanged(warm,warm.copy(),false):"No heat change";
            ItemStack hotter=heated(item,10000);
            assert GunHeatDisplay.onlyHeatChanged(warm,hotter,false):"Same gun heating further";
            ItemStack other=hotter.copy();other.getOrCreateTag().putInt("rick_technology:energy",42);
            assert !GunHeatDisplay.onlyHeatChanged(warm,other,false):"Gun resource changes keep their native animation policy";
            CompoundTag module=new CompoundTag();module.putString("id","other_mod:module");
            other=hotter.copy();other.getOrCreateTag().put("other_mod:modules",module);
            assert !GunHeatDisplay.onlyHeatChanged(warm,other,false):"Unrelated compound data remains significant";
            other=hotter.copy();other.setCount(2);
            assert !GunHeatDisplay.onlyHeatChanged(warm,other,false):"Count changes remain significant";
            assert GunHeatDisplay.heat(heated(item,-100))==0;
            assert GunHeatDisplay.heat(heated(item,10001))==10000;
            other=hotter.copy();other.getOrCreateTag().putString(HEAT,"corrupt");
            assert GunHeatDisplay.heat(other)==0:"Invalid display metadata is ignored";
            draw(item,0,0);draw(item,1000,26);draw(item,2500,64);draw(item,5000,128);
            draw(item,7500,191);draw(item,10000,255);draw(item,20000,255);draw(item,-100,0);
        }
        ItemStack coldBlue=new ItemStack(blue),hotBlue=heated(blue,10000);
        assert !GunHeatDisplay.supported(coldBlue)&&GunHeatDisplay.heat(hotBlue)==0;
        assert !GunHeatDisplay.onlyHeatChanged(coldBlue,hotBlue,false);
        assert !GunHeatDisplay.supported(ItemStack.EMPTY)&&!GunHeatDisplay.supported(new ItemStack(Items.STICK));
        assert !GunHeatDisplay.onlyHeatChanged(new ItemStack(green),heated(yellow,5000),false);
        draw(blue,10000,0);draw(Items.STICK,10000,0);
    }

    private static Item register(String name,PortalGunTier tier) {
        return Registry.register(BuiltInRegistries.ITEM,new ResourceLocation("rtaddon_heat_test",name),new PortalGunItem(tier,new Item.Properties()));
    }
    private static ItemStack heated(Item item,int heat) {
        ItemStack stack=new ItemStack(item);stack.getOrCreateTag().putInt(HEAT,heat);return stack;
    }
    private static void draw(Item item,int heat,int expectedAlpha) {
        var graphics=new RecordingGraphics();ItemStack stack=heated(item,heat);
        GunHeatDisplay.background(graphics,stack,37,41);
        if(expectedAlpha==0)assert graphics.calls==0:"Zero heat/unsupported item has no background";
        else {
            assert graphics.calls==1:"One background only";
            assert graphics.x==37&&graphics.y==41&&graphics.right==53&&graphics.bottom==57:"Background is one icon-sized square";
            assert graphics.color==(expectedAlpha<<24|0xE52222):"Opacity mismatch for "+heat;
        }
        assert stack.getTag().getInt(HEAT)==heat:"Rendering must be read-only";
    }
    private static final class RecordingGraphics extends GuiGraphics {
        int calls,x,y,right,bottom,color;
        RecordingGraphics(){super(null,null);}
        @Override public void fill(int x,int y,int right,int bottom,int color) {
            calls++;this.x=x;this.y=y;this.right=right;this.bottom=bottom;this.color=color;
        }
    }
}
