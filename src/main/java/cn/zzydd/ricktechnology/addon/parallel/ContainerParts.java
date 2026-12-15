package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.world.Container;

/** Read-only access to vanilla double-chest halves; no world lookup. */
public interface ContainerParts {
    Container rtaddon$firstContainer();
    Container rtaddon$secondContainer();
}
