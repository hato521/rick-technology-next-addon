package cn.zzydd.ricktechnology.addon.parallel.theme;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Mature invasion for ParallelThemeTerrain; ParallelChunkRules commits the complete plan once.
 * Four local planting cells share a 32-block patch decision. Whole plants are validated before
 * acceptance, so a protected machine or a budget limit cannot leave half a tree in a roof. */
public final class ParallelDerelictTerrain {
    public static final int MAX_CHANGES=1024;
    private static final long PATCH=0x444552454C494354L,PLANT=0x47524F575448L;
    private final ParallelThemeScan scan;
    private final Map<BlockPos,ParallelThemeTerrain.Change> changes=new LinkedHashMap<>();

    private ParallelDerelictTerrain(ParallelThemeScan scan){this.scan=scan;}

    public static List<ParallelThemeTerrain.Change> plan(ParallelThemeScan scan,UUID id){
        if(scan.buildings().isEmpty())return List.of();
        int bx=scan.chunk().getPos().getMinBlockX(),bz=scan.chunk().getPos().getMinBlockZ();
        long patch=ParallelThemeTerrain.regionSeed(id,Math.floorDiv(bx,32),Math.floorDiv(bz,32),PATCH);
        if(ParallelThemeTerrain.unit(patch)>.70)return List.of();
        var planner=new ParallelDerelictTerrain(scan);
        // Radius-three crowns fit each 8x8 cell; no neighboring chunk or partial crown is needed.
        for(int dz:new int[]{4,11})for(int dx:new int[]{4,11}){
            int x=bx+dx,z=bz+dz,y=scan.invasionGround(x,z);
            long seed=ParallelThemeTerrain.regionSeed(id,x,z,PLANT);
            if(planner.validGround(y)&&nearBuilding(scan,x,y,z)&&ParallelThemeTerrain.unit(seed)<.70)
                planner.plant(x,y,z,seed);
        }
        planner.carpet(bx,bz,patch);
        planner.rubble(patch);
        return List.copyOf(planner.changes.values());
    }

    private static boolean nearBuilding(ParallelThemeScan scan,int x,int y,int z){
        for(var pos:scan.buildings())if(Math.abs(pos.getX()-x)<=6&&Math.abs(pos.getZ()-z)<=6
            &&pos.getY()>=y&&pos.getY()<=y+12&&scan.confirmedBuilding(pos))return true;
        return false;
    }
    private boolean validGround(int y){
        return y>=scan.chunk().getMinBuildHeight()+5&&y<scan.chunk().getMaxBuildHeight()-14;
    }
    private static int choose(long seed,int count){return (int)Long.remainderUnsigned(ParallelThemeTerrain.mix(seed),count);}

    private void plant(int x,int y,int z,long seed){
        int height=8+choose(seed^0x41L,3),kind=choose(seed^0x71L,3);
        Map<BlockPos,BlockState> plant=new LinkedHashMap<>();
        if(kind==0)azalea(plant,x,y,z,height,seed);
        else mushroom(plant,x,y,z,height,kind==1);
        for(var pos:plant.keySet())if(!scan.invasionReplaceable(pos.getX(),pos.getY(),pos.getZ()))return;
        if(changes.size()+plant.size()+1>MAX_CHANGES)return;
        for(var part:plant.entrySet())put(part.getKey(),part.getValue(),true);
        put(new BlockPos(x,y,z),(kind==0?Blocks.ROOTED_DIRT:Blocks.MYCELIUM).defaultBlockState(),true);
    }

    private static void mushroom(Map<BlockPos,BlockState> plant,int x,int y,int z,int height,boolean brown){
        if(brown){
            for(int dx=-3;dx<=3;dx++)for(int dz=-3;dz<=3;dz++){
                if(Math.abs(dx)==3&&Math.abs(dz)==3)continue;
                plant.put(new BlockPos(x+dx,y+height,z+dz),Blocks.BROWN_MUSHROOM_BLOCK.defaultBlockState());
            }
        }else{
            for(int dy=height-3;dy<=height;dy++){
                int radius=dy==height?1:2;
                for(int dx=-radius;dx<=radius;dx++)for(int dz=-radius;dz<=radius;dz++){
                    if(dy<height&&Math.abs(dx)<radius&&Math.abs(dz)<radius)continue;
                    if(dy<height&&Math.abs(dx)==radius&&Math.abs(dz)==radius)continue;
                    plant.put(new BlockPos(x+dx,y+dy,z+dz),Blocks.RED_MUSHROOM_BLOCK.defaultBlockState());
                }
            }
        }
        // Native cap properties hide the stem-facing faces, keeping the familiar mature shape.
        for(int dy=1;dy<height;dy++)plant.put(new BlockPos(x,y+dy,z),Blocks.MUSHROOM_STEM.defaultBlockState());
        hideMushroomFaces(plant);
    }

