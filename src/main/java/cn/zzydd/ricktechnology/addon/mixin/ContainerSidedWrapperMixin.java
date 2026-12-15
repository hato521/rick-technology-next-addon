package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.ContainerProvenance;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.wrapper.SidedInvWrapper;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value=SidedInvWrapper.class,remap=false)
public abstract class ContainerSidedWrapperMixin {
    @Shadow(remap=false) @Final protected WorldlyContainer inv;
    @Shadow(remap=false) @Final protected net.minecraft.core.Direction side;
    @WrapMethod(method="insertItem",remap=false)
    private ItemStack rtaddon$observeSidedInsertion(int slot,ItemStack incoming,boolean simulate,Operation<ItemStack> original){
        int physicalSlot=SidedInvWrapper.getSlot(inv,slot,side);
        return ContainerProvenance.observeSlot(inv,physicalSlot,simulate,()->original.call(slot,incoming,simulate));
    }
}
