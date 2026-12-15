package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.ContainerParts;
import net.minecraft.world.Container;
import net.minecraft.world.CompoundContainer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value=CompoundContainer.class,remap=false)
public abstract class ContainerPartsMixin implements ContainerParts {
    @Shadow(remap=false) @Final private Container f_18910_;
    @Shadow(remap=false) @Final private Container f_18911_;
    public Container rtaddon$firstContainer(){return f_18910_;}
    public Container rtaddon$secondContainer(){return f_18911_;}
}
