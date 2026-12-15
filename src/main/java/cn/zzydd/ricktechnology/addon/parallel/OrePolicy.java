/** 联动入口：ParallelChunkRules；固定8格单元只在副本首次初始化检查，完成状态由区块提交层持久化。 */
package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;
import java.util.random.RandomGenerator;

/** Forge's data-driven ore tag covers vanilla ore families, including ancient debris. */
public final class OrePolicy {
    private static final TagKey<Block> ORES=TagKey.create(Registries.BLOCK,new ResourceLocation("forge","ores"));
    private final Set<ResourceLocation> blocks;
    private final Set<TagKey<Block>> tags;
    public OrePolicy(Set<String> extra){
        var ids=new HashSet<ResourceLocation>();var tagged=new HashSet<TagKey<Block>>();tagged.add(ORES);
        for(String value:extra){
            boolean tag=value.startsWith("#");var id=new ResourceLocation(tag?value.substring(1):value);
            if(tag)tagged.add(TagKey.create(Registries.BLOCK,id));else ids.add(id);
        }
        blocks=Set.copyOf(ids);tags=Set.copyOf(tagged);
    }
    public boolean matches(BlockState state){
        if(blocks.contains(BuiltInRegistries.BLOCK.getKey(state.getBlock())))return true;
        for(var tag:tags)if(state.is(tag))return true;
        return false;
    }
    /** Origin alone determines copy risk; WAR/DERELICT/PRISTINE never enter this decision. */
    public static double retention(UniverseCatalog.Kind origin,UniverseOptions options){
        return switch(origin){
            case MIRROR->options.mirrorDenseOreRetention();
            case SAME_SEED_FRESH->options.freshDenseOreRetention();
            case DIFFERENT_SEED->options.differentDenseOreRetention();
        };
    }
    public static List<BlockPos> removals(Collection<BlockPos> orePositions,UniverseCatalog.Kind origin,
            UniverseOptions options,RandomGenerator random){
        double removalChance=1.0-retention(origin,options);
        Map<BlockPos,List<BlockPos>> cells=new TreeMap<>();
        for(BlockPos pos:orePositions){
            var cell=new BlockPos(Math.floorDiv(pos.getX(),8),Math.floorDiv(pos.getY(),8),Math.floorDiv(pos.getZ(),8));
            cells.computeIfAbsent(cell,ignored->new ArrayList<>()).add(pos.immutable());
        }
        List<BlockPos> removed=new ArrayList<>();
        for(var positions:cells.values())if(positions.size()>UniverseOptions.ORE_THRESHOLD){
            positions.sort(Comparator.naturalOrder());
            for(BlockPos pos:positions)if(random.nextDouble()<removalChance)removed.add(pos);
        }
        return List.copyOf(removed);
    }
}
