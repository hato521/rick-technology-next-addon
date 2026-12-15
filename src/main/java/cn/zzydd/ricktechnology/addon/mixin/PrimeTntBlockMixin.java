package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.prime.PrimeExplosion;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.TntBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 【主附属】PrimeExplosion 允许彩蛋摧毁普通 TNT 块，仅跳过其连锁点燃。 */
@Mixin(value = TntBlock.class, remap = false)
public abstract class PrimeTntBlockMixin {
    @Inject(method = "m_7592_", at = @At("HEAD"), cancellable = true, remap = false, require = 1)
    private void rtaddon$preventPrimeChain(Level level, BlockPos pos, Explosion explosion, CallbackInfo ci) {
        if (PrimeExplosion.fromInvitation(explosion)) ci.cancel();
    }
}
