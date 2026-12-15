package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndAccess;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityPersistentStorage;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.function.Consumer;

/** Linked: ParallelEndSource. Read existing ordered entity storage, never load entities into the source. */
@Mixin(value = PersistentEntitySectionManager.class, remap = false)
public interface ParallelEndEntityManagerMixin extends ParallelEndAccess.Entities {
    @Accessor(value = "f_157493_", remap = false)
    EntityPersistentStorage<Entity> rtaddon$endStorage();
    @Accessor(value = "f_157495_", remap = false)
    EntitySectionStorage<Entity> rtaddon$endSections();
    @Invoker(value = "m_157512_", remap = false)
    boolean rtaddon$storeEntitySections(long chunk, Consumer<Entity> saved);
}
