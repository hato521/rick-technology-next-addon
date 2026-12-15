package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Supplier;

@Mixin(value = Block.class, remap = false)
public abstract class CitadelBlockDropMixin {
    @Inject(method = "m_152440_", at = @At("HEAD"), cancellable = true, remap = false)
    private static void rtaddon$cityResource(Level level, Supplier<ItemEntity> drop, ItemStack stack, CallbackInfo callback) {
        if (CitadelAccess.isCitadel(level.dimension())) callback.cancel();
    }

    @Inject(method = "m_49805_", at = @At("HEAD"), cancellable = true, remap = false)
    private void rtaddon$cityExperience(ServerLevel level, BlockPos position, int amount, CallbackInfo callback) {
        if (CitadelAccess.isCitadel(level.dimension())) callback.cancel();
    }
}
