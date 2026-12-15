package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.monster.Shulker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Linked: ParallelEndEntities. Validate the actual native attachment/collision rule without teleporting a sentry. */
@Mixin(value = Shulker.class, remap = false)
public interface ParallelEndShulkerMixin extends ParallelEndAccess.Sentry {
    @Invoker(value = "m_149785_", remap = false)
    boolean rtaddon$endCanStay(BlockPos position, Direction face);
    @Invoker(value = "m_149788_", remap = false)
    void rtaddon$endAttach(Direction face);
}
