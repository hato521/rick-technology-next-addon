package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.UniverseBorders;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 【本体】扩展本体黄枪 pass，复用其边境伤害取消及 BTC 服务端能力。
 * Linked: UniverseBorders owns the player/universe lifetime; native dimensions retain the original policy. */
@Mixin(targets="cn.zzydd.mcmod.rick_technology.api.RickTechnologyApi", remap=false)
public abstract class ParallelBorderPassMixin {
    @ModifyReturnValue(method="hasYellowBorderPass", at=@At("RETURN"), remap=false)
    private static boolean rtaddon$persistentPass(boolean original, Entity entity) {
        return original || UniverseBorders.exempt(entity);
    }
}
