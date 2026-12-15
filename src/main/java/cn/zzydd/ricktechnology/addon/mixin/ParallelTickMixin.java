package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.ParallelRecovery;
import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import java.util.function.BooleanSupplier;

/** Unwind a failed addon world before its lifecycle owner migrates players and saves it. */
@Mixin(value=ServerLevel.class,remap=false)
public abstract class ParallelTickMixin {
    @Shadow private boolean f_8557_;
    @WrapMethod(method="m_8793_",remap=false)
    private void rtaddon$tick(BooleanSupplier time,Operation<Void> original) {
        var level=(ServerLevel)(Object)this;
        if(ParallelRecovery.recovering(level))return;
        try{original.call(time);}
        catch(RuntimeException failure) {
            if(!ParallelRecovery.handles(level,failure))throw failure;
            f_8557_=false;
        }
    }
    @WrapMethod(method="m_8647_",remap=false)
    private void rtaddon$entity(Entity entity,Operation<Void> original) {
        var level=(ServerLevel)(Object)this;
        if(ParallelRecovery.recovering(level))return;
        try{
            original.call(entity);
            // City players retain their end-of-server-tick check for network-driven movement.
            if (!(entity instanceof ServerPlayer)) CitadelAccess.recallIfOutside(level, entity);
        }
        catch(RuntimeException failure){if(!ParallelRecovery.handles(level,failure))throw failure;}
    }
    @WrapMethod(method="m_8662_",remap=false)
    private void rtaddon$passenger(Entity vehicle,Entity passenger,Operation<Void> original) {
        var level=(ServerLevel)(Object)this;
        if(ParallelRecovery.recovering(level))return;
        try{
            original.call(vehicle,passenger);
            if (!(passenger instanceof ServerPlayer)) CitadelAccess.recallIfOutside(level, passenger);
        }
        catch(RuntimeException failure){if(!ParallelRecovery.handles(level,failure))throw failure;}
    }
}
