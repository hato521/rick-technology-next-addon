package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.items.ItemStackHandler;
import java.util.List;

/** An unpublished machine must not be asked for a capability, even when it saves local Items. */
public final class MirrorInventorySafetyTest {
    private static final class ReentrantMachine extends BlockEntity implements ICapabilityProvider {
        final ItemStackHandler inventory=new ItemStackHandler(3);
        ReentrantMachine() {
            super(BlockEntityType.CHEST,BlockPos.ZERO,Blocks.CHEST.defaultBlockState());
            inventory.setStackInSlot(0,new ItemStack(Items.IRON_INGOT,64));
        }
        @Override protected void saveAdditional(CompoundTag data) {
            super.saveAdditional(data);data.put("MachineStorage",inventory.serializeNBT());
            data.putString("UnrelatedState","preserve");
        }
        @Override public <T> LazyOptional<T> getCapability(Capability<T> type,Direction side) {
            throw new AssertionError("Reentrant world read: capability queried before FULL publication");
        }
    }
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        var machine=new ReentrantMachine();var before=machine.saveWithFullMetadata();
        var plan=plan(machine);
        var changes=(List<?>)value(plan,"changes");
        assert changes.size()==1&&(Integer)value(plan,"preserved")==0:"Local serialized stock must be processed, not silently exempted";
        var changed=(CompoundTag)value(changes.get(0),"data");
        var inventory=new ItemStackHandler();inventory.deserializeNBT(changed.getCompound("MachineStorage"));
        int kept=inventory.getStackInSlot(0).getCount();
        assert kept==19||kept==20:"Normal PLAYER retention still applies";
        assert changed.getString("UnrelatedState").equals("preserve");
        assert machine.saveWithFullMetadata().equals(before):"Planning never mutates the source or live machine";
        System.out.println("PASS mirror inventory: serialized local stock, zero live capability queries");
    }
    private static Object plan(BlockEntity entity) {
        try {
            var type=Class.forName("cn.zzydd.ricktechnology.addon.parallel.MirrorInventories");
            var method=type.getDeclaredMethod("plan",net.minecraft.server.level.ServerLevel.class,List.class,
                boolean.class,UniverseOptions.class,boolean.class,long.class);method.setAccessible(true);
            return method.invoke(null,null,List.of(entity),true,UniverseOptions.DEFAULTS,true,37L);
        } catch(java.lang.reflect.InvocationTargetException failure) {
            if(failure.getCause() instanceof Error error)throw error;
            throw new AssertionError(failure.getCause());
        } catch(ReflectiveOperationException failure) {throw new AssertionError(failure);}
    }
    private static Object value(Object object,String name) {
        try {var method=object.getClass().getDeclaredMethod(name);method.setAccessible(true);return method.invoke(object);}
        catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
    }
}
