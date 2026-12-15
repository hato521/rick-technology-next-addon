package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import java.util.List;
import java.util.Random;

/** Runs real ItemStack/NBT computation without a server or file mutation. */
public final class ParallelLootTest {
    private static final UniverseOptions POLICY=UniverseOptions.DEFAULTS;
    private static final class Rolls extends Random {
        private final double[] values;private int at;
        Rolls(double... values){this.values=values;}
        @Override public double nextDouble(){return values[at++];}
    }
    public static void main(String[] args){
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        var original=new ItemStack(Items.IRON_INGOT,64);
        var source=List.of(original);
        var empty=ParallelLoot.reduce(source,POLICY,false,new Rolls(.90),false,()->ItemStack.EMPTY);
        assert empty.items().get(0).isEmpty():"Natural presence is exclusive at 90%";
        var surviving=ParallelLoot.reduce(List.of(new ItemStack(Items.IRON_INGOT,20)),POLICY,false,new Rolls(.89),false,()->ItemStack.EMPTY);
        assert surviving.items().get(0).getCount()==16:"Natural presence and 80% quantity are independent";
        assert original.getCount()==64:"Input/source inventory remains unchanged";
        var base=ParallelLoot.reduce(source,POLICY,true,new Rolls(.99),false,()->ItemStack.EMPTY);
        assert base.items().get(0).getCount()==19:"PLAYER never rolls away its whole inventory; 64 * 30% rounds to 19";
        var box=new ItemStack(Items.SHULKER_BOX);
        var inside=new ItemStack(Items.IRON_INGOT,10).save(new CompoundTag());inside.putByte("Slot",(byte)0);
        var contents=new ListTag();contents.add(inside);box.getOrCreateTagElement("BlockEntityTag").put("Items",contents);
        var nested=ParallelLoot.reduce(List.of(box),POLICY,false,new Rolls(.1,.1),false,()->ItemStack.EMPTY);
        assert nested.items().get(0).getCount()==1:"Surviving shulker shell does not get a quantity reduction";
        assert nested.items().get(0).getTagElement("BlockEntityTag").getList("Items",10).getCompound(0).getByte("Count")==8:"Nested contents use the same natural policy once";
        assert box.getTagElement("BlockEntityTag").getList("Items",10).getCompound(0).getByte("Count")==10:"Nested source NBT is untouched";
        var variants=new java.util.ArrayList<ItemStack>();
        for(int i=0;i<5;i++){var variant=new ItemStack(Items.IRON_INGOT,64);variant.getOrCreateTag().putInt("variant",i);variants.add(variant);}
        var capped=ParallelLoot.reduce(variants,POLICY,false,new Rolls(.1),false,()->ItemStack.EMPTY);
        assert capped.items().stream().mapToInt(ItemStack::getCount).sum()==32:"Same-ID NBT variants share natural physical-container cap";
        var uncapped=ParallelLoot.reduce(variants,POLICY,true,new Rolls(),false,()->ItemStack.EMPTY);
        assert uncapped.items().stream().mapToInt(ItemStack::getCount).sum()==96:"PLAYER quantity is not limited by the natural cap";
        assert capped.items().get(0).getTag().getInt("variant")==0:"Cap does not erase NBT";
        var huge=new java.util.ArrayList<ItemStack>();
        for(int i=0;i<10;i++)huge.add(new ItemStack(Items.STONE,1_073_741_823));
        var large=ParallelLoot.reduce(huge,POLICY,true,new Rolls(),false,()->ItemStack.EMPTY);
        assert large.items().stream().mapToLong(ItemStack::getCount).sum()==3L*1_073_741_823:"Base stock has no 32-bit aggregate cap";
        var natural=ParallelLoot.reduce(huge,POLICY,false,new Rolls(.1),false,()->ItemStack.EMPTY);
        assert natural.items().stream().mapToLong(ItemStack::getCount).sum()==32:"The ordinary cap still applies";
        var shells=new java.util.ArrayList<ItemStack>();
        for(int i=0;i<34;i++)shells.add(new ItemStack(Items.SHULKER_BOX));
        var cappedBoxes=ParallelLoot.reduce(shells,POLICY,false,new Random(2){@Override public double nextDouble(){return 0;}},false,()->ItemStack.EMPTY);
        assert cappedBoxes.items().stream().filter(s->!s.isEmpty()).count()==32:"Nonstackable natural shells still obey per-ID cap";
        var reward=ParallelLoot.reduce(source,POLICY,false,new Rolls(.99,.001),true,()->new ItemStack(Items.STICK));
        assert reward.rewardAdded()&&reward.items().get(0).is(Items.STICK):"Independent reward survives failed ordinary roll";
        System.out.println("PASS parallel loot: natural 90% presence / 80% quantity / cap 32, PLAYER 100% / 30% uncapped, nested source immutability");
    }
}
