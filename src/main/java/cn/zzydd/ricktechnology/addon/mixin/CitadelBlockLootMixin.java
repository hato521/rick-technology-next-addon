package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(value = BlockBehaviour.class, remap = false)
public abstract class CitadelBlockLootMixin {
    @Inject(method = "m_49635_", at = @At("HEAD"), cancellable = true, remap = false)
    private void rtaddon$cityLoot(BlockState state, LootParams.Builder params, CallbackInfoReturnable<List<ItemStack>> callback) {
        if (CitadelAccess.isCitadel(params.getLevel().dimension())) callback.setReturnValue(List.of());
    }
}
