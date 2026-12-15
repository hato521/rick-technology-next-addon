package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.upgrade.CarriedContainers;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.capabilities.CapabilityProvider;
import org.spongepowered.asm.mixin.Mixin;

/** Linked: ModuleStackMixin. Equipped inventories save timer snapshots into saved copies only. */
@Mixin(value=CapabilityProvider.class,remap=false)
public abstract class CarriedCapsSaveMixin {
    @WrapMethod(method="serializeCaps",remap=false)
    private CompoundTag rtaddon$equippedClockSnapshot(Operation<CompoundTag> original) {
        return (Object)this instanceof ServerPlayer
            ?CarriedContainers.savePlayerCaps(()->original.call()):original.call();
    }
}
