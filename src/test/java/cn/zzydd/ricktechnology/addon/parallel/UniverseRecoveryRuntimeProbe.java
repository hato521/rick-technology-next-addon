package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.LevelResource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Real storage recovery boundaries; fixtures live only in the disposable Forge test save. */
public final class UniverseRecoveryRuntimeProbe {
    public static CompletableFuture<Void> run(MinecraftServer server) throws Exception {
        Path root=server.getWorldPath(LevelResource.ROOT).resolve("recovery-probe-"+UUID.randomUUID());
        Files.createDirectories(root);
        return missingSnapshot(server,root.resolve("snapshot"))
            .thenComposeAsync(ignored->snapshotBudget(server,root.resolve("budget")),server).thenComposeAsync(ignored->{
            try{return unknownExisting(server,root.resolve("existing"));}
            catch(Exception failure){return CompletableFuture.failedFuture(failure);}
        },server).thenRun(()->System.out.println("UNIVERSE_RECOVERY_PASS"));
    }
    private static CompletableFuture<Void> snapshotBudget(MinecraftServer server,Path root) {
        var source=server.overworld();var pos=new BlockPos(10,240,10);var original=source.getBlockState(pos);
        source.setBlock(pos,Blocks.CHEST.defaultBlockState(),3);
        var chest=(ChestBlockEntity)source.getBlockEntity(pos);
        var oversized=new ItemStack(Items.DIAMOND);
        oversized.getOrCreateTag().putByteArray("ParallelProbePayload",new byte[2<<20]);
        chest.setItem(0,oversized);
        var limits=new cn.zzydd.ricktechnology.addon.config.MirrorCaptureOptions(4,256,2000,1);
        var capture=new MirrorSourceCapture(source,root.resolve("too-large"),limits);
        return capture.freezeInitial(new ChunkPos(pos)).handleAsync((ignored,failure)->{
            source.setBlock(pos,original,3);
            require(failure!=null,"Oversized source NBT must fail within its capture budget");
            require(!Files.exists(root.resolve("too-large/mirror-source/initial.dat")),"An incomplete batch is never published");
            return null;
        },server).thenComposeAsync(ignored->{
            var measured=new MirrorSourceCapture(source,root.resolve("measured"));
            return measured.freezeInitial(new ChunkPos(0,0)).thenRun(()->{
                require(measured.initialComplete(),"A normal batch publishes all 128 records");
                System.out.println("MIRROR_CAPTURE_MEASURED "+measured.metrics());
            });
        },server);
    }
    private static CompletableFuture<Void> missingSnapshot(MinecraftServer server,Path root) {
        var pos=new ChunkPos(12000,12000);
        var capture=new MirrorSourceCapture(server.overworld(),root);
        return capture.freezeInitial(pos).thenComposeAsync(ignored->{
            try{Files.delete(root.resolve("mirror-source/12000.12000.dat"));}
            catch(Exception failure){return CompletableFuture.failedFuture(failure);}
            // Simulate reopening storage after a missing T0 file, with no in-memory pending result.
            return new MirrorSourceCapture(server.overworld(),root).capture(pos).handle((value,failure)->{
                require(failure!=null,"A missing T0 record must fail instead of choosing a later source state");
                require(!Files.exists(root.resolve("mirror-source/12000.12000.dat")),"Missing snapshot must not be recreated");
                return null;
            });
        },server);
    }
    private static CompletableFuture<Void> unknownExisting(MinecraftServer server,Path root) throws Exception {
        UUID id=UUID.randomUUID();var source=server.overworld();var chestPos=new BlockPos(2,150,2);
        var entry=new UniverseCatalog.Entry(id,"RECOVERY",id,UniverseCatalog.Kind.SAME_SEED_FRESH,source.getSeed(),
            UniverseCatalog.Theme.WAR,UniverseCatalog.State.READY,false,false,0);
        Path directory=root.resolve(id.toString());
        // Build a genuine saved target, including vanilla's lighting/generation neighbours.
        var level=WorldMountAdapter.mount(server,id,entry.seed(),directory,true,target->{});
        return level.getChunkSource().getChunkFuture(0,0,ChunkStatus.FULL,true).thenComposeAsync(ignored->{
            for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)
                level.getChunkSource().getChunkFuture(x,z,ChunkStatus.FULL,true).join().left().orElseThrow();
            level.setBlock(chestPos,Blocks.CHEST.defaultBlockState(),3);
            ((ChestBlockEntity)level.getBlockEntity(chestPos)).setItem(0,new ItemStack(Items.DIAMOND,17));
            try {
                WorldMountAdapter.close(server,id);
                var reopened=WorldMountAdapter.mount(server,id,entry.seed(),directory,false,target->
                    MirrorChunkPipeline.attach(target,entry,UniverseOptions.DEFAULTS,directory,null,(pos,radius)->false));
                return reopened.getChunkSource().getChunkFuture(0,0,ChunkStatus.FULL,true);
            } catch(Exception failure){return CompletableFuture.failedFuture(failure);}
        },server).thenComposeAsync(value->{
            LevelChunk chunk=(LevelChunk)value.left().orElseThrow(()->new AssertionError("Existing FULL must load even when new generation budget is exhausted: "+value));
            require(ParallelChunkState.state(chunk).getBoolean("skipped"),"Unmarked existing FULL is skipped");
            require(((ChestBlockEntity)chunk.getBlockEntity(chestPos)).getItem(0).getCount()==17,"Existing player inventory stays intact");
            require(!Files.exists(directory.resolve("materialized/0.0")),"Initialization alone must not claim a completed disk save");
            require(chunk.isUnsaved(),"Skip state must be written back with the chunk");
            rejectedExploration((net.minecraft.server.level.ServerLevel)chunk.getLevel());
            return rejectedNativePreparation((net.minecraft.server.level.ServerLevel)chunk.getLevel());
        },server).whenCompleteAsync((ignored,failure)->{
            try{WorldMountAdapter.close(server,id);}catch(Exception closeFailure){throw new RuntimeException(closeFailure);}
        },server);
    }
    private static void rejectedExploration(net.minecraft.server.level.ServerLevel level) {
        var player=new net.minecraftforge.common.util.FakePlayer(level.getServer().overworld(),
            new com.mojang.authlib.GameProfile(UUID.randomUUID(),"ExploreProbe"));
        player.setServerLevel(level);
        player.setPos(8,150,8);
        player.getAbilities().mayfly=true;
        player.getAbilities().flying=true;
        var connection=new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        var channel=new io.netty.channel.embedded.EmbeddedChannel(connection);
        var listener=new net.minecraft.server.network.ServerGamePacketListenerImpl(level.getServer(),connection,player);
        player.connection=listener;
        level.addNewPlayer(player);
        try {
            listener.resetPosition();
            listener.handleMovePlayer(new net.minecraft.network.protocol.game.ServerboundMovePlayerPacket.Pos(9,150,8,false));
            require(player.getX()==9,"Movement inside ready terrain remains available");
            require(level.getChunkSource().getChunkNow(1,0)==null,"Exploration fixture has an unavailable adjacent chunk");
            player.setPos(15,150,8);
            listener.resetPosition();
            listener.handleMovePlayer(new net.minecraft.network.protocol.game.ServerboundMovePlayerPacket.Pos(16.5,150,8,false));
            require(player.getX()==15,"Movement must stay in a ready chunk when generation is denied");
            rejectedVehicle(level,player,listener);
        } finally {
            level.removePlayerImmediately(player,net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
            channel.finishAndReleaseAll();
        }
    }
    private static void rejectedVehicle(net.minecraft.server.level.ServerLevel level,
            net.minecraft.server.level.ServerPlayer player,net.minecraft.server.network.ServerGamePacketListenerImpl listener) {
        var boat=new net.minecraft.world.entity.vehicle.Boat(level,16.5,150,8);
        var packet=new net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket(boat);
        boat.setPos(15,150,8);
        player.startRiding(boat,true);
        try {
            var type=net.minecraft.server.network.ServerGamePacketListenerImpl.class;
            var vehicle=type.getDeclaredField("f_9759_");vehicle.setAccessible(true);vehicle.set(listener,boat);
            String[] fields={"f_9760_","f_9761_","f_9762_","f_9763_","f_9764_","f_9765_"};
            double[] values={15,150,8,15,150,8};
            for(int i=0;i<fields.length;i++){var field=type.getDeclaredField(fields[i]);field.setAccessible(true);field.setDouble(listener,values[i]);}
            listener.handleMoveVehicle(packet);
            require(boat.getX()==15,"Vehicle packet must not move its rider into unavailable terrain");
        } catch(ReflectiveOperationException failure){throw new RuntimeException(failure);}
        finally{player.stopRiding();}
    }
    @SuppressWarnings("unchecked")
    private static CompletableFuture<Void> rejectedNativePreparation(net.minecraft.server.level.ServerLevel level) {
        try {
            var method=cn.zzydd.mcmod.rick_technology.portal.PortalPairService.class.getDeclaredMethod(
                "prepareChunksSequentially",MinecraftServer.class,net.minecraft.server.level.ServerLevel.class,java.util.List.class);
            method.setAccessible(true);
            var preparation=(CompletableFuture<Void>)method.invoke(null,level.getServer(),level,java.util.List.of(new ChunkPos(96,96)));
            return preparation.handle((ignored,failure)->{
                require(failure!=null,"Native portal preparation must reject an unavailable chunk before creating/charging its exit");
                return null;
            });
        }catch(Exception failure){return CompletableFuture.failedFuture(failure);}
    }

    /** Missing immutable source data reached through vanilla player/entity ticks, never movement packets. */
    public static CompletableFuture<Void> runFaultTicks(MinecraftServer server)throws Exception {
        var runtime=UniverseRuntime.get(server);
        UUID owner=UUID.randomUUID();var damaged=new ChunkPos(96,96);
        var entry=runtime.catalog().discover(owner,UniverseTravel.discovery(false),UniverseCatalog.Kind.MIRROR,
            server.overworld().getSeed(),UniverseCatalog.Theme.PRISTINE,damaged,100);
        Path directory=runtime.storage().universe(entry.id());
        var level=WorldMountAdapter.mount(server,entry.id(),entry.seed(),directory,true,target->{});
        return level.getChunkSource().getChunkFuture(0,0,ChunkStatus.FULL,true).thenComposeAsync(ignored->{
            var chestPos=new BlockPos(2,150,2);
            level.setBlock(chestPos,Blocks.CHEST.defaultBlockState(),3);
            ((ChestBlockEntity)level.getBlockEntity(chestPos)).setItem(0,new ItemStack(Items.DIAMOND,17));
            level.setBlock(new BlockPos(3,150,3),Blocks.GOLD_BLOCK.defaultBlockState(),3);
            try{WorldMountAdapter.close(server,entry.id());}
            catch(Exception failure){return CompletableFuture.failedFuture(failure);}
            // This T0 is remote from the genuine saved target. Its missing row must never be recaptured.
            return new MirrorSourceCapture(server.overworld(),directory).freezeInitial(damaged);
        },server).thenComposeAsync(ignored->{
            try {
                var capture=new MirrorSourceCapture(server.overworld(),directory);
                var reopened=WorldMountAdapter.mount(server,entry.id(),entry.seed(),directory,false,target->
                    MirrorChunkPipeline.attach(target,entry,UniverseOptions.DEFAULTS,directory,capture,(pos,radius)->true));
                runtime.catalog().state(entry.id(),UniverseCatalog.State.READY);
                return reopened.getChunkSource().getChunkFuture(0,0,ChunkStatus.FULL,true);
            }catch(Exception failure){return CompletableFuture.failedFuture(failure);}
        },server).thenComposeAsync(value->{
            LevelChunk saved=(LevelChunk)value.left().orElseThrow(()->new AssertionError("Saved target must remain readable: "+value));
            var target=(ServerLevel)saved.getLevel();
            requireSavedTarget(saved);
            unrelatedTickFailure(server.overworld());
            unrelatedTickFailure(target);
            try {
                Files.copy(directory.resolve("mirror-source/96.96.dat"),directory.resolve("fault-source-backup.dat"));
                Files.delete(directory.resolve("mirror-source/96.96.dat"));
            }catch(Exception failure){return CompletableFuture.failedFuture(failure);}
            faultEntityTick(target,damaged);
            faultPlayerTick(target,damaged);
            requireSavedTarget(saved);
            require(!Files.exists(directory.resolve("mirror-source/96.96.dat")),"Failed T0 row is not silently recaptured");
            require(Files.isRegularFile(WorldMountAdapter.metadata(directory,UniverseDimension.OVERWORLD)),"Failure retains the existing universe files");
            return awaitFaultClosed(server,entry,directory);
        },server);
    }

    private static CompletableFuture<Void> awaitFaultClosed(MinecraftServer server,UniverseCatalog.Entry entry,Path directory) {
        var done=new CompletableFuture<Void>();
        java.util.function.Consumer<net.minecraftforge.event.TickEvent.ServerTickEvent> listener=new java.util.function.Consumer<>() {
            int ticks;
            @Override public void accept(net.minecraftforge.event.TickEvent.ServerTickEvent event) {
                if(event.getServer()!=server||event.phase!=net.minecraftforge.event.TickEvent.Phase.END)return;
                try {
                    if(!WorldMountAdapter.isMounted(server,entry.id()))done.complete(null);
                    else if(++ticks>1200)throw new AssertionError("Failed world did not finish safe closure");
                }catch(Throwable failure){done.completeExceptionally(failure);}
                if(done.isDone())net.minecraftforge.common.MinecraftForge.EVENT_BUS.unregister(this);
            }
        };
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(listener);
        return done.thenComposeAsync(ignored->{
            require(Files.isRegularFile(WorldMountAdapter.metadata(directory,UniverseDimension.OVERWORLD)),"Failure recovery never deletes the universe");
            require(!Files.exists(directory.resolve("mirror-source/96.96.dat")),"Safe closure does not repair source data by recapturing it");
            try {
                Files.copy(directory.resolve("fault-source-backup.dat"),directory.resolve("mirror-source/96.96.dat"));
                var capture=new MirrorSourceCapture(server.overworld(),directory);
                var reopened=WorldMountAdapter.mount(server,entry.id(),entry.seed(),directory,false,target->
                    MirrorChunkPipeline.attach(target,entry,UniverseOptions.DEFAULTS,directory,capture,(pos,radius)->true));
                return reopened.getChunkSource().getChunkFuture(0,0,ChunkStatus.FULL,true);
            }catch(Exception failure){return CompletableFuture.failedFuture(failure);}
        },server).thenAcceptAsync(value->{
            requireSavedTarget((LevelChunk)value.left().orElseThrow(()->new AssertionError("Saved target reloads after failed-world closure: "+value)));
            try{WorldMountAdapter.close(server,entry.id());}
            catch(Exception failure){throw new RuntimeException(failure);}
            System.out.println("UNIVERSE_FAULT_TICK_PASS");
        },server);
    }

    private static void faultPlayerTick(ServerLevel level,ChunkPos damaged) {
        var player=new net.minecraftforge.common.util.FakePlayer(level.getServer().overworld(),
            new com.mojang.authlib.GameProfile(UUID.randomUUID(),"FaultTickProbe"));
        var home=new NativeReturnPoints.Point(level.getServer().overworld().dimension().location(),
            2.125,175.625,2.875,71.5F,-12.25F);
        NativeReturnPoints.departed(cn.zzydd.ricktechnology.addon.compat.EntityIdentity.data(player),home);
        player.getInventory().setItem(0,new ItemStack(Items.DIAMOND,17));
        player.setServerLevel(level);player.setPos(damaged.getMinBlockX()+8,150,damaged.getMinBlockZ()+8);
        try {
            System.out.println("UNIVERSE_FAULT_PLAYER_TICK_BEGIN");
            player.doTick();
            require(player.serverLevel()==level.getServer().overworld(),"Player tick failure returns to the recorded native world");
            require(player.getX()==home.x()&&player.getY()==home.y()&&player.getZ()==home.z(),"Failure return preserves exact native coordinates");
            require(player.getYRot()==home.yaw()&&player.getXRot()==home.pitch(),"Failure return preserves native view");
            require(player.getInventory().getItem(0).getCount()==17,"Failed chunk does not consume or replace carried inventory");
            System.out.println("UNIVERSE_FAULT_PLAYER_TICK_PASS");
        }finally{player.discard();}
    }

    private static void faultEntityTick(ServerLevel level,ChunkPos damaged) {
        var entity=new net.minecraft.world.entity.monster.Zombie(level);
        entity.setNoAi(true);entity.setPos(damaged.getMinBlockX()+8,150,damaged.getMinBlockZ()+8);
        try {
            System.out.println("UNIVERSE_FAULT_ENTITY_TICK_BEGIN");
            level.tickNonPassenger(entity);
            require(!entity.isRemoved(),"Unavailable terrain does not delete the ticking entity");
            System.out.println("UNIVERSE_FAULT_ENTITY_TICK_PASS");
        }finally{entity.discard();}
    }

    private static void unrelatedTickFailure(ServerLevel level) {
        var sentinel=new IllegalStateException("Unrelated probe entity failure");
        var entity=new net.minecraft.world.entity.monster.Zombie(level){
            @Override public void tick(){throw sentinel;}
        };
        entity.setPos(8,150,8);
        try {
            level.tickNonPassenger(entity);
            throw new AssertionError("An unrelated entity exception must still escape in "+level.dimension().location());
        }catch(RuntimeException failure){
            Throwable cause=failure;while(cause.getCause()!=null&&cause!=sentinel)cause=cause.getCause();
            require(cause==sentinel,"The original unrelated exception remains visible");
        }finally{entity.discard();}
    }

    private static void requireSavedTarget(LevelChunk chunk) {
        require(chunk.getBlockState(new BlockPos(3,150,3)).is(Blocks.GOLD_BLOCK),"Existing target building survives failure");
        var chest=(ChestBlockEntity)chunk.getBlockEntity(new BlockPos(2,150,2));
        require(chest!=null&&chest.getItem(0).getCount()==17,"Existing target inventory survives without another reduction");
    }

    public static CompletableFuture<Void> runMarkers(MinecraftServer server)throws Exception {
        UUID id=UUID.randomUUID();var source=server.overworld();var pos=new BlockPos(114,150,114);
        var at=new ChunkPos(pos);
        Path root=server.getWorldPath(LevelResource.ROOT).resolve("marker-probe").resolve(id.toString());
        source.setBlock(pos,Blocks.CHEST.defaultBlockState(),3);
        ((ChestBlockEntity)source.getBlockEntity(pos)).setItem(0,new ItemStack(Items.DIAMOND,64));
        var capture=new MirrorSourceCapture(source,root);
        return capture.freezeInitial(at).thenComposeAsync(ignored->{
            try {
                Files.createDirectories(root.resolve("materialized"));
                Files.createFile(root.resolve("materialized/7.7"));
                var entry=new UniverseCatalog.Entry(id,"MARKER",id,UniverseCatalog.Kind.MIRROR,source.getSeed(),
                    UniverseCatalog.Theme.PRISTINE,UniverseCatalog.State.READY,false,false,0);
                var level=WorldMountAdapter.mount(server,id,entry.seed(),root,true,target->
                    MirrorChunkPipeline.attach(target,entry,UniverseOptions.DEFAULTS,root,capture,(chunk,radius)->true));
                return level.getChunkSource().getChunkFuture(7,7,ChunkStatus.FULL,true);
            } catch(Exception failure){return CompletableFuture.failedFuture(failure);}
        },server).thenComposeAsync(value->{
            var chunk=(LevelChunk)value.left().orElseThrow(()->new AssertionError("Legacy pre-save marker is not evidence of a lost committed chunk: "+value));
            var chest=(ChestBlockEntity)chunk.getBlockEntity(pos);
            MirrorPipelineRuntimeProbe.checkOrdinary64(id,pos,chest.getItem(0),Items.DIAMOND);
            require(((ChestBlockEntity)source.getBlockEntity(pos)).getItem(0).getCount()==64,"Legacy recovery does not change source");
            chest.setItem(0,new ItemStack(Items.DIAMOND,17));
            try {
                WorldMountAdapter.close(server,id);
                require(Files.size(root.resolve("materialized/7.7"))>0,"Physical save writes a nonempty completion marker");
                // Deliberately corrupt only this disposable probe's independent target region.
                Files.delete(root.resolve("overworld/region/r.0.0.mca"));
            }catch(Exception failure){return CompletableFuture.failedFuture(failure);}
            return missingSaved(server,id,root,at).thenComposeAsync(ignored->{
                try{Files.writeString(root.resolve("materialized/7.7"),"");}
                catch(Exception failure){return CompletableFuture.failedFuture(failure);}
                var quota=UniverseQuota.get(server);quota.reserve(id,java.util.List.of(at.toLong()),100);quota.saved(id,at.toLong());
                return missingSaved(server,id,root,at);
            },server).thenRun(()->System.out.println("PARALLEL_MARKER_RECOVERY_PASS"));
        },server);
    }
    private static CompletableFuture<Void> missingSaved(MinecraftServer server,UUID id,Path root,ChunkPos at) {
        try {
            var entry=new UniverseCatalog.Entry(id,"MARKER",id,UniverseCatalog.Kind.MIRROR,server.overworld().getSeed(),
                UniverseCatalog.Theme.PRISTINE,UniverseCatalog.State.READY,false,false,0);
            var level=WorldMountAdapter.mount(server,id,entry.seed(),root,false,target->MirrorChunkPipeline.attach(target,entry,
                UniverseOptions.DEFAULTS,root,new MirrorSourceCapture(server.overworld(),root),(pos,radius)->true));
            return level.getChunkSource().getChunkFuture(at.x,at.z,ChunkStatus.FULL,true).thenComposeAsync(value->{
                require(value.right().isPresent(),"A lost committed target must fail instead of replenishing its original snapshot");
                // 拒绝中心区块时，邻块可能还在收尾。按正式卸载条件等待，不撤销其它任务。
                return ParallelEndProbeSupport.until(server,"marker neighbor work",1200,()->!MirrorChunkPipeline.busy(level));
            },server).thenRunAsync(()->{
                try{WorldMountAdapter.close(server,id);}catch(Exception failure){throw new RuntimeException(failure);}
            },server);
        }catch(Exception failure){return CompletableFuture.failedFuture(failure);}
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
