package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.ContainerProvenance;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value=HopperBlockEntity.class,remap=false)
public abstract class ContainerHopperProvenanceMixin {
    @WrapMethod(method="m_59326_",remap=false)
    private static ItemStack rtaddon$observeHopper(Container source,Container destination,ItemStack incoming,Direction side,Operation<ItemStack> original){
        return ContainerProvenance.observeTransfer(destination,()->original.call(source,destination,incoming,side));
    }
}
