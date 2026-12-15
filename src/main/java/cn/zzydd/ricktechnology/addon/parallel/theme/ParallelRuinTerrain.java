package cn.zzydd.ricktechnology.addon.parallel.theme;

import cn.zzydd.ricktechnology.addon.parallel.ParallelRuinLootProfile;
import cn.zzydd.ricktechnology.addon.api.HuntRuinSources;

import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import java.util.UUID;

/** Five complete 13x13 local buildings complement the long regional trench.
 * Their floors, multi-level silhouettes and interiors are distinct, not palette swaps.
 * A protected cell or unsupported footprint rejects the whole building, including loot. */
public final class ParallelRuinTerrain {
    public enum Kind {ARTILLERY,OUTPOST,LABORATORY,GREENHOUSE,ARCHIVE}
    public record Site(int x,int z,long seed,Kind kind){}
    private static final long DERELICT_SITE=0x444552454C525549L;
    private static final int[][] CACHES={{-4,-4},{0,-4},{4,-4},{-4,0},{4,0},{-4,4},{0,4},{4,4}};
    private final ParallelRuinPiece piece=new ParallelRuinPiece();
    private final int x,y,z;
    private final long seed;

    private ParallelRuinTerrain(Site site,int y){this.x=site.x();this.y=y;this.z=site.z();seed=site.seed();}
    public static int warVariant(ParallelThemeTerrain.WarSite site){return choose(site.seed()^0x5741524B494E44L,3);}
    public static Site site(UUID id,UniverseCatalog.Theme theme,int rx,int rz){
        long seed;Kind kind;
        if(theme==UniverseCatalog.Theme.WAR){
            var war=ParallelThemeTerrain.warSite(id,rx,rz);if(war==null)return null;
            int variant=warVariant(war);if(variant==0)return null;
            seed=war.seed();kind=variant==1?Kind.ARTILLERY:Kind.OUTPOST;
        }else if(theme==UniverseCatalog.Theme.DERELICT){
            seed=ParallelThemeTerrain.regionSeed(id,rx,rz,DERELICT_SITE);
            if(ParallelThemeTerrain.unit(seed)>=.04)return null;
            kind=Kind.values()[2+choose(seed^0x4B494E44L,3)];
        }else return null;
        return new Site(rx*64+choose(seed^0x4348554E4B58L,4)*16+8,
            rz*64+choose(seed^0x4348554E4B5AL,4)*16+8,seed,kind);
    }

    static ParallelRuinPiece plan(ParallelThemeScan scan,Site site){
        if(site==null||!scan.contains(site.x(),scan.chunk().getMinBuildHeight(),site.z()))return null;
        int minimum=Integer.MAX_VALUE,maximum=Integer.MIN_VALUE;
        for(int dx=-6;dx<=6;dx++)for(int dz=-6;dz<=6;dz++){
            int ground=scan.ground(site.x()+dx,site.z()+dz);
            if(ground<scan.chunk().getMinBuildHeight()+5||ground>=scan.chunk().getMaxBuildHeight()-12
                    ||!scan.solidGround(site.x()+dx,ground,site.z()+dz,3))return null;
            minimum=Math.min(minimum,ground);maximum=Math.max(maximum,ground);
        }
        if(maximum-minimum>3)return null;
        var builder=new ParallelRuinTerrain(site,maximum);
        // Check and clear the entire envelope, including future air cells, before any
        // part is accepted. This is bounded to 169 columns of this detached chunk.
        for(int dx=-6;dx<=6;dx++)for(int dz=-6;dz<=6;dz++){
            int wx=site.x()+dx,wz=site.z()+dz,ground=scan.ground(wx,wz);
            for(int wy=ground;wy<=maximum+10;wy++){
                BlockState source=scan.state(wx,wy,wz);
                if(!replaceable(source))return null;
                builder.piece.put(wx,wy,wz,(wy<=maximum?Blocks.STONE_BRICKS:Blocks.AIR).defaultBlockState());
            }
        }
        switch(site.kind()){
            case ARTILLERY->builder.artillery();case OUTPOST->builder.outpost();
            case LABORATORY->builder.laboratory();case GREENHOUSE->builder.greenhouse();
            case ARCHIVE->builder.archive();
        }
        builder.rewards(site.kind());
        builder.piece.identify(cn.zzydd.ricktechnology.addon.parallel.structure.ParallelStructureKind.values()[1+site.kind().ordinal()],
            new net.minecraft.core.BlockPos(site.x(),maximum+1,site.z()));
        return builder.piece;
    }

