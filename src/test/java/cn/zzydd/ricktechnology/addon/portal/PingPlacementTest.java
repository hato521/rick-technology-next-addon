package cn.zzydd.ricktechnology.addon.portal;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.portal.PortalPlacementService;
import cn.zzydd.mcmod.rick_technology.portal.PortalPlacementService.Placement;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.function.Function;
import java.util.Set;

/** Geometry fixtures use real MC block collision shapes; no server, chunk generation or entity simulation. */
public final class PingPlacementTest {
    private static PingPlacement.View view(Function<BlockPos,BlockState> blocks) {
        return new PingPlacement.View() {
            @Override protected BlockState readKnown(BlockPos pos){return blocks.apply(pos);}
            @Override public int getMinBuildHeight(){return -64;}
            @Override public int getHeight(){return 384;}
        };
    }
    private static PingPlacement.Result resolve(PingPlacement.View view,PingPlacement.Seed seed) {
        return resolve(view,seed,PingBlockPolicy.resolve(Set.of()));
    }
    private static PingPlacement.Result resolve(PingPlacement.View view,PingPlacement.Seed seed,PingBlockPolicy policy) {
        return PingPlacement.resolve(view,seed,seed.normal(),policy);
    }
    public static void main(String[] args)throws Exception {
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        var air=Blocks.AIR.defaultBlockState();var stone=Blocks.STONE.defaultBlockState();
        var seed=new PingPlacement.Seed(new Vec3(100.25,90.75,-100.125),Vec3.ZERO,Direction.NORTH);
        var exact=resolve(view(p->air),seed);
        assert exact.usable()&&exact.placement().center().equals(seed.point())&&exact.reason().equals("air_point");
        assert PingPlacement.initial(seed,new Placement(Vec3.ZERO,seed.normal())).center().equals(seed.point());
        var unavailable=resolve(view(p->null),seed);assert !unavailable.usable()&&unavailable.reason().equals("unloaded");
        var top=new PingPlacement.Seed(new Vec3(.5,64,.5),new Vec3(.5,66,-4),Direction.NORTH);
        var above=resolve(view(p->p.equals(new BlockPos(0,63,0))?stone:air),top);
        assert above.usable()&&above.reason().equals("standing_surface"):above;
        assert above.placement().center().y>=65.5&&above.placement().normal()==Direction.NORTH;
        var wall=new PingPlacement.Seed(new Vec3(0,65.2,.5),new Vec3(-5,65.5,.5),Direction.WEST);
        var beside=resolve(view(p->p.getX()==0||p.getY()<64?stone:air),wall);
        assert beside.usable()&&beside.placement().normal()==Direction.WEST&&beside.placement().center().x<0:beside;
        assert beside.placement().center().y==wall.point().y:beside;
        var grounded=resolve(view(p->p.getX()==0||(p.getX()>0&&p.getY()<64)?stone:air),wall);
        assert grounded.usable()&&grounded.placement().normal()==Direction.EAST&&grounded.reason().equals("wall_supported"):grounded;
        var blocked=resolve(view(p->stone),wall);
        assert !blocked.usable()&&blocked.reason().equals("blocked"):blocked;
        assert blocked.candidates()<=PingPlacement.MAX_CANDIDATES&&blocked.reads()<=PingPlacement.MAX_READS;
        var removed=resolve(view(p->air),wall);assert removed.placement().center().equals(wall.point());
        var water=resolve(view(p->Blocks.WATER.defaultBlockState()),seed);assert water.usable()&&water.placement().center().equals(seed.point());
        var tag=PingPlacement.encode(wall);
        assert PingPlacement.decode(tag).equals(wall)&&PingPlacement.initial(tag,new Placement(Vec3.ZERO,wall.normal())).equals(PingPlacement.initial(wall,new Placement(Vec3.ZERO,wall.normal())));
        var negative=new PingPlacement.Seed(new Vec3(-1,64,-.5),new Vec3(-5,65,-.5),Direction.WEST);
        var negativeWall=resolve(view(p->p.getX()==-1?stone:air),negative);
        assert negativeWall.usable()&&negativeWall.placement().center().x<-1:negativeWall;
        testBlacklist(air,stone,top,wall,seed);
        testSafeFooting(air,stone,top);
        testSeams(air,stone);
        testTerminalOrientation(air,stone,top,wall,seed);
        testAirPolicy(air,stone,top,seed);
        testSelectionVersusCollision(air,stone);
        String result="PASS ping placement: exact air/water points, world-free initial point, cold rejection/no force-load, top clearance, wall face and support preference, blocked rejection, negative coordinates, post-preparation terrain check, bounded probes, async metadata round-trip\n"
            +"PASS ping blacklist: mandatory source/flowing lava, marked stone and non-collision blocks, underwater floor, waterlogged material, portal rim and both exit spaces, empty/unknown/reloaded policy, shared read budget\n"
            +"PASS safe marked footing: isolated block in lava/water, exact original placement, all horizontal normals, surrounding hazards ignored, marked/standing blacklist precedence, real slab/stair support, dense ceiling rejection, local unknown data and shared read cap\n"
            +"PASS marked seams: two-block edges, four-block corners, blocked/forbidden alternatives, negative coordinates and chunk edge, no unrelated neighbour escape, shared 17-candidate/512-read budget\n"
            +"PASS ping orientation: native horizontal/vertical floor and air modes, horizontal native height/exit extent, wall-only vertical override, low headroom refusal, isolated safe block and seams, exact fractional/negative coordinates, bounded reads\n"
            +"PASS ping air policy: ordinary/cave air cannot be blacklisted, void air only on explicit config, direct/standing/rim refusal with material cause, hot reload, native out-of-height VOID_AIR without chunk reads, missing in-range data stays blocked\n"
            +"PASS outline/collision separation: all 1..8 snow layers, both terminal modes, covered tops and seams, carpet/slab/farmland, support blacklist and ceiling, powder-snow exact point preserved";
        Files.writeString(Path.of("build/test-ping-placement.result.txt"),result+"\n");System.out.println(result);
    }
    private static void testSelectionVersusCollision(BlockState air,BlockState stone) {
        var support=new BlockPos(0,63,0);var cover=support.above();
        var policy=PingBlockPolicy.resolve(Set.of());
        for(int layers=1;layers<=8;layers++) {
            var snow=Blocks.SNOW.defaultBlockState().setValue(BlockStateProperties.LAYERS,layers);
            var marker=new PingPlacement.Seed(new Vec3(.5,64+layers/8.0,.5),new Vec3(.5,70,.5),Direction.NORTH);
            Function<BlockPos,BlockState> blocks=p->p.equals(support)?stone:p.equals(cover)?snow:air;
            for(Direction mode:new Direction[]{Direction.UP,Direction.NORTH}) {
                var result=PingPlacement.resolve(view(blocks),marker,mode,policy);
                assert result.usable()&&result.safeFooting()!=null:layers+" "+result;
                assert Math.abs(result.safeFooting().top()-(64+(layers-1)/8.0))<1e-8:result;
                assert result.placement().normal()==mode&&result.reads()<=PingPlacement.MAX_READS:result;
            }
            var blocked=PingPlacement.resolve(view(blocks),marker,Direction.UP,PingBlockPolicy.resolve(Set.of("minecraft:snow")));
            denied(blocked,"minecraft:snow","marked_block");
            var roof=PingPlacement.resolve(view(p->p.getY()==66?stone:blocks.apply(p)),marker,Direction.UP,policy);
            assert !roof.usable():roof;
        }
        for(BlockState coverState:new BlockState[]{Blocks.WHITE_CARPET.defaultBlockState(),Blocks.STONE_SLAB.defaultBlockState(),Blocks.FARMLAND.defaultBlockState()}) {
            double top=coverState.getShape(view(p->air),cover).max(Direction.Axis.Y);
            var marker=new PingPlacement.Seed(new Vec3(.5,64+top,.5),new Vec3(.5,70,.5),Direction.NORTH);
            for(Direction mode:new Direction[]{Direction.UP,Direction.NORTH}) {
                var result=PingPlacement.resolve(view(p->p.equals(support)?stone:p.equals(cover)?coverState:air),marker,mode,policy);
                assert result.usable()&&result.safeFooting()!=null:result;
            }
        }
        var thin=Blocks.SNOW.defaultBlockState();
        var marker=new PingPlacement.Seed(new Vec3(.5,64.125,.5),new Vec3(.5,70,.5),Direction.NORTH);
        denied(PingPlacement.resolve(view(p->p.equals(support)?stone:p.equals(cover)?thin:air),marker,Direction.UP,
            PingBlockPolicy.resolve(Set.of("minecraft:stone"))),"minecraft:stone","standing_support");
        var powderPoint=new PingPlacement.Seed(new Vec3(.5,64.5,.5),new Vec3(.5,70,.5),Direction.NORTH);
        var powder=PingPlacement.resolve(view(p->p.equals(cover)?Blocks.POWDER_SNOW.defaultBlockState():air),powderPoint,Direction.UP,policy);
        assert powder.usable()&&powder.placement().center().equals(powderPoint.point())&&powder.safeFooting()==null:powder;
        var seam=new PingPlacement.Seed(new Vec3(0,64.125,0),new Vec3(0,70,0),Direction.NORTH);
        var result=PingPlacement.resolve(view(p->p.getY()==63?stone:p.getY()==64?thin:air),seam,Direction.UP,policy);
        assert result.usable()&&result.safeFooting().touchingSurfaces()==4&&result.candidates()<=4:result;
    }
    private static void testAirPolicy(BlockState air,BlockState stone,PingPlacement.Seed top,PingPlacement.Seed exact) {
        var cave=Blocks.CAVE_AIR.defaultBlockState();var voidAir=Blocks.VOID_AIR.defaultBlockState();
        var defaults=PingBlockPolicy.resolve(Set.of());
        assert defaults.matchedRule(voidAir)==null&&resolve(view(p->voidAir),exact,defaults).usable();
        // Exercise the runtime guard directly as well as the TOML parser's exclusions.
        var policy=PingBlockPolicy.resolve(Set.of("minecraft:air","minecraft:cave_air","minecraft:void_air"));
        assert policy.matchedRule(air)==null&&policy.matchedRule(cave)==null;
        assert "minecraft:void_air".equals(policy.matchedRule(voidAir));
        for(BlockState allowed: new BlockState[]{air,cave}) {
            assert resolve(view(p->allowed),exact,policy).usable();
            for(Direction normal:new Direction[]{Direction.UP,Direction.NORTH}) {
                var result=PingPlacement.resolve(view(p->p.equals(new BlockPos(0,63,0))?stone:allowed),top,normal,policy);
                assert result.usable()&&result.safeFooting()!=null:result;
            }
        }
        denied(resolve(view(p->voidAir),exact,policy),"minecraft:void_air","marked_block");
        denied(resolve(view(p->p.equals(new BlockPos(0,63,0))?stone:voidAir),top,policy),"minecraft:void_air","standing_space");
        var rimPoint=new PingPlacement.Seed(new Vec3(.5,80.5,.5),new Vec3(.5,90,3),Direction.NORTH);
        denied(resolve(view(p->p.equals(new BlockPos(2,80,0))?voidAir:air),rimPoint,policy),"minecraft:void_air","portal");
        var reverted=PingBlockPolicy.resolve(Set.of("minecraft:air","minecraft:cave_air"));
        assert reverted.matchedRule(voidAir)==null&&resolve(view(p->voidAir),exact,reverted).usable();
        assert "minecraft:lava".equals(reverted.matchedRule(Blocks.LAVA.defaultBlockState()));
        int[] reads={0};var heightView=view(p->{reads[0]++;return air;});
        for(int y:new int[]{-65,320})assert heightView.getBlockState(new BlockPos(0,y,0)).is(Blocks.VOID_AIR);
        assert reads[0]==0:"Out-of-height state must not request world data";
        for(int y:new int[]{-64,319})assert heightView.getBlockState(new BlockPos(0,y,0)).is(Blocks.AIR);
        assert reads[0]==2;
        for(int y:new int[]{-80,340}) {
            var outside=new PingPlacement.Seed(new Vec3(.5,y,.5),Vec3.ZERO,Direction.NORTH);
            var permitted=resolve(view(p->{throw new AssertionError("Unexpected outside-height chunk read");}),outside,defaults);
            assert permitted.usable():permitted;
            denied(resolve(view(p->{throw new AssertionError("Unexpected outside-height chunk read");}),outside,policy),
                "minecraft:void_air","marked_block");
        }
        var missing=resolve(view(p->null),exact,reverted);
        assert !missing.usable()&&missing.reason().equals("unloaded"):missing;
    }
    private static void testTerminalOrientation(BlockState air,BlockState stone,PingPlacement.Seed top,
            PingPlacement.Seed wall,PingPlacement.Seed airPoint) {
        var dimension=new ResourceLocation("minecraft","overworld");
        var policy=PingBlockPolicy.resolve(Set.of());var lava=Blocks.LAVA.defaultBlockState();
        BlockPos support=new BlockPos(0,63,0);
        Function<BlockPos,BlockState> island=p->p.equals(support)?stone:p.getY()<64?lava:air;
        for(Direction normal:new Direction[]{Direction.UP,Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST}) {
            var result=PingPlacement.resolve(view(island),top,normal,policy);
            assert result.usable()&&result.safeFooting()!=null&&result.placement().normal()==normal:result;
            var history=PingPlacement.target(result.placement().center(),dimension,normal==Direction.UP);
            assert history.horizontal()==(normal==Direction.UP)&&history.y()==64&&history.x()==0&&history.z()==0:history;
            assert result.candidates()==1&&result.reads()<=PingPlacement.MAX_READS:result;
            var exact=PingPlacement.resolve(view(p->air),airPoint,normal,policy);
            assert exact.usable()&&exact.placement().center().equals(airPoint.point())&&exact.placement().normal()==normal:exact;
            if(normal==Direction.UP) {
                // Compare against the real base method, including its native 0.035 floor offset.
                Placement nativeFloor=PortalPlacementService.terminal(null,new PortalGunData.Target(0,64,0,dimension,true));
                assert result.placement().equals(nativeFloor):result;
            }
        }
        var wallResult=PingPlacement.resolve(view(p->p.getX()==0||p.getY()<64?stone:air),wall,Direction.UP,policy);
        assert wallResult.usable()&&wallResult.placement().normal()==Direction.WEST:wallResult;
        assert !PingPlacement.target(wallResult.placement().center(),dimension,false).horizontal();
        // A side mark on an isolated block is still a wall hit, even when its top is usable.
        var shortWall=new PingPlacement.Seed(new Vec3(0,63.5,.5),new Vec3(-5,64,.5),Direction.WEST);
        var shortResult=PingPlacement.resolve(view(island),shortWall,Direction.UP,policy);
        assert shortResult.usable()&&shortResult.safeFooting()!=null&&shortResult.placement().normal()==Direction.WEST:shortResult;
        // A flat horizontal request that cannot fit must not silently fall back to a vertical door.
        var headBlocked=PingPlacement.resolve(view(p->p.equals(new BlockPos(0,66,0))?stone:island.apply(p)),top,Direction.UP,policy);
        assert !headBlocked.usable()&&headBlocked.reason().equals("blocked")&&headBlocked.candidates()==1:headBlocked;
        var dangerousHead=PingPlacement.resolve(view(p->p.equals(new BlockPos(0,66,0))?lava:island.apply(p)),top,Direction.UP,policy);
        denied(dangerousHead,"minecraft:lava","standing_exit");
        // Surrounding hazards remain irrelevant once the central footing and exit fit.
        var surrounded=PingPlacement.resolve(view(p->p.equals(support)?stone:
            p.getX()==0&&p.getZ()==0&&p.getY()>=64?air:lava),top,Direction.UP,policy);
        assert surrounded.usable()&&surrounded.placement().normal()==Direction.UP:surrounded;
        var slab=Blocks.STONE_SLAB.defaultBlockState();
        var slabPoint=new PingPlacement.Seed(new Vec3(.5,63.5,.5),top.observer(),Direction.NORTH);
        var low=PingPlacement.resolve(view(p->p.equals(support)?slab:p.getY()<64?lava:air),slabPoint,Direction.UP,policy);
        assert low.usable()&&Math.abs(low.placement().center().y-63.535)<1e-9:low;
        var waterPolicy=PingBlockPolicy.resolve(Set.of("minecraft:water"));var water=Blocks.WATER.defaultBlockState();
        var exactPoint=new PingPlacement.Seed(new Vec3(.5,80.5,.5),Vec3.ZERO,Direction.NORTH);
        var upperBody=PingPlacement.resolve(view(p->p.equals(new BlockPos(0,82,0))?water:air),exactPoint,Direction.UP,waterPolicy);
        denied(upperBody,"minecraft:water","exit_front");
        var lowerBody=PingPlacement.resolve(view(p->p.equals(new BlockPos(0,78,0))?water:air),exactPoint,Direction.UP,waterPolicy);
        denied(lowerBody,"minecraft:water","exit_back");
        var waterPoint=PingPlacement.resolve(view(p->water),airPoint,Direction.UP,policy);
        assert waterPoint.usable()&&waterPoint.placement().center().equals(airPoint.point()):waterPoint;
        var blacklist=PingBlockPolicy.resolve(Set.of("minecraft:stone"));
        for(int x:new int[]{-16,-1,0,16}) {
            var safeBlock=new BlockPos(x,63,0);var other=safeBlock.west();
            var seam=new PingPlacement.Seed(new Vec3(x,64,.5),new Vec3(x,68,-4),Direction.NORTH);
            var safe=PingPlacement.resolve(view(p->p.equals(safeBlock)?Blocks.COBBLESTONE.defaultBlockState():
                p.equals(other)?stone:p.getY()<64?lava:air),seam,Direction.UP,blacklist);
            assert safe.usable()&&safe.placement().normal()==Direction.UP&&safe.safeFooting().support().equals(safeBlock):safe;
            assert safe.candidates()<=2&&safe.reads()<=PingPlacement.MAX_READS:safe;
        }
        var bounded=view(island);bounded.reads=PingPlacement.MAX_READS-3;
        var result=PingPlacement.resolve(bounded,top,Direction.UP,policy);
        assert !result.usable()&&result.reason().equals("budget")&&result.reads()==PingPlacement.MAX_READS+1:result;
    }
    private static void testBlacklist(BlockState air,BlockState stone,PingPlacement.Seed top,PingPlacement.Seed wall,PingPlacement.Seed exact) {
        var lava=Blocks.LAVA.defaultBlockState();var water=Blocks.WATER.defaultBlockState();
        var defaults=PingBlockPolicy.resolve(Set.of());
        denied(resolve(view(p->lava),exact,defaults),"minecraft:lava","marked_block");
        denied(resolve(view(p->lava.setValue(BlockStateProperties.LEVEL,7)),exact,defaults),"minecraft:lava","marked_block");
        var lavaFace=new PingPlacement.Seed(new Vec3(.5,64,.5),new Vec3(.5,70,.5),Direction.NORTH);
        denied(resolve(view(p->p.getY()<64?lava:air),lavaFace,defaults),"minecraft:lava","marked_face");
        var stonePolicy=PingBlockPolicy.resolve(Set.of("minecraft:stone"));
        denied(resolve(view(p->p.equals(new BlockPos(0,63,0))?stone:air),top,stonePolicy),"minecraft:stone","marked_block");
        denied(resolve(view(p->p.getX()==0?stone:air),wall,stonePolicy),"minecraft:stone","marked_block");
        var torchPolicy=PingBlockPolicy.resolve(Set.of("minecraft:torch"));
        denied(resolve(view(p->p.equals(BlockPos.containing(exact.point()))?Blocks.TORCH.defaultBlockState():air),exact,torchPolicy),"minecraft:torch","marked_block");
        var waterPolicy=PingBlockPolicy.resolve(Set.of("minecraft:water"));
        Function<BlockPos,BlockState> submerged=p->p.getY()<64?stone:water;
        assert resolve(view(submerged),top,defaults).usable();
        denied(resolve(view(submerged),top,waterPolicy),"minecraft:water","standing_space");
        var waterlogged=Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED,true);
        assert waterPolicy.matchedRule(waterlogged).equals("minecraft:water");
        assert defaults.matchedRule(waterlogged)==null;
        var center=new PingPlacement.Seed(new Vec3(.5,80.5,.5),new Vec3(.5,90,3),Direction.NORTH);
        var rim=new BlockPos(2,80,0);
        denied(resolve(view(p->p.equals(rim)?water:air),center,waterPolicy),"minecraft:water","portal");
        denied(resolve(view(p->p.equals(new BlockPos(0,80,-1))?water:air),center,waterPolicy),"minecraft:water","exit_front");
        denied(resolve(view(p->p.equals(new BlockPos(0,80,1))?water:air),center,waterPolicy),"minecraft:water","exit_back");
        var captured=PingPlacement.initial(center,new Placement(Vec3.ZERO,center.normal()));
        assert captured.center().equals(center.point());
        denied(resolve(view(p->p.equals(rim)?lava:air),center,defaults),"minecraft:lava","portal");
        assert resolve(view(submerged),top,PingBlockPolicy.resolve(Set.of())).usable();
        var unknown=PingBlockPolicy.resolve(Set.of("no_such_mod:no_such_block"));
        assert resolve(view(p->air),exact,unknown).usable();
        assert unknown.matchedRule(lava).equals("minecraft:lava");
        var budget=view(p->air);budget.reads=PingPlacement.MAX_READS-1;
        var bounded=resolve(budget,exact,waterPolicy);
        assert !bounded.usable()&&bounded.reason().equals("budget")&&bounded.reads()==PingPlacement.MAX_READS+1;
    }
    private static void denied(PingPlacement.Result result,String rule,String zone) {
        assert !result.usable()&&result.reason().equals("unsafe_block"):result;
        assert result.rejection()!=null&&result.rejection().rule().equals(rule)&&result.rejection().zone().equals(zone):result;
        assert result.reads()<=PingPlacement.MAX_READS&&result.candidates()<=PingPlacement.MAX_CANDIDATES:result;
    }
    private static void testSafeFooting(BlockState air,BlockState stone,PingPlacement.Seed top) {
        var lava=Blocks.LAVA.defaultBlockState();var water=Blocks.WATER.defaultBlockState();
        var support=new BlockPos(0,63,0);var policy=PingBlockPolicy.resolve(Set.of());
        Function<BlockPos,BlockState> island=p->p.equals(support)?stone:p.getY()<64?lava:air;
        for(Direction normal:new Direction[]{Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST}) {
            var seed=new PingPlacement.Seed(top.point(),top.observer(),normal);
            var expected=new cn.zzydd.mcmod.rick_technology.portal.PortalPlacementService.Placement(new Vec3(.5,65.53,.5),normal);
            var result=resolve(view(island),seed,policy);
            assert result.usable()&&result.reason().equals("standing_surface"):result;
            assert result.safeFooting()!=null&&result.safeFooting().support().equals(support):result;
            assert result.placement().equals(expected):"Exception must not move/rotate the portal or change its traversal";
            assert result.candidates()==1&&result.reads()<=PingPlacement.MAX_READS:result;
        }
        denied(resolve(view(island),top,PingBlockPolicy.resolve(Set.of("minecraft:stone"))),"minecraft:stone","marked_block");
        // Same exception for a dry block surrounded by blacklisted water, but never for underwater space.
        var waterPolicy=PingBlockPolicy.resolve(Set.of("minecraft:water"));
        assert resolve(view(p->p.equals(support)?stone:p.getY()<64?water:air),top,waterPolicy).safeFooting()!=null;
        var submerged=resolve(view(p->p.equals(support)?stone:water),top,waterPolicy);
        assert !submerged.usable()&&submerged.safeFooting()==null:submerged;
        denied(resolve(view(p->p.equals(new BlockPos(0,64,0))?lava:island.apply(p)),top,policy),"minecraft:lava","standing_space");
        for(BlockPos danger:new BlockPos[]{new BlockPos(0,64,-1),new BlockPos(0,64,1),new BlockPos(2,64,0)}) {
            var result=resolve(view(p->p.equals(danger)?lava:island.apply(p)),top,policy);
            assert result.usable()&&result.safeFooting()!=null:result;
        }
        var surrounded=resolve(view(p->p.equals(support)?stone:
            p.getX()==0&&p.getZ()==0&&p.getY()>=64?air:lava),top,policy);
        assert surrounded.usable()&&surrounded.safeFooting()!=null:surrounded;
        var blockedHead=resolve(view(p->p.equals(new BlockPos(0,65,0))?stone:island.apply(p)),top,policy);
        assert !blockedHead.usable()&&blockedHead.safeFooting()==null:blockedHead;
        var slab=Blocks.STONE_SLAB.defaultBlockState();
        var slabTop=new PingPlacement.Seed(new Vec3(.5,63.5,.5),top.observer(),Direction.NORTH);
        var lowSlab=resolve(view(p->p.equals(support)?slab:p.getY()<64?lava:air),slabTop,policy);
        assert lowSlab.usable()&&lowSlab.safeFooting()!=null&&lowSlab.safeFooting().top()==63.5:lowSlab;
        var stairs=Blocks.STONE_STAIRS.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.EAST);
        var stairTop=new PingPlacement.Seed(new Vec3(.75,64,.5),top.observer(),Direction.NORTH);
        var partial=resolve(view(p->p.equals(support)?stairs:p.getY()<64?lava:air),stairTop,policy);
        assert partial.usable()&&partial.candidates()==1&&partial.safeFooting()!=null:partial;
        var fence=Blocks.OAK_FENCE.defaultBlockState();
        var fenceTop=new PingPlacement.Seed(new Vec3(.5,64.5,.5),top.observer(),Direction.NORTH);
        var thin=resolve(view(p->p.equals(support)?fence:p.getY()<65?lava:air),fenceTop,policy);
        assert !thin.usable()&&thin.safeFooting()==null:thin;
        var ceiling=new PingPlacement.Seed(new Vec3(.5,63,.5),new Vec3(.5,60,-4),Direction.NORTH);
        var underside=resolve(view(p->p.getY()>=63?stone:lava),ceiling,policy);
        assert !underside.usable()&&underside.safeFooting()==null:underside;
        var cold=resolve(view(p->p.equals(new BlockPos(0,64,1))?null:island.apply(p)),top,policy);
        assert cold.usable()&&cold.safeFooting()!=null:cold;
        var coldStanding=resolve(view(p->p.equals(new BlockPos(0,64,0))?null:island.apply(p)),top,policy);
        assert !coldStanding.usable()&&coldStanding.reason().equals("unloaded"):coldStanding;
        var limited=view(island);limited.reads=PingPlacement.MAX_READS-3;
        var budget=resolve(limited,top,policy);
        assert !budget.usable()&&budget.reason().equals("budget")&&budget.reads()==PingPlacement.MAX_READS+1:budget;
    }
    private static void testSeams(BlockState air,BlockState stone) {
        var lava=Blocks.LAVA.defaultBlockState();var cobble=Blocks.COBBLESTONE.defaultBlockState();
        var policy=PingBlockPolicy.resolve(Set.of("minecraft:stone"));
        for(int x:new int[]{-16,-1,0,16}) {
            var right=new BlockPos(x,63,0);var left=right.west();
            Function<BlockPos,BlockState> edgeWorld=p->p.equals(left)?stone:p.equals(right)?cobble:p.getY()<64?lava:air;
            var edge=new PingPlacement.Seed(new Vec3(x,64,.5),new Vec3(x,68,-4),Direction.NORTH);
            var safe=resolve(view(edgeWorld),edge,policy);
            assert safe.usable()&&safe.safeFooting().support().equals(right):safe;
            assert safe.safeFooting().touchingSurfaces()==2&&safe.candidates()<=2:safe;
            // Reversing which half is usable cannot depend on the short ray's tie-breaking.
            var reverse=resolve(view(p->p.equals(left)?cobble:p.equals(right)?stone:p.getY()<64?lava:air),edge,policy);
            assert reverse.usable()&&reverse.safeFooting().support().equals(left):reverse;
            // A direct hit at the blacklisted block's centre cannot escape to the safe neighbour.
            var direct=new PingPlacement.Seed(new Vec3(x-.5,64,.5),edge.observer(),Direction.NORTH);
            denied(resolve(view(edgeWorld),direct,policy),"minecraft:stone","marked_block");
            for(int dx:new int[]{-1,0})for(int dz:new int[]{-1,0}) {
                var onlySafe=new BlockPos(x+dx,63,dz);
                Function<BlockPos,BlockState> cornerWorld=p->p.equals(onlySafe)?cobble:
                    p.getY()==63&&(p.getX()==x||p.getX()==x-1)&&(p.getZ()==0||p.getZ()==-1)?stone:p.getY()<64?lava:air;
                var corner=new PingPlacement.Seed(new Vec3(x,64,0),new Vec3(x,68,-4),Direction.NORTH);
                var result=resolve(view(cornerWorld),corner,policy);
                assert result.usable()&&result.safeFooting().support().equals(onlySafe):result;
                assert result.safeFooting().touchingSurfaces()==4&&result.candidates()<=4&&result.reads()<=PingPlacement.MAX_READS:result;
            }
            var bothForbidden=resolve(view(p->p.equals(left)||p.equals(right)?stone:p.getY()<64?lava:air),edge,policy);
            denied(bothForbidden,"minecraft:stone","marked_block");
            var oneOccupied=resolve(view(p->p.equals(left)||p.equals(right)?cobble:
                p.equals(left.above())?stone:p.getY()<64?lava:air),edge,PingBlockPolicy.resolve(Set.of()));
            assert oneOccupied.usable()&&oneOccupied.safeFooting().support().equals(right):oneOccupied;
            var oneFlooded=resolve(view(p->p.equals(left)||p.equals(right)?cobble:
                p.equals(left.above())?lava:p.getY()<64?lava:air),edge,policy);
            assert oneFlooded.usable()&&oneFlooded.safeFooting().support().equals(right):oneFlooded;
        }
    }
}
