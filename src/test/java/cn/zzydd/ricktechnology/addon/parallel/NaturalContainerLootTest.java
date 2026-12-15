package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public final class NaturalContainerLootTest {
    // Explicit historical policy keeps this existing behavior fixture independent of changed defaults.
    private static final UniverseOptions POLICY=new UniverseOptions(16,2,32768,4096,20,2,30,.5,
        .50,.10,.002,java.util.Set.of(),.005,.025,.10,.20,cn.zzydd.ricktechnology.addon.config.MirrorCaptureOptions.DEFAULTS);
    private static final Random ZERO=new Random(){@Override public double nextDouble(){return 0;}};
    private static final Random NO_ROLL=new Random(){@Override public double nextDouble(){throw new AssertionError("Already settled container must not roll again");}};
    public static void main(String[] args){
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        var slots=new ArrayList<>(List.of(new ItemStack(Items.IRON_INGOT,20),ItemStack.EMPTY));
        var state=new CompoundTag();
        assert NaturalContainerLoot.settle(slots,state,POLICY,false,ZERO,()->ItemStack.EMPTY);
        assert slots.get(0).getCount()==10:"Ordinary surviving contents retain 50%";
        assert state.getBoolean("complete");
        slots.set(0,new ItemStack(Items.IRON_INGOT,50));
        assert !NaturalContainerLoot.settle(slots,state.copy(),POLICY,false,NO_ROLL,()->ItemStack.EMPTY);
        assert slots.get(0).getCount()==50:"Reload and later player deposits do not reinitialize";
        var base=new ArrayList<>(List.of(new ItemStack(Items.IRON_INGOT,20)));
        assert NaturalContainerLoot.settle(base,new CompoundTag(),POLICY,true,ZERO,()->ItemStack.EMPTY);
        assert base.get(0).getCount()==2:"Base contents retain 10%";
        var badBox=new ItemStack(Items.SHULKER_BOX);
        badBox.getOrCreateTagElement("BlockEntityTag").putString("Items","invalid");
        var invalid=new ArrayList<>(List.of(new ItemStack(Items.IRON_INGOT,20),badBox));
        var incomplete=new CompoundTag();boolean rejected=false;
        try{NaturalContainerLoot.settle(invalid,incomplete,POLICY,false,ZERO,()->ItemStack.EMPTY);}
        catch(ParallelLoot.IncompleteInventoryException expected){rejected=true;}
        assert rejected&&!incomplete.getBoolean("complete")&&invalid.get(0).getCount()==20:"Failed preflight neither commits inventory nor marks completion";
        System.out.println("PASS natural container settlement: 50%/10% quantities, once across reload, player deposits untouched, atomic preflight");
    }
}
