package cn.zzydd.ricktechnology.addon.portal;

import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.TicketedDestination;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.portal.PortalPlacementService.Placement;
import cn.zzydd.ricktechnology.addon.config.*;
import cn.zzydd.ricktechnology.addon.server.HeightFeedback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import java.util.UUID;

/** Executes production staging/search with captured, read-only terrain. Actual injection order is
 * independently checked on the transformed base bytecode; this is not a running Forge world.
 */
public final class HeightCorrectionTest {
    private static final class LevelFixture extends ServerLevel {
        CacheFixture cache;MinecraftServer server;
        private LevelFixture(){super(null,null,null,null,null,null,null,false,0,null,false,null);}
        @Override public int getMinBuildHeight(){return -64;}
        @Override public int getHeight(){return 384;}
        @Override public net.minecraft.world.level.dimension.DimensionType dimensionType(){return dimension;}
        net.minecraft.world.level.dimension.DimensionType dimension;
        @Override public ServerChunkCache getChunkSource(){return cache;}
        @Override public MinecraftServer getServer(){return server;}
    }
    private static final class CacheFixture extends ServerChunkCache {
        ColumnFixture column;int probes;
        private CacheFixture(){super(null,null,null,null,null,null,0,0,false,null,null,null);}
        @Override public LevelChunk getChunkNow(int x,int z){probes++;assert x==36&&z==-10;return column;}
        @Override public ChunkAccess getChunk(int x,int z,ChunkStatus status,boolean create){throw new AssertionError("Y must not load/wait for terrain");}
    }
    private static final class ColumnFixture extends LevelChunk {
        int reads;boolean water;
        private ColumnFixture(){super(null,null);}
        @Override public BlockState getBlockState(BlockPos pos) {
            reads++;assert Math.abs(pos.getX()-587)<=2&&Math.abs(pos.getZ()+150)<=2;
            return (water?Blocks.WATER:pos.getY()>=80?Blocks.AIR:Blocks.STONE).defaultBlockState();
        }
    }
    private static final class PlayerFixture extends ServerPlayer {
        private PlayerFixture(){super(null,null,null);}
        @Override public UUID getUUID(){return new UUID(0,136);}
    }
    public static void verify()throws Exception {
        NativeHeightFixture.bootstrap();
        var field=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");field.setAccessible(true);
        var unsafe=(sun.misc.Unsafe)field.get(null);
        var config=AddonConfig.class.getDeclaredField("current");config.setAccessible(true);
        var previous=AddonConfig.settings();
        var level=(LevelFixture)unsafe.allocateInstance(LevelFixture.class);
        level.dimension=(net.minecraft.world.level.dimension.DimensionType)unsafe.allocateInstance(net.minecraft.world.level.dimension.DimensionType.class);
        level.server=(MinecraftServer)unsafe.allocateInstance(DedicatedServer.class);
        level.cache=(CacheFixture)unsafe.allocateInstance(CacheFixture.class);
        var column=(ColumnFixture)unsafe.allocateInstance(ColumnFixture.class);
        var player=(PlayerFixture)unsafe.allocateInstance(PlayerFixture.class);
        var target=new PortalGunData.Target(587,55,-150,new ResourceLocation("rick_technology_btc","external/test/minecraft/overworld"),true);
        var original=new Placement(new Vec3(587.5,55.035,-149.5),Direction.UP);
        try {
            config.set(null,AddonConfigFile.DEFAULTS);
            for(Direction normal:new Direction[]{Direction.UP,Direction.NORTH}) {
                original=new Placement(new Vec3(587.5,normal==Direction.UP?55.035:56.5,-149.5),normal);
                var scope=new PortalHooks.Scope(player,ItemStack.EMPTY,new CompoundTag());
                scope.metadata.putLong("startNanos",System.nanoTime()-10_000_000_000L);
                level.cache.column=null;level.cache.probes=0;column.reads=0;
                // At the old hook location even an existing dimension can have no readable chunks.
                assert PortalHooks.destination(level,target,original,scope).placement()==original;
                HeightCorrection.prepare(scope, target);
                assert level.cache.probes==0&&column.reads==0:"Staging must not inspect cold terrain";
                level.cache.column=column; // Native acquireChunkTickets has now finished.
                var resolved=HeightCorrection.resolve(level,original,scope);
                assert scope.correctedY==80&&resolved.center().y==original.center().y+25:scope.correctedY;
                assert resolved.center().x==original.center().x&&resolved.center().z==original.center().z&&resolved.normal()==normal;
                assert level.cache.probes==1 && column.reads<1500:"bounded reads and one lookup per loaded chunk";
                assert column.reads>0;
                column.water=true;column.reads=0;
                assert HeightCorrection.resolve(level,original,scope)==original&&scope.correctedY==55;
                assert column.reads<=205:column.reads;
                assert level.cache.probes==2:"never carry chunk references across shots";
                column.water=false;
            }
            var scope=new PortalHooks.Scope(player,ItemStack.EMPTY,new CompoundTag());
            for(String exemption:new String[]{"skipY","emergency"}) {
                HeightCorrection.prepare(scope, target);
                assert scope.heightTarget == target;
                scope.metadata.putBoolean(exemption,true);
                HeightCorrection.prepare(scope, target);
                assert scope.heightTarget == null;
                scope.metadata.remove(exemption);
            }
            var rejected = (TicketedDestination)unsafe.allocateInstance(TicketedDestination.class);
            HeightCorrection.prepare(scope, target);
            scope.foreignAccount = true;
            try (var ignored = PortalHooks.enter(scope)) { NativePortalEvents.ticketed(rejected); }
            assert rejected.rejected() && scope.heightTarget == null : "a rejected request cannot keep its height target";
            scope.foreignAccount = false;
            HeightCorrection.prepare(scope, target);
            assert scope.heightTarget == target;
            var d=AddonConfigFile.DEFAULTS;
            config.set(null,new AddonConfigFile.Settings(true,d.maxBindingsPerPlayer(),d.ySearchMaxAttempts(),d.ySearchMaxTicks(),d.ySafeBlocks(),
                d.emergencyChunkLoading(),d.pingTeleportSeconds(),d.pingBlockedBlocks(),d.emergencyOpenTicks(),d.emergencyFallMinHeight(),d.modules(),false));
            // A reload during native preparation disables an already staged search too.
            assert HeightCorrection.resolve(null,original,scope)==original;
            HeightCorrection.prepare(scope, target);
            assert scope.heightTarget == null;
            assert "y_blocked".equals(HeightFeedback.key(false,false,"blocked"));
            assert HeightFeedback.key(false,true,"blocked")==null;
            HeightFeedback.clear();HeightFeedback.failed(null,"chunk_not_ready",136);HeightFeedback.flush();
            var pending=HeightFeedback.class.getDeclaredField("PENDING");pending.setAccessible(true);
            assert ((ThreadLocal<?>)pending.get(null)).get()==null:"Disabled Y cannot enqueue or send even with debug=true";
        } finally {config.set(null,previous);HeightFeedback.clear();}
    }
}
