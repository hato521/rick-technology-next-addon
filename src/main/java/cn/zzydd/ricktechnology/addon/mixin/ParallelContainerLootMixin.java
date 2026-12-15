/** 【主附属】包装首次填表，平行世界方块容器和箱式矿车延迟结算。 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.NaturalContainerLoot;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.Container;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value=LootTable.class,remap=false)
public abstract class ParallelContainerLootMixin {
    @WrapMethod(method="m_287188_",remap=false)
    private void rtaddon$settleNaturalLoot(Container container,LootParams params,long seed,Operation<Void> original){
        NaturalContainerLoot.fill(container,staged->original.call(staged,params,seed));
    }
}
