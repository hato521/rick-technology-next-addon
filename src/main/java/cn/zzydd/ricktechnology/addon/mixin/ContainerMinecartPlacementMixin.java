package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.ContainerProvenance;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.MinecartItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value=MinecartItem.class,remap=false)
public abstract class ContainerMinecartPlacementMixin {
    @WrapOperation(method="m_6225_",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;m_7967_(Lnet/minecraft/world/entity/Entity;)Z"),remap=false)
    private boolean rtaddon$placedStorageCart(Level level,Entity entity,Operation<Boolean> original,@Local(argsOnly=true) UseOnContext context){
        boolean added=original.call(level,entity);
        if(added&&context.getPlayer() instanceof ServerPlayer)ContainerProvenance.placedCart(entity);
        return added;
    }
}
