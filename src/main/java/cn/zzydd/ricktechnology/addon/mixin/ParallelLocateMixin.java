package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.structure.ParallelLocate;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.ResourceOrTagKeyArgument;
import net.minecraft.server.commands.LocateCommand;
import net.minecraft.world.level.levelgen.structure.Structure;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Only addon-only structure selections use post-FULL verification. Vanilla selections retain their body. */
@Mixin(value=LocateCommand.class,remap=false)
public abstract class ParallelLocateMixin {
    @Inject(method="m_214471_",at=@At("HEAD"),cancellable=true,remap=false)
    private static void rtaddon$locate(CommandSourceStack source,ResourceOrTagKeyArgument.Result<Structure> argument,CallbackInfoReturnable<Integer> cir){
        if(ParallelLocate.start(source,argument))cir.setReturnValue(1);
    }
}
