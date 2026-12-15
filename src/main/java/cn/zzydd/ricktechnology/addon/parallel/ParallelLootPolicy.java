package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.UniverseOptions;

/** Linked: ParallelLoot; MirrorInventories/NaturalContainerLoot resolve ContainerProvenance,
 * including the existing UNKNOWN fallback, before selecting this world-independent policy.
 * Addon ruins bypass the reducer; return-trip settlement never consults this policy. */
public record ParallelLootPolicy(double presenceChance,double quantityRetention,int itemCap) {
    public static ParallelLootPolicy forContainer(UniverseOptions options,boolean playerOrBase) {
        return playerOrBase
            ?new ParallelLootPolicy(1.0,options.baseRetention(),Integer.MAX_VALUE)
            :new ParallelLootPolicy(options.ordinaryContainerChance(),options.ordinaryRetention(),options.ordinaryItemCap());
    }
}
