package cn.zzydd.ricktechnology.addon.portal;

import cn.zzydd.mcmod.rick_technology.portal.PortalPlacementService.Placement;
import cn.zzydd.mcmod.rick_technology.portal.PortalExitSpace;
import cn.zzydd.ricktechnology.addon.core.HeightSearch;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.Vec3;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

public final class HeightColumnTest {
    static HeightSearch.Result search(NativeHeightFixture fixture,Direction normal,int initial,int distance) {
        var view=fixture.view();
        var placement=new Placement(new Vec3(8.5,initial+(normal==Direction.UP?.035:1.5),8.5),normal);
        var column=new HeightColumn(view,placement,initial,320,Set.of(Blocks.STONE,Blocks.LAVA));
        return HeightSearch.search(initial,319,distance,15,20,column,()->600,()->30_000_000_000L);
    }
    static void layer(NativeHeightFixture fixture,int y,BlockState state) {
        for(int x=6;x<=10;x++)for(int z=6;z<=10;z++)fixture.set(x,y,z,state);
    }
    public static void main(String[] args)throws Exception {
        NativeHeightFixture.bootstrap();
        var stone=Blocks.STONE.defaultBlockState();
        var air=Blocks.AIR.defaultBlockState();
        var f=NativeHeightFixture.of(-64,384,stone);
        for(Direction normal:new Direction[]{Direction.UP,Direction.NORTH,Direction.EAST}) {
            assert search(f,normal,55,256).rejected();
            assert search(f,normal,63,256).rejected():"outside build height";
            layer(f,60,air);layer(f,62,air);
            assert search(f,normal,55,15).rejected():"two separated gaps";
            layer(f,63,air);
            if(normal==Direction.UP) layer(f,64,air);
            var room=search(f,normal,55,15);
            assert room.matched()&&room.y()==62:room;
            assert search(f,normal,62,15).y()==62;
            for(int y=60;y<=64;y++)layer(f,y,stone);
        }
        for(var state:new BlockState[]{air,Blocks.WATER.defaultBlockState(),Blocks.CAVE_AIR.defaultBlockState(),
                Blocks.SNOW.defaultBlockState(),Blocks.STONE_SLAB.defaultBlockState(),
                Blocks.STONE_SLAB.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED,true),
                Blocks.OAK_TRAPDOOR.defaultBlockState()}) {
            layer(f,70,state);
            for(int y=71;y<=73;y++)layer(f,y,air);
            var r=search(f,Direction.NORTH,70,10);
            assert r.matched()&&r.y()==70:state+" "+r;
        }
        for(var state:new BlockState[]{stone,Blocks.LAVA.defaultBlockState(),
                Blocks.LAVA.defaultBlockState().setValue(BlockStateProperties.LEVEL,3),
                Blocks.STONE_SLAB.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE,SlabType.TOP)}) {
            for(int y=69;y<=74;y++)layer(f,y,state);
            assert search(f,Direction.NORTH,70,1).rejected():state;
        }
        for(int offset=3;offset<=135;offset++) {
            int y=80+offset;
            layer(f,y,air);layer(f,y+1,air);
            var r=search(f,Direction.SOUTH,80,135);
            assert r.y()==y&&r.matched():r;
            layer(f,y,stone);layer(f,y+1,stone);
        }
        layer(f,63,Blocks.OAK_TRAPDOOR.defaultBlockState());
        layer(f,64,air);
        var tight=search(f,Direction.WEST,63,3);
        assert tight.matched()&&tight.y()==63:tight;
        layer(f,63,Blocks.STONE_SLAB.defaultBlockState());
        assert search(f,Direction.WEST,63,3).rejected():"low slab has only 1.5 blocks";
        var sheet=NativeHeightFixture.of(-64,384,air);
        for(int y=55;y<116;y++)for(int z=6;z<=10;z++)sheet.set(8,y,z,stone);
        var narrow=search(sheet,Direction.EAST,55,80);
        assert narrow.matched()&&narrow.y()>=115&&narrow.checks()<=4:narrow;
        // Original centre and facing survive the result even near a chunk edge. One-high voids fail.
        var shaft=NativeHeightFixture.of(-64,384,stone);
        shaft.set(8,63,8,air);
        for(Direction dir:Direction.Plane.HORIZONTAL) {
            assert search(shaft,dir,63,32).rejected();
        }
        shaft.set(8,64,8,air);
        for(Direction dir:Direction.Plane.HORIZONTAL) {
            var result=search(shaft,dir,63,32);
            assert result.matched()&&result.y()==63:result;
            for(int pos=-17;pos<=17;pos++){
                var orig=new Placement(new Vec3(pos+.5,64.5,pos+.5),dir);
                var inside=cn.zzydd.mcmod.rick_technology.portal.PortalPlacementService.atInnerWall(orig);
                assert inside!=orig&&dir==inside.normal()&&inside.center().y==64.5:inside;
                assert BlockPos.containing(orig.center()).equals(BlockPos.containing(inside.center()));
            }
        }
        verifyWorkBounds();
        String result="PASS Y native terrain: native LevelChunk, 133 two-block rooms, full column, split gaps, three directions, one snow layer, both slabs, trapdoor, waterlogged, water, flowing lava, solid whitelist, 1x1 shafts, all four wall normals and chunk edges, simple support proof, oversized-shape fallback, rolling layers and missing chunks";
        Files.writeString(Path.of("build/test-height-column.result.txt"),result+"\n");
        System.out.println(result);
    }

    private static void verifyWorkBounds() throws Exception {
        var air=Blocks.AIR.defaultBlockState();
        var fixture=NativeHeightFixture.of(-64,384,air);
        layer(fixture,62,Blocks.STONE.defaultBlockState());
        var flat=new Placement(new Vec3(8.5,64.5,8.5),Direction.WEST);
        var view=fixture.view();
        var space=new PortalExitSpace(view,state->false);
        assert space.mayFit(flat);
        assert space.standing(flat,63,-64,320)==PortalExitSpace.Fit.SUPPORTED;
        assert view.reads<20 && fixture.probes()==1:view.reads;

        layer(fixture,63,Blocks.STONE_SLAB.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE,SlabType.TOP));
        var upper=fixture.view();
        var above=new PortalExitSpace(upper,state->false);
        assert above.mayFit(flat) && above.standing(flat,63,-64,320,false)==PortalExitSpace.Fit.OPEN;
        assert upper.reads<20:upper.reads;
        layer(fixture,63,air);

        // Chunk-edge uncertainty must not disappear when the central landing itself is available.
        var edge=fixture.view();
        var column=new HeightColumn(edge,new Placement(new Vec3(1.5,64.5,8.5),Direction.WEST),63,320,Set.of());
        var unknown=HeightSearch.search(63,319,256,15,20,column,()->0,()->0L);
        assert unknown.y()==63 && unknown.reason().equals("chunk_not_ready"):unknown;

        // The native >1-block fence top must be included. Move far enough to wrap the
        // collision layers, then reuse the first height and check the result from scratch.
        fixture.set(8,62,8,Blocks.OAK_FENCE.defaultBlockState());
        var detailed=fixture.view();
        assert !detailed.shapesStayInCells(6,60,6,10,67,10);
        var grid=new PortalExitSpace(detailed,state->false);
        var first=grid.standing(flat,63,-64,320);
        assert detailed.reads==200:detailed.reads;
        for(int k=1;k<=12;k++){
            var next=new Placement(flat.center().add(0,k,0),flat.normal());
            int before=detailed.reads;
            var moved=grid.standing(next,63+k,-64,320);
            assert detailed.reads-before==25:"re-read overlapping layers";
            assert moved==new PortalExitSpace(fixture.view(),state->false).standing(next,63+k,-64,320);
        }
        assert first==grid.standing(flat,63,-64,320);

        // A changed block must be seen by the next request, even in the same tick.
        layer(fixture,63,Blocks.STONE.defaultBlockState());
        layer(fixture,64,Blocks.STONE.defaultBlockState());
        assert search(fixture,Direction.WEST,63,5).y()==65;
        layer(fixture,63,air);
        layer(fixture,64,air);
        assert search(fixture,Direction.WEST,63,5).y()==63;
    }
}