    private static boolean replaceable(BlockState state){
        return ParallelThemeScan.vanilla(state)&&state.getFluidState().isEmpty()
            &&(ParallelThemeScan.soft(state)||ParallelThemeScan.naturalGround(state)
                ||state.is(BlockTags.LOGS)||state.is(BlockTags.LEAVES));
    }
    private static int choose(long value,int count){return (int)Long.remainderUnsigned(ParallelThemeTerrain.mix(value),count);}
    private boolean hole(int dx,int dy,int dz,double chance){
        return ParallelThemeTerrain.unit(seed^((long)(dx+16)<<32)^((long)dy<<16)^(dz+16))<chance;
    }
    private void put(int dx,int dy,int dz,Block block){put(dx,dy,dz,block.defaultBlockState());}
    private void put(int dx,int dy,int dz,BlockState state){piece.put(x+dx,y+dy,z+dz,state);}
    private void fill(int x1,int x2,int y1,int y2,int z1,int z2,Block block){
        for(int dx=x1;dx<=x2;dx++)for(int dy=y1;dy<=y2;dy++)for(int dz=z1;dz<=z2;dz++)put(dx,dy,dz,block);
    }
    private void floor(Block block){fill(-6,6,0,0,-6,6,block);}

    private void artillery(){
        floor(Blocks.ANDESITE);
        // An open octagonal gun ring, two separate splinter shelters and a long broken barrel.
        for(int dx=-6;dx<=6;dx++)for(int dz=-6;dz<=6;dz++){
            int radius=dx*dx+dz*dz;
            if(radius>=25&&radius<=40&&!(dz<=-4&&Math.abs(dx)<=1)){
                put(dx,1,dz,Blocks.POLISHED_ANDESITE);
                if(!hole(dx,2,dz,.25))put(dx,2,dz,Blocks.STONE_BRICK_SLAB);
            }
            if(radius<10)put(dx,0,dz,Blocks.DEEPSLATE_BRICKS);
        }
        fill(-1,1,1,1,-1,1,Blocks.POLISHED_BLACKSTONE);
        fill(0,0,2,2,-1,4,Blocks.POLISHED_BASALT);
        put(-1,2,0,Blocks.IRON_TRAPDOOR);put(1,2,0,Blocks.IRON_TRAPDOOR);
        put(0,3,0,Blocks.IRON_BARS);
        for(int side:new int[]{-1,1}){
            int sx=side*5;
            for(int dz=-3;dz<=2;dz++)for(int dy=1;dy<=3;dy++){
                if(dy<3||!hole(sx,dy,dz,.25))put(sx,dy,dz,Blocks.CRACKED_STONE_BRICKS);
                if(dy==3&&!hole(sx-side,dy,dz,.25))put(sx-side,dy,dz,Blocks.STONE_BRICK_SLAB);
            }
        }
        put(3,1,3,Blocks.ANDESITE_STAIRS);put(3,1,2,Blocks.IRON_BARS);
        put(2,0,4,Blocks.GRAVEL);put(2,1,5,Blocks.POLISHED_BLACKSTONE_SLAB);
    }

