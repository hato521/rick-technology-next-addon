package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.parallel.theme.ParallelThemeScan;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** Server thread, one newly admitted parcel. Only the natural volume the house will actually
 * replace is checked. A distant underground dungeon must stay intact, not veto the surface. */
final class ResidenceTerrain {
    private static final int MAX_WRITES = 2048;
    private static final OrePolicy ORES = new OrePolicy(Set.of("rick_technology:sub_aether_ore",
            "rick_technology:aether_ore", "rick_technology:super_aether_ore"));
    private final BoundingBox plot;
    private final int slope, basement;
    private final List<Integer> heights = new ArrayList<>();
    private int wet = Integer.MIN_VALUE;
    private int column;

    ResidenceTerrain(BoundingBox plot, int slope, int basement) {
        this.plot = plot;
        this.slope = slope;
        this.basement = basement;
    }

    void sample(LevelChunk chunk) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i=0; i<256; i++) {
            int x=chunk.getPos().getBlockX(i&15), z=chunk.getPos().getBlockZ(i>>4);
            if (!inside(x,z)) continue;
            int y=land(chunk,x,z,pos);
            if (chunk.getBlockState(pos.set(x,y,z)).getFluidState().is(FluidTags.WATER)) wet=Math.max(wet,y);
            heights.add(y);
        }
    }

    int surface(ServerLevel level) {
        heights.sort(Integer::compareTo);
        // The median limits cuts on hills. Water and flooded universes get a dry island,
        // including the basement, at least one block above the adjacent waterline.
        int ground=heights.get(heights.size()/2);
        return Mth.clamp(Math.max(ground,wet+1),level.getMinBuildHeight()+basement+2,level.getMaxBuildHeight()-27);
    }

    int range() {return heights.get(heights.size()-1)-heights.get(0);}
    boolean water() {return wet!=Integer.MIN_VALUE;}

    boolean visitor(ServerLevel level) {
        for (var player : level.players()) {
            int x=player.getBlockX(), z=player.getBlockZ();
            if (x>=plot.minX()-12 && x<=plot.maxX()+12 && z>=plot.minZ()-12 && z<=plot.maxZ()+12) return true;
        }
        return false;
    }

    private boolean inside(int x,int z) {
        return x>=plot.minX() && x<=plot.maxX() && z>=plot.minZ() && z<=plot.maxZ();
    }

    private static int land(LevelChunk chunk,int x,int z,BlockPos.MutableBlockPos pos) {
        int top=chunk.getHeight(Heightmap.Types.WORLD_SURFACE,x,z);
        int min=Math.max(chunk.getMinBuildHeight()+1,top-48);
        for (int y=top;y>min;y--) {
            var state=chunk.getBlockState(pos.set(x,y,z));
            if (!vegetation(state) || !state.getFluidState().isEmpty()) return y;
        }
        return min;
    }

    private static boolean vegetation(BlockState state) {
        return ParallelThemeScan.soft(state) || state.is(BlockTags.OVERWORLD_NATURAL_LOGS)
                || state.is(BlockTags.LEAVES) || state.is(BlockTags.FLOWERS) || state.is(Blocks.SUGAR_CANE)
                || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.BAMBOO) || state.is(Blocks.BAMBOO_SAPLING)
                || state.is(Blocks.AZALEA) || state.is(Blocks.FLOWERING_AZALEA) || state.is(Blocks.COCOA)
                || state.is(Blocks.CACTUS) || state.is(Blocks.PUMPKIN) || state.is(Blocks.MELON)
                || state.is(Blocks.MUSHROOM_STEM) || state.is(Blocks.BROWN_MUSHROOM_BLOCK)
                || state.is(Blocks.RED_MUSHROOM_BLOCK) || state.is(Blocks.LILY_PAD);
    }

    private static boolean terrain(BlockState state) {
        if (state.hasBlockEntity()) return false;
        if (state.isAir() || ORES.matches(state)) return true;
        if (!ParallelThemeScan.vanilla(state)) return false;
        return ParallelThemeScan.naturalGround(state) || vegetation(state)
                || state.is(BlockTags.OVERWORLD_CARVER_REPLACEABLES) || state.is(BlockTags.BASE_STONE_OVERWORLD)
                || state.is(BlockTags.TERRACOTTA) || state.is(BlockTags.ICE) || state.is(BlockTags.SNOW)
                || state.is(BlockTags.CORALS) || state.is(BlockTags.CORAL_BLOCKS)
                || state.is(Blocks.WATER) || state.is(Blocks.SEAGRASS) || state.is(Blocks.TALL_SEAGRASS)
                || state.is(Blocks.KELP) || state.is(Blocks.KELP_PLANT) || state.is(Blocks.BUBBLE_COLUMN)
                || state.is(Blocks.SANDSTONE) || state.is(Blocks.RED_SANDSTONE) || state.is(Blocks.CLAY)
                || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.MOSS_BLOCK) || state.is(Blocks.MUD)
                || state.is(Blocks.CALCITE) || state.is(Blocks.DRIPSTONE_BLOCK) || state.is(Blocks.POINTED_DRIPSTONE);
    }

    private int height(int x,int z,int land,int surface) {
        int edge=Math.min(Math.min(x-plot.minX(),plot.maxX()-x),Math.min(z-plot.minZ(),plot.maxZ()-z));
        if (edge>=slope) return surface;
        return surface + (land-surface)*(slope-edge)/(slope+1);
    }

    private int floor(LevelChunk chunk,int x,int z,int surface,int top) {
        // The basement needs a sealed bottom. Fill lower natural water or ravines down to
        // their bed without excavating any deeper rock outside that foundation.
        int bed=chunk.getHeight(Heightmap.Types.OCEAN_FLOOR,x,z);
        return Math.max(chunk.getMinBuildHeight()+1,Math.min(Math.min(surface-basement-1,top),bed+1));
    }

    String conflict(LevelChunk chunk,int surface) {
        var state=ParallelChunkState.state(chunk);
        if (state.getBoolean("base") || state.getBoolean("skipped") || chunk.getInhabitedTime()>0) return "used_chunk";
        for (var start:chunk.getAllStarts().values()) {
            if (!start.isValid()) continue;
            for (var piece:start.getPieces()) {
                var box=piece.getBoundingBox();
                if (box.maxY()>=surface-basement-1 && box.intersects(plot.minX(),plot.minZ(),plot.maxX(),plot.maxZ()))
                    return "structure";
            }
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i=0; i<256; i++) {
            int x=chunk.getPos().getBlockX(i&15), z=chunk.getPos().getBlockZ(i>>4);
            if (!inside(x,z)) continue;
            int h=height(x,z,land(chunk,x,z,pos),surface);
            int bottom=floor(chunk,x,z,surface,h);
            int top=chunk.getHeight(Heightmap.Types.WORLD_SURFACE,x,z);
            for (int y=top;y>=bottom;y--) {
                BlockState before=chunk.getBlockState(pos.set(x,y,z));
                if (before.hasBlockEntity()) return "block_entity";
                if (!terrain(before)) return "protected_block";
            }
        }
        return null;
    }

    /** Never start a second chunk in this tick. The structure is clipped separately after
     * the ground is ready, so a tall cut/fill cannot share a tick with another large edit. */
    boolean prepare(ServerLevel level,LevelChunk chunk,int surface) {
        var pos=new BlockPos.MutableBlockPos();
        int writes=0;
        if (column==0) {
            String conflict=conflict(chunk,surface);
            if (conflict!=null) throw new IllegalStateException("Smith site changed: "+chunk.getPos()+" "+conflict);
        }
        while(column<256) {
            int x=chunk.getPos().getBlockX(column&15), z=chunk.getPos().getBlockZ(column>>4);
            if (!inside(x,z)) { column++;continue; }
            int h=height(x,z,land(chunk,x,z,pos),surface);
            int bottom=floor(chunk,x,z,surface,h);
            int top=Math.max(h,chunk.getHeight(Heightmap.Types.WORLD_SURFACE,x,z));
            if(writes>0 && writes+top-bottom+1>MAX_WRITES) return false;
            for (int y=top;y>=bottom;y--) {
                BlockState after=(y>h?Blocks.AIR:y==h?Blocks.GRASS_BLOCK:y>=h-3?Blocks.DIRT:Blocks.STONE).defaultBlockState();
                BlockState before=chunk.getBlockState(pos.set(x,y,z));
                if (after==before || (before.isAir() && after.isAir())) continue;
                if (!terrain(before)) throw new IllegalStateException("Smith site occupied during placement at "+pos);
                level.setBlock(pos,after,Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE|Block.UPDATE_SUPPRESS_DROPS);
                writes++;
            }
            column++;
        }
        column=0;
        return true;
    }
}
