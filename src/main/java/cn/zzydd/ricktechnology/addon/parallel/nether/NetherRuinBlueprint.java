package cn.zzydd.ricktechnology.addon.parallel.nether;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import java.util.ArrayList;
import java.util.List;

/** Pure, bounded per-chunk geometry. Unlike overworld ParallelRuinPiece.container this
 * builder has NO trap/spawner/guard branch; both fixed ordinals are always barrels.
 * Each cell is a function of the saved structure seed and local coordinates, not RNG order. */
public final class NetherRuinBlueprint {
    private NetherRuinBlueprint(){}
    public record Change(BlockPos pos,BlockState state){}
    public record Supply(BlockPos pos,int ordinal,long seed){}
    public record Slice(NetherRuinPlanner.Site site,int floorY,ChunkPos chunk,List<Change> blocks,List<Supply> supplies){
        public Slice{blocks=List.copyOf(blocks);supplies=List.copyOf(supplies);}
    }
    public static boolean footing(NetherRuinPlanner.Site site,int u,int v){
        return (u>=1&&u<=3||u>=site.width()-4&&u<=site.width()-2)
            &&(v>=1&&v<=3||v>=site.depth()-4&&v<=site.depth()-2);
    }
    /** Survey the actual silhouette plus two blocks of walkable headroom, not an empty full-height box.
     * Linked: NetherRuinPlanner.sample; construction still never excavates solid terrain. */
    public static int clearance(NetherRuinPlanner.Site site,int u,int v){
        for(int y=site.height()-5;y>=3;y--)if(block(site,u,y,v)!=null)return y+1;
        return 3;
    }
    public static Slice slice(NetherRuinPlanner.Site site,int floorY,ChunkPos chunk){
        if(!site.intersects(chunk))throw new IllegalArgumentException("Chunk outside Nether ruin");
        if(floorY<NetherRuinPlanner.MIN_FLOOR||floorY+site.height()-4>NetherRuinPlanner.ROOF_LIMIT)
            throw new IllegalArgumentException("Ruin outside underground envelope");
        var blocks=new ArrayList<Change>();var supplies=new ArrayList<Supply>(2);
        for(int z=Math.max(site.z(),chunk.getMinBlockZ());z<=Math.min(site.z()+site.spanZ()-1,chunk.getMaxBlockZ());z++)
            for(int x=Math.max(site.x(),chunk.getMinBlockX());x<=Math.min(site.x()+site.spanX()-1,chunk.getMaxBlockX());x++){
                int u=site.u(x,z),v=site.v(x,z);
                for(int y=-site.foundationDepth();y<site.height()-4;y++){
                    Block block=block(site,u,y,v);
                    if(block!=null)blocks.add(new Change(new BlockPos(x,floorY+y,z),block.defaultBlockState()));
                }
            }
        for(int ordinal=0;ordinal<2;ordinal++){
            var pos=site.container(ordinal,floorY);
            if(new ChunkPos(pos).equals(chunk))supplies.add(new Supply(pos,ordinal,site.containerSeed(ordinal)));
        }
        return new Slice(site,floorY,chunk,blocks,supplies);
    }
    private static Block block(NetherRuinPlanner.Site site,int u,int y,int v){
        if(y<0)return footing(site,u,v)?(site.kind()==NetherRuinKind.SUPPLY_BRIDGE?Blocks.NETHER_BRICKS:Blocks.BASALT):null;
        boolean container=u==3&&v==3||u==site.width()-4&&v==site.depth()-4;
        if(container&&y==1)return Blocks.BARREL;
        if(container&&y==2)return null; // headroom; never replace with a wall or a fungus
        return switch(site.kind()){
            case ARTILLERY->artillery(site,u,y,v);
            case SUPPLY_BRIDGE->bridge(site,u,y,v);
            case ENERGY_STATION->energy(site,u,y,v);
            case FUNGAL_LAB->laboratory(site,u,y,v);
        };
    }
    private static Block artillery(NetherRuinPlanner.Site s,int u,int y,int v){
        int w=s.width(),d=s.depth(),top=s.height()-5,middle=d/2;
        if(y==0)return (u+v)%5==0?Blocks.BASALT:Blocks.POLISHED_BLACKSTONE_BRICKS;
        // Four battered vertical supports make the full-height silhouette readable.
        if((u==1||u==w-2)&&(v==1||v==d-2))
            return y==top?Blocks.CHISELED_POLISHED_BLACKSTONE:Blocks.POLISHED_BASALT;
        if(y<=2&&(u==0||u==w-1||v==0||v==d-1)&&damage(s,u,y,v)>2)return Blocks.BLACKSTONE;
        int baseX=w/3,radius=Math.max(3,Math.min(w,d)/6);
        if(y<=3&&Math.abs(u-baseX)+Math.abs(v-middle)<=radius)return Blocks.POLISHED_BLACKSTONE;
        int axis=Math.min(top-1,Math.max(3,top/2)),dv=Math.abs(v-middle);
        // Hollow static gun barrel and a separate, lowered broken tip, no entities.
        if(u>=baseX&&u<w-3&&u!=w*3/4&&u!=w*3/4+1){
            int localY=u>w*3/4?y+2:y,deltaY=Math.abs(localY-axis);
            if(dv<=2&&deltaY<=2&&(dv==2||deltaY==2))return Blocks.SMOOTH_BASALT;
        }
        if(u==baseX-2&&Math.abs(v-middle)<=3&&y<=axis+2)return Blocks.POLISHED_BLACKSTONE_BRICKS;
        if(y<=Math.min(5,top)&&u%8==2&&(v==1||v==d-2))return Blocks.IRON_BARS;
        if((u==2||u==w-3)&&(v==2||v==d-3)&&y>=top-4)return Blocks.CHAIN;
        return null;
    }
    private static Block bridge(NetherRuinPlanner.Site s,int u,int y,int v){
        int w=s.width(),d=s.depth(),top=s.height()-5;
        int gap=Math.max(2,w/16),center=w/2,half=Math.max(3,d/6),middle=d/2;
        boolean broken=Math.abs(u-center)<gap;
        boolean platform=u<w/4||u>=w-w/4;
        boolean deck=platform||Math.abs(v-middle)<=half;
        if(y==0&&deck&&!broken)return (u+v)%4==0?Blocks.CRACKED_NETHER_BRICKS:Blocks.POLISHED_BLACKSTONE_BRICKS;
        if(broken)return null;
        if((u==2||u==w-3)&&(v==2||v==d-3))return Blocks.NETHER_BRICKS;
        if(y==top&&(u==2||u==w-3)&&v>=2&&v<=d-3)return Blocks.NETHER_BRICKS;
        boolean edge=platform?(v==0||v==d-1):Math.abs(v-middle)==half;
        if(y==1&&edge&&damage(s,u,y,v)>1)return Blocks.NETHER_BRICK_FENCE;
        if((u==3||u==w-4)&&(v==2||v==d-3)&&y>2)return Blocks.CHAIN;
        // Staggered abutments at the two torn ends.
        if(y<=2&&Math.abs(u-center)==gap&&Math.abs(v-middle)<=half&&damage(s,u,y,v)>5)return Blocks.BLACKSTONE;
        return null;
    }
    private static Block energy(NetherRuinPlanner.Site s,int u,int y,int v){
        int w=s.width(),d=s.depth(),top=s.height()-5,wallTop=Math.max(3,top-4);
        if(y==0)return (u+v)%7==0?Blocks.POLISHED_BLACKSTONE:Blocks.SMOOTH_BASALT;
        // Small sealed lava cells: solid base, four sides, glass cap. No exposed source
        // is created by a broken-window variant and no neighboring chunk is updated.
        // World-aligned centers keep each entire cell in ONE chunk under all rotations
        // and configured dimensions; an early slice cannot publish half an open lava tank.
        var world=s.position(u,0,v);
        int tx=world.getX()-s.x(),tz=world.getZ()-s.z();
        int tank1=8,tank2=((s.spanX()-11)/16)*16+8,tankZ=8;
        boolean tank=(Math.abs(tx-tank1)<=2||Math.abs(tx-tank2)<=2)&&Math.abs(tz-tankZ)<=2;
        if(tank&&y<=3){
            boolean inner=(Math.abs(tx-tank1)<=1||Math.abs(tx-tank2)<=1)&&Math.abs(tz-tankZ)<=1;
            if(y==1)return Blocks.BLACKSTONE;
            if(y==3)return Blocks.GLASS;
            return inner?Blocks.LAVA:Blocks.POLISHED_BLACKSTONE_BRICKS;
        }
        boolean wall=(u==1||u==w-2)&&v>=1&&v<d-1||(v==1||v==d-2)&&u>=1&&u<w-1;
        if(wall&&y<=wallTop){
            if(u>=w/2-1&&u<=w/2+1&&v==1&&y<=3)return null;
            if(y>=3&&y<=wallTop-1&&(u+v)%6>1)return damage(s,u,y,v)>3?Blocks.GLASS:null;
            return Blocks.POLISHED_BASALT;
        }
        if(y==wallTop&&u>1&&u<w-2&&v>1&&v<d-2&&damage(s,u,y,v)>2)return Blocks.BASALT;
        // Ruptured chimney and hanging service chains.
        if(Math.abs(u-w/2)<=1&&Math.abs(v-d*3/4)<=1&&y>wallTop)
            return u==w/2&&v==d*3/4?null:Blocks.POLISHED_BASALT;
        if((u==3||u==w-4)&&v==d/2&&y>2&&y<wallTop)return Blocks.CHAIN;
        return null;
    }
    private static Block laboratory(NetherRuinPlanner.Site s,int u,int y,int v){
        int w=s.width(),d=s.depth(),top=s.height()-5,roof=Math.max(3,top/2);
        if(y==0)return (u+v)%4==0?Blocks.BLACKSTONE:Blocks.NETHER_BRICKS;
        for(int i=0;i<2;i++){
            int du=Math.abs(u-w*(i+1)/3),dv=Math.abs(v-d*(i+1)/3);
            int cap=Math.max(3,top-i*2),radius=Math.max(2,Math.min(w,d)/8);
            boolean warped=((s.seed()+i)&1)==0;
            if(du<=1&&dv<=1&&y<cap)return warped?Blocks.WARPED_STEM:Blocks.CRIMSON_STEM;
            if(y==cap&&du<=radius&&dv<=radius&&(du+dv<radius*2))
                return du==1&&dv==1?Blocks.SHROOMLIGHT:(warped?Blocks.WARPED_WART_BLOCK:Blocks.NETHER_WART_BLOCK);
            if(du==radius-1&&dv==radius-1&&y>=cap-3&&y<cap)
                return y==cap-3?Blocks.WEEPING_VINES:Blocks.WEEPING_VINES_PLANT;
        }
        boolean wall=(u==1||u==w-2)&&v>0&&v<d-1||(v==1||v==d-2)&&u>0&&u<w-1;
        if(wall&&y<=roof){
            if(v==1&&Math.abs(u-w/2)<=1&&y<=3)return null;
            if(damage(s,u,y,v)<2)return null;
            if(y>=2&&y<=roof-1&&(u+v)%5>1)return Blocks.GLASS;
            return (u+v)%3==0?Blocks.CRACKED_NETHER_BRICKS:Blocks.NETHER_BRICKS;
        }
        if(y==roof&&u>1&&u<w-2&&v>1&&v<d-2&&damage(s,u,y,v)>5)return Blocks.BLACKSTONE;
        if(y==1&&u==w/2&&v>4&&v<d-5)return Blocks.POLISHED_BLACKSTONE_SLAB;
        return null;
    }
    private static int damage(NetherRuinPlanner.Site s,int u,int y,int v){
        return (int)(NetherRuinPlanner.mix(s.seed()^((long)u<<32)^((long)y<<16)^v)&7);
    }
}
