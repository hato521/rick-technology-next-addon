package cn.zzydd.ricktechnology.addon.parallel.end;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.chunk.storage.IOWorker;
import net.minecraft.world.level.dimension.end.DragonRespawnAnimation;
import net.minecraft.world.level.entity.EntityPersistentStorage;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;

import java.util.function.Consumer;

/** Narrow Mojmap/SRG bridges; installed by the five ParallelEnd* mixins, never reflective lookup. */
public final class ParallelEndAccess {
    private ParallelEndAccess() {}
    public interface Level {
        PersistentEntitySectionManager<Entity> rtaddon$endEntities();
    }
    public interface Entities {
        EntityPersistentStorage<Entity> rtaddon$endStorage();
        EntitySectionStorage<Entity> rtaddon$endSections();
        boolean rtaddon$storeEntitySections(long chunk, Consumer<Entity> saved);
    }
    public interface Storage {
        IOWorker rtaddon$endWorker();
    }
    public interface Fight {
        DragonRespawnAnimation rtaddon$endRespawnStage();
        void rtaddon$endPortal(boolean open);
        void rtaddon$endGateway(BlockPos position);
    }
    public interface Sentry {
        boolean rtaddon$endCanStay(BlockPos position, Direction face);
        void rtaddon$endAttach(Direction face);
    }
}
