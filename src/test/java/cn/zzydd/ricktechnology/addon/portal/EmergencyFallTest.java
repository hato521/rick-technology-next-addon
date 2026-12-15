package cn.zzydd.ricktechnology.addon.portal;

import cn.zzydd.mcmod.rick_technology.portal.PortalPlacementService.Placement;
import cn.zzydd.ricktechnology.addon.core.FallPrediction;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.function.Function;

/** Real shapes and vanilla ray traversal; no world ticks, chunk generation or player movement simulation. */
public final class EmergencyFallTest {
    private static LoadedBlockView view(Function<BlockPos,BlockState> blocks,int budget) {
        return new LoadedBlockView(budget) {
            @Override protected BlockState readKnown(BlockPos pos){return blocks.apply(pos);}
            @Override public int getMinBuildHeight(){return -64;}
            @Override public int getHeight(){return 384;}
        };
    }
    private static EmergencyFall.Snapshot shot(double height,double speed) {
        Vec3 feet=new Vec3(.5,64+height,.5);
        return new EmergencyFall.Snapshot(feet,feet.add(0,1.62,0),new Vec3(0,-1,0),speed,15,null);
    }
    private static Placement original(EmergencyFall.Snapshot s,int distance){return new Placement(s.eye().add(s.look().scale(distance)),Direction.UP);}
    public static void main(String[] args)throws Exception {
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        var air=Blocks.AIR.defaultBlockState();var stone=Blocks.STONE.defaultBlockState();
        Function<BlockPos,BlockState> floor=p->p.getY()<64?stone:air;
        for(double[] example:new double[][]{{30,1.5,10},{40,1.5,12},{30,3.5,16},{40,3.5,20}}) {
            var shot=shot(example[0],example[1]);var result=EmergencyFall.resolve(view(floor,1024),shot,original(shot,5),5);
            assert result.applied()&&result.distance()==example[2]&&result.height()==example[0]:result;
            assert result.placement().normal()==Direction.UP&&result.reads()<=1024:result;
        }
        var fast=shot(15,3.92);var limited=EmergencyFall.resolve(view(floor,1024),fast,original(fast,5),5);
        assert limited.applied()&&limited.reason().equals("ground_or_obstacle_limited"):limited;
        assert limited.placement().center().y>=64+FallPrediction.clearance(3.92)-1e-8:limited;
        // Far above the world: prove only a bounded empty height interval, not a scan to bottom.
        var high=shot(2000,3.92);
        for(int originalDistance : new int[]{1,5,16,32,128}) {
            var extended=EmergencyFall.resolve(view(floor,1024),high,original(high,originalDistance),originalDistance);
            assert extended.applied() && extended.heightLowerBound()
                    && extended.distance()==originalDistance+24 && extended.reads()<=EmergencyFall.MAX_READS:extended;
        }
        // The old 128-block ceiling must not truncate the terrain sweep. An obstacle beyond
        // 128 still shortens the predicted opening and retains two ticks of clearance.
        var edge=shot(240,3.92);
        var beyond=EmergencyFall.resolve(view(p->p.getY()==165?stone:floor.apply(p),1024),edge,original(edge,128),128);
        assert beyond.applied() && beyond.requested()==152 && beyond.distance()>128 && beyond.distance()<152
                && beyond.placement().center().y>=166+beyond.clearance()-1e-8:beyond;
        for(BlockState ground:new BlockState[]{Blocks.STONE_SLAB.defaultBlockState(),
                Blocks.SNOW.defaultBlockState().setValue(BlockStateProperties.LAYERS,8),Blocks.WHITE_CARPET.defaultBlockState()}) {
            var s=shot(16,3.9);var result=EmergencyFall.resolve(view(p->p.getY()<64?stone:p.getY()==64?ground:air,1024),s,original(s,5),5);
            double top=64+ground.getCollisionShape(view(floor,1024),new BlockPos(0,64,0)).max(Direction.Axis.Y);
            assert result.applied()&&Math.abs(result.height()-(s.feet().y-top))<1e-8:result;
            assert result.placement().center().y>=top+result.clearance()-1e-8:result;
        }
        var s=shot(30,3.5);
        // The centre ray is clear; an adjacent block would cut into the wide horizontal plane.
        var rim=EmergencyFall.resolve(view(p->p.equals(new BlockPos(1,79,0))?stone:floor.apply(p),1024),s,original(s,5),5);
        assert rim.applied()&&rim.distance()<16&&rim.placement().center().y>=80+rim.clearance()-1e-8:rim;
        var unknown=EmergencyFall.resolve(view(p->null,1024),s,original(s,5),5);
        assert !unknown.applied()&&unknown.reason().equals("unloaded")&&unknown.placement().equals(original(s,5)):unknown;
        var bounded=EmergencyFall.resolve(view(floor,3),s,original(s,5),5);
        assert !bounded.applied()&&bounded.reason().equals("budget")&&bounded.reads()==4:bounded;
        var low=shot(14.99,1.5);var below=EmergencyFall.resolve(view(floor,1024),low,original(low,5),5);
        assert !below.applied()&&below.reason().equals("below_height_threshold"):below;
        for(String reason:new String[]{"key_not_free_fall","server_not_free_fall","aim_not_straight_down"}) {
            var rejected=new EmergencyFall.Snapshot(s.feet(),s.eye(),s.look(),s.speed(),15,reason);
            var untouched=EmergencyFall.resolve(view(p->{throw new AssertionError("Ineligible snapshot read terrain");},1024),rejected,original(s,5),5);
            assert !untouched.applied()&&untouched.reads()==0;
        }
        var forward=EmergencyFall.resolve(view(p->{throw new AssertionError("Forward fire read terrain");},1024),s,
            new Placement(s.eye().add(0,0,5),Direction.NORTH),5);
        assert !forward.applied()&&forward.reads()==0;
        for(double speed:new double[]{Double.NaN,Double.POSITIVE_INFINITY,-1,0,4.01}) {
            var invalid=shot(30,speed);var result=EmergencyFall.resolve(view(floor,1024),invalid,original(invalid,5),5);
            assert !result.applied()&&result.reads()==0:result;
        }
        var tooHigh=new EmergencyFall.Snapshot(s.feet(),s.eye(),s.look(),s.speed(),Integer.MAX_VALUE,null);
        assert !EmergencyFall.resolve(view(floor,1024),tooHigh,original(s,5),5).applied();
        var highThreshold=new EmergencyFall.Snapshot(high.feet(),high.eye(),high.look(),high.speed(),1000,null);
        assert EmergencyFall.resolve(view(floor,1024),highThreshold,original(high,5),5).applied();
        var raw=io.netty.buffer.Unpooled.buffer();
        try {
            var buffer=new FriendlyByteBuf(raw);var input=new EmergencyFall.Input(true,3.92);
            input.write(buffer);assert input.equals(EmergencyFall.Input.read(buffer))&&buffer.readableBytes()==0;
        }finally{raw.release();}
        String result="PASS emergency fall snapshot/placement: bounded speed packet, no reads for ineligible/forward cases, height+speed prediction, emergency extension beyond configured and 128-block limits, terrain clearance, real slab/snow/carpet heights, full-plane obstruction, unknown/budget fallback, high-altitude bounded scan, no ongoing task";
        Files.writeString(Path.of("build/test-emergency-fall.result.txt"),result+"\n");System.out.println(result);
    }
}