    private void outpost(){
        floor(Blocks.COARSE_DIRT);
        for(int dx=-6;dx<=6;dx++)for(int dz=-6;dz<=6;dz++)
            if((Math.abs(dx)==6||Math.abs(dz)==6)&&!(dz==-6&&Math.abs(dx)<=1))
                for(int dy=1;dy<=2+choose(seed^dx^((long)dz<<16),2);dy++)
                    if(!hole(dx,dy,dz,.12))put(dx,dy,dz,dy==3?Blocks.COBBLESTONE_WALL:Blocks.CRACKED_STONE_BRICKS);
        // The western watchtower has a usable ladder and an exposed upper platform.
        for(int dx:new int[]{-5,-1})for(int dz:new int[]{-5,-1})fill(dx,dx,1,7,dz,dz,Blocks.STRIPPED_DARK_OAK_LOG);
        fill(-5,-1,5,5,-5,-1,Blocks.DARK_OAK_PLANKS);
        for(int dx=-5;dx<=-1;dx++)for(int dz=-5;dz<=-1;dz++){
            if(dx==-5||dx==-1||dz==-5||dz==-1)put(dx,6,dz,Blocks.DARK_OAK_FENCE);
            if(!hole(dx,8,dz,.25))put(dx,8,dz,Blocks.DARK_OAK_SLAB);
        }
        fill(-4,-4,1,6,-2,-2,Blocks.STRIPPED_DARK_OAK_LOG);
        for(int dy=1;dy<=6;dy++)put(-4,dy,-1,Blocks.LADDER.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.SOUTH));
        // Separate eastern barracks, with a broken roof and firing slits.
        for(int dx=1;dx<=5;dx++)for(int dz=-5;dz<=2;dz++){
            put(dx,0,dz,Blocks.DARK_OAK_PLANKS);
            if(dx==1||dx==5||dz==-5||dz==2)for(int dy=1;dy<=4;dy++){
                if(dx==1&&dz==0&&dy<=2)continue;
                if(dy==2&&(dz==-2||dz==-3))put(dx,dy,dz,Blocks.IRON_BARS);
                else if(!hole(dx,dy,dz,.12))put(dx,dy,dz,Blocks.STONE_BRICKS);
            }
            if(!hole(dx,5,dz,.35))put(dx,5,dz,Blocks.STONE_BRICK_SLAB);
        }
        fill(-1,1,0,0,-6,6,Blocks.GRAVEL);
        for(int dz=3;dz<=5;dz++)put(-5,1,dz,Blocks.COBBLESTONE_WALL);
        var sources=HuntRuinSources.installed();
        if(sources!=null)put(5,2,1,sources.relay());
    }

    private void laboratory(){
        floor(Blocks.SMOOTH_STONE);
        for(int dx=-6;dx<=6;dx++)for(int dz=-6;dz<=6;dz++){
            if(Math.abs(dx)==6||Math.abs(dz)==6)for(int dy=1;dy<=4;dy++){
                if(dz==-6&&Math.abs(dx)<=1&&dy<=2)continue;
                if(hole(dx,dy,dz,.12))continue;
                put(dx,dy,dz,dy==3&&Math.abs(dx)<5?Blocks.GLASS:Blocks.LIGHT_GRAY_CONCRETE);
            }
            if(!hole(dx,5,dz,.27))put(dx,5,dz,Blocks.SMOOTH_STONE_SLAB);
        }
        // Divided cell banks and a central diagnostic aisle with work benches.
        for(int dz=-4;dz<=4;dz++){
            put(-2,1,dz,Blocks.POLISHED_DIORITE_SLAB);put(2,1,dz,Blocks.POLISHED_DIORITE_SLAB);
            if(Math.abs(dz)>=2)for(int dy=2;dy<=3;dy++){
                put(-2,dy,dz,Blocks.IRON_BARS);put(2,dy,dz,Blocks.GLASS);
            }
        }
        put(-4,1,2,Blocks.AMETHYST_BLOCK);put(4,1,2,Blocks.CRYING_OBSIDIAN);
        for(int dx:new int[]{-5,5})for(int dz:new int[]{-5,-1,3,5}){
            put(dx,3,dz,Blocks.COBWEB);put(dx,4,dz,Blocks.COBWEB);
        }
        put(0,0,3,Blocks.MOSS_BLOCK);put(0,1,3,Blocks.FERN);
        instrumentPanel(1,Blocks.LIGHT_GRAY_CONCRETE);
    }

    private void greenhouse(){
        floor(Blocks.MOSSY_STONE_BRICKS);
        BlockState leaves=Blocks.AZALEA_LEAVES.defaultBlockState().setValue(BlockStateProperties.PERSISTENT,true);
        for(int dx=-6;dx<=6;dx++)for(int dz=-6;dz<=6;dz++){
            if(Math.abs(dx)==6||Math.abs(dz)==6){
                if(dz==-6&&Math.abs(dx)<=1)continue;
                put(dx,1,dz,Blocks.BRICKS);
                if(!hole(dx,2,dz,.22))put(dx,2,dz,Blocks.GLASS);
                if(!hole(dx,3,dz,.35))put(dx,3,dz,Blocks.GLASS);
            }
            if((Math.abs(dx)==3||Math.abs(dx)==4)&&Math.abs(dz)<5){
                put(dx,0,dz,Blocks.ROOTED_DIRT);
                if(hole(dx,1,dz,.55))put(dx,1,dz,leaves);
            }
        }
        // Three arch ribs span the garden; broken glass roof panels hang between them.
        for(int dz:new int[]{-5,0,5})for(int dx=-5;dx<=5;dx++){
            int height=7-Math.abs(dx)/2;
            put(dx,height,dz,Blocks.POLISHED_ANDESITE);
            if(Math.abs(dx)==5)fill(dx,dx,1,height,dz,dz,Blocks.MOSSY_STONE_BRICKS);
        }
        for(int dx=-4;dx<=4;dx++)for(int dz=-4;dz<=4;dz++)
            if(!hole(dx,6,dz,.6))put(dx,7-Math.abs(dx)/2,dz,Blocks.GLASS);
        fill(2,2,1,6,2,2,Blocks.OAK_LOG);
        for(int dx=1;dx<=3;dx++)for(int dz=1;dz<=3;dz++)put(dx,7,dz,leaves);
        put(-1,1,2,Blocks.RED_MUSHROOM);put(1,1,-2,Blocks.BROWN_MUSHROOM);
        put(-5,2,4,Blocks.COBWEB);
    }

    private void archive(){
        floor(Blocks.POLISHED_ANDESITE);
        for(int dx=-6;dx<=6;dx++)for(int dz=-6;dz<=6;dz++){
            if(Math.abs(dx)==6||Math.abs(dz)==6)for(int dy=1;dy<=7;dy++){
                if(dz==-6&&Math.abs(dx)<=1&&dy<=3)continue;
                if(!hole(dx,dy,dz,.18))put(dx,dy,dz,dy==4?Blocks.DARK_OAK_LOG:Blocks.MOSSY_STONE_BRICKS);
            }
            if(Math.abs(dx)>=2||dz>=2)put(dx,4,dz,Blocks.DARK_OAK_PLANKS);
            if(dx*dx+dz*dz>15&&!hole(dx,8,dz,.3))put(dx,8,dz,Blocks.DARK_OAK_SLAB);
        }
        // Two archive levels, separated reading aisles, and an actual stair to the gallery.
        for(int dx:new int[]{-5,-2,2,5})for(int dz=-3;dz<=3;dz++)
            for(int dy:new int[]{1,2,5,6})if(!hole(dx,dy,dz,.18))put(dx,dy,dz,Blocks.BOOKSHELF);
        for(int step=0;step<4;step++){
            put(-4+step,step+1,5,Blocks.DARK_OAK_STAIRS.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.EAST));
            for(int dy=1;dy<=step;dy++)put(-4+step,dy,5,Blocks.DARK_OAK_PLANKS);
        }
        for(int dz=-4;dz<=1;dz++){
            put(-2,5,dz,Blocks.DARK_OAK_FENCE);put(2,5,dz,Blocks.DARK_OAK_FENCE);
        }
        for(int dx:new int[]{-5,5})for(int dz:new int[]{-5,5})put(dx,7,dz,Blocks.COBWEB);
        put(0,1,1,Blocks.STONE_BRICK_STAIRS);put(1,1,2,Blocks.MOSSY_STONE_BRICK_SLAB);
        put(0,0,2,Blocks.MOSS_BLOCK);put(0,1,2,Blocks.AZALEA);
        instrumentPanel(-1,Blocks.MOSSY_STONE_BRICKS);
    }

    private void instrumentPanel(int dx,Block backing){
        var sources=HuntRuinSources.installed();
        if(sources==null)return;
        put(dx,2,6,backing);
        put(dx,2,5,sources.panel());
    }

    private void rewards(Kind kind){
        int count=switch(kind){case ARTILLERY->5;case OUTPOST->7;case LABORATORY->6;case GREENHOUSE->4;case ARCHIVE->8;};
        var profile=switch(kind){
            case ARTILLERY->ParallelRuinLootProfile.WAR_ARTILLERY;
            case OUTPOST->ParallelRuinLootProfile.WAR_OUTPOST;
            case LABORATORY->ParallelRuinLootProfile.DERELICT_LABORATORY;
            case GREENHOUSE->ParallelRuinLootProfile.DERELICT_GREENHOUSE;
            case ARCHIVE->ParallelRuinLootProfile.DERELICT_ARCHIVE;
        };
        for(int index=0;index<count;index++){
            int[] offset=CACHES[index];
            piece.container(x+offset[0],y+1,z+offset[1],ParallelThemeTerrain.mix(seed^0x535550504C59L^index),
                false,profile,kind==Kind.LABORATORY&&index==0);
        }
        // A center fixture is separate from the eight spaced caches and their TNT beds.
        int sx=kind==Kind.ARTILLERY?3:0,sz=kind==Kind.ARTILLERY?-2:2;
        put(sx,1,sz,Blocks.AIR);put(sx,2,sz,Blocks.AIR);
        piece.spawner(x+sx,y+1,z+sz,seed^0x535041574E4552L);
    }
}
