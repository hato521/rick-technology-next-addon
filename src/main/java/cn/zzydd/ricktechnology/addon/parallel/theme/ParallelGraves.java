package cn.zzydd.ricktechnology.addon.parallel.theme;

import cn.zzydd.ricktechnology.addon.parallel.ParallelRuinLootProfile;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Three actual silhouettes: a hedge cross, a stone tomb bed and an upright memorial.
 * Geometry is deliberately small enough to validate as one complete local piece. */
public final class ParallelGraves {
    private ParallelGraves(){}

    static ParallelRuinPiece create(ParallelThemeTerrain.GraveSite site,int y){
        int x=site.x(),z=site.z();
        var piece=new ParallelRuinPiece();
        for(int dx=-2;dx<=2;dx++)for(int dz=-1;dz<=3;dz++)
            for(int dy=1;dy<=4;dy++)piece.put(x+dx,y+dy,z+dz,Blocks.AIR.defaultBlockState());
        int style=style(site);
        if(style==0)hedgeCross(piece,x,y,z);
        else if(style==1)stoneBed(piece,x,y,z);
        else memorial(piece,x,y,z);
        if(site.hasSupply())piece.container(x,y-1,z,site.seed()^0x425552494544L,true,ParallelRuinLootProfile.WAR_GRAVE);
        piece.identify(cn.zzydd.ricktechnology.addon.parallel.structure.ParallelStructureKind.values()[6+style],new net.minecraft.core.BlockPos(x,y+1,z));
        return piece;
    }
    public static int style(ParallelThemeTerrain.GraveSite site){
        return (int)Long.remainderUnsigned(ParallelThemeTerrain.mix(site.seed()^0x47524156454B494EL),3);
    }

    private static void hedgeCross(ParallelRuinPiece p,int x,int y,int z){
        BlockState stone=Blocks.MOSSY_STONE_BRICKS.defaultBlockState();
        for(int dy=1;dy<=4;dy++)p.put(x,y+dy,z,stone);
        p.put(x-1,y+3,z,stone);p.put(x+1,y+3,z,stone);
        BlockState leaves=Blocks.OAK_LEAVES.defaultBlockState().setValue(BlockStateProperties.PERSISTENT,true);
        for(int dz=0;dz<=3;dz++){
            p.put(x-2,y+1,z+dz,leaves);p.put(x+2,y+1,z+dz,leaves);
            if(dz>0)p.put(x,y,z+dz,Blocks.COARSE_DIRT.defaultBlockState());
        }
        p.put(x-1,y+1,z+1,Blocks.GRASS.defaultBlockState());
        p.put(x+1,y+1,z+2,Blocks.FERN.defaultBlockState());
        p.put(x-1,y+1,z+3,leaves);p.put(x+1,y+1,z+3,leaves);
    }

    private static void stoneBed(ParallelRuinPiece p,int x,int y,int z){
        BlockState wall=Blocks.MOSSY_COBBLESTONE_WALL.defaultBlockState();
        for(int dy=1;dy<=4;dy++)p.put(x,y+dy,z,wall);
        p.put(x-1,y+3,z,Blocks.MOSSY_COBBLESTONE.defaultBlockState());
        p.put(x+1,y+3,z,Blocks.MOSSY_COBBLESTONE.defaultBlockState());
        for(int dz=1;dz<=3;dz++){
            p.put(x,y,z+dz,Blocks.COARSE_DIRT.defaultBlockState());
            p.put(x,y+1,z+dz,Blocks.MOSSY_COBBLESTONE_SLAB.defaultBlockState());
            for(int dx:new int[]{-1,1})p.put(x+dx,y+1,z+dz,Blocks.MOSSY_STONE_BRICK_STAIRS.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING,dx<0?Direction.EAST:Direction.WEST));
        }
        p.put(x-1,y+1,z,Blocks.MOSSY_COBBLESTONE_SLAB.defaultBlockState());
        p.put(x+1,y+1,z,Blocks.MOSSY_COBBLESTONE_SLAB.defaultBlockState());
        p.put(x+2,y+1,z+1,Blocks.ORANGE_TULIP.defaultBlockState());
        p.put(x-2,y+1,z+3,Blocks.WHITE_TULIP.defaultBlockState());
    }

    private static void memorial(ParallelRuinPiece p,int x,int y,int z){
        for(int dx=-1;dx<=1;dx++)p.put(x+dx,y+1,z,Blocks.POLISHED_ANDESITE.defaultBlockState());
        p.put(x,y+2,z,Blocks.CHISELED_STONE_BRICKS.defaultBlockState());
        p.put(x,y+3,z,Blocks.STONE_BRICK_SLAB.defaultBlockState());
        for(int dz=1;dz<=3;dz++){
            p.put(x,y,z+dz,Blocks.ROOTED_DIRT.defaultBlockState());
            for(int dx:new int[]{-1,1})p.put(x+dx,y+1,z+dz,Blocks.STONE_BRICK_SLAB.defaultBlockState());
        }
        p.put(x,y+1,z+3,Blocks.STONE_BRICK_SLAB.defaultBlockState());
        p.put(x,y+1,z+1,Blocks.WITHER_ROSE.defaultBlockState());
        p.put(x-1,y+2,z,Blocks.WHITE_CANDLE.defaultBlockState());
        p.put(x+1,y+2,z,Blocks.WHITE_CANDLE.defaultBlockState());
    }
}
