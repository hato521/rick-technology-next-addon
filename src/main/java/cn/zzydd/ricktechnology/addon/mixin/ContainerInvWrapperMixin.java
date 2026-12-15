package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.ContainerProvenance;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.wrapper.InvWrapper;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value=InvWrapper.class,remap=false)
public abstract class ContainerInvWrapperMixin {
    @WrapMethod(method="insertItem",remap=false)
    private ItemStack rtaddon$observeInsertion(int slot,ItemStack incoming,boolean simulate,Operation<ItemStack> original){
        return ContainerProvenance.observeSlot(((InvWrapper)(Object)this).getInv(),slot,simulate,()->original.call(slot,incoming,simulate));
    }
}