    private static void hideMushroomFaces(Map<BlockPos,BlockState> plant){
        for(var part:plant.entrySet()){
            BlockPos p=part.getKey();BlockState state=part.getValue();
            for(var direction:net.minecraft.core.Direction.values()){
                var property=switch(direction){
                    case UP->BlockStateProperties.UP;case DOWN->BlockStateProperties.DOWN;
                    case NORTH->BlockStateProperties.NORTH;case SOUTH->BlockStateProperties.SOUTH;
                    case EAST->BlockStateProperties.EAST;case WEST->BlockStateProperties.WEST;
                };
                if(plant.containsKey(p.relative(direction)))state=state.setValue(property,false);
            }
            part.setValue(state);
        }
    }

    private static void azalea(Map<BlockPos,BlockState> plant,int x,int y,int z,int height,long seed){
        for(int dy=height-3;dy<=height;dy++){
            int radius=dy==height?1:dy==height-1?3:2;
            for(int dx=-radius;dx<=radius;dx++)for(int dz=-radius;dz<=radius;dz++){
                if(radius>1&&Math.abs(dx)==radius&&Math.abs(dz)==radius)continue;
                BlockPos pos=new BlockPos(x+dx,y+dy,z+dz);
                Block leaf=ParallelThemeTerrain.unit(seed^pos.asLong())<.35?Blocks.FLOWERING_AZALEA_LEAVES:Blocks.AZALEA_LEAVES;
                plant.put(pos,leaf.defaultBlockState().setValue(BlockStateProperties.PERSISTENT,true));
            }
        }
        for(int dy=1;dy<height;dy++)plant.put(new BlockPos(x,y+dy,z),Blocks.OAK_LOG.defaultBlockState());
        // Short native vines under the canopy; no growth task or entity is needed.
        BlockState vine=Blocks.VINE.defaultBlockState().setValue(BlockStateProperties.EAST,true);
        plant.put(new BlockPos(x-1,y+height-4,z),vine);
        plant.put(new BlockPos(x-1,y+height-5,z),vine);
    }

    private void carpet(int bx,int bz,long seed){
        for(int z=bz;z<bz+16;z++)for(int x=bx;x<bx+16;x++){
            int y=scan.invasionGround(x,z);
            if(!validGround(y)||!nearBuilding(scan,x,y,z))continue;
            long local=ParallelThemeTerrain.mix(seed^new BlockPos(x,y,z).asLong());
            if(ParallelThemeTerrain.unit(local)>.78)continue;
            // On a ground-floor building, the invasive carpet occupies its floor instead of
            // being hidden under it. Upper floors/roofs are only pierced by complete plants.
            if(scan.building(x,y+1,z)&&scan.invasionReplaceable(x,y+1,z))y++;
            BlockPos ground=new BlockPos(x,y,z),above=ground.above();
            if(!changes.containsKey(ground))put(ground,Blocks.MOSS_BLOCK.defaultBlockState(),false);
            if(!changes.containsKey(above)&&ParallelThemeScan.soft(scan.state(x,y+1,z))
                &&ParallelThemeTerrain.unit(local^0x19)<.45)
                put(above,(choose(local,3)==0?Blocks.FERN:Blocks.MOSS_CARPET).defaultBlockState(),false);
        }
    }

    private void rubble(long seed){
        int placed=0;
        for(var pos:scan.buildings()){
            if(placed==8||ParallelThemeTerrain.unit(seed^pos.asLong())>=.012)continue;
            BlockState source=scan.state(pos.getX(),pos.getY(),pos.getZ());
            if(!source.is(Blocks.STONE_BRICKS)&&!source.is(Blocks.MOSSY_STONE_BRICKS)
                &&!source.is(Blocks.COBBLESTONE)&&!source.is(Blocks.MOSSY_COBBLESTONE))continue;
            BlockPos floor=pos.below(),above=pos.above();
            if(!scan.invasionReplaceable(pos.getX(),pos.getY(),pos.getZ())||changes.containsKey(pos)
                ||!ParallelThemeScan.soft(scan.state(above.getX(),above.getY(),above.getZ())))continue;
            BlockState support=scan.state(floor.getX(),floor.getY(),floor.getZ());
            if(support==null||!support.isFaceSturdy(scan.chunk(),floor,net.minecraft.core.Direction.UP))continue;
            put(pos,Blocks.MOSSY_COBBLESTONE_SLAB.defaultBlockState(),false);placed++;
        }
    }

    private void put(BlockPos pos,BlockState state,boolean structural){
        if(changes.size()<MAX_CHANGES||changes.containsKey(pos))
            changes.put(pos,new ParallelThemeTerrain.Change(pos,state,structural));
    }
}
