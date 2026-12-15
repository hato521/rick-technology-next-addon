package cn.zzydd.ricktechnology.addon.parallel;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.common.util.FakePlayer;
import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

/** Exercises the actual login coordinator with real worlds and an in-memory Netty connection.
 * It does not claim a full remote client/Forge handshake or rendered arrival. */
public final class UniverseLoginRuntimeProbe {
    public static CompletableFuture<Void> run(MinecraftServer server) {
        UniverseRuntime runtime=UniverseRuntime.get(server);UUID owner=UUID.randomUUID();
        var entry=runtime.catalog().discover(owner,new ResourceLocation("rick_technology_addon","probe/"+owner),
            UniverseCatalog.Kind.SAME_SEED_FRESH,server.overworld().getSeed(),UniverseCatalog.Theme.PRISTINE,new ChunkPos(0,0),100);
        return runtime.prepare(entry.id(),new ChunkPos(0,0)).thenComposeAsync(level->{
            try{WorldMountAdapter.close(server,entry.id());runtime.catalog().state(entry.id(),UniverseCatalog.State.SLEEPING);}
            catch(Exception failure){return CompletableFuture.failedFuture(failure);}
            var player=new FakePlayer(server.overworld(),new GameProfile(owner,"LoginProbe"));
            CompoundTag saved=new CompoundTag();saved.putString("Dimension",entry.dimension().toString());
            return dormant(server,player,saved,entry.id()).thenRunAsync(()->missing(server,runtime,player,entry.id()),server);
        },server).thenRun(()->System.out.println("UNIVERSE_LOGIN_COORDINATOR_PASS"));
    }
    private static CompletableFuture<Void> dormant(MinecraftServer server,FakePlayer player,CompoundTag saved,UUID id) {
        UniverseRuntime runtime=UniverseRuntime.get(server);
        java.util.List<UUID> blockers=new java.util.ArrayList<>();
        try {
            // Occupied mount capacity guarantees an actually pending preparation for both logins.
            for(int i=0;i<UniverseRuntime.options().maxMounted();i++) {
                UUID owner=UUID.randomUUID();
                var blocker=runtime.catalog().discover(owner,new ResourceLocation("rick_technology_addon","probe/"+owner),
                    UniverseCatalog.Kind.SAME_SEED_FRESH,server.overworld().getSeed(),UniverseCatalog.Theme.PRISTINE,new ChunkPos(0,0),100);
                WorldMountAdapter.mount(server,blocker.id(),blocker.seed(),runtime.storage().universe(blocker.id()),true,level->{});
                runtime.catalog().state(blocker.id(),UniverseCatalog.State.READY);blockers.add(blocker.id());
            }
        }catch(Exception failure){return CompletableFuture.failedFuture(failure);}
        var first=new Connection(PacketFlow.SERVERBOUND);var firstChannel=new EmbeddedChannel(first);
        var second=new Connection(PacketFlow.SERVERBOUND);var secondChannel=new EmbeddedChannel(second);
        AtomicInteger loads=new AtomicInteger(),resumes=new AtomicInteger();
        CompletableFuture<Void> done=new CompletableFuture<>();
        UniverseLogin.place(first,player,()->{loads.incrementAndGet();return saved.copy();},()->{
            done.completeExceptionally(new AssertionError("An older pending login must never resume"));
        });
        UniverseLogin.place(second,player,()->{loads.incrementAndGet();return saved.copy();},()->{
            try {
                require(!first.isConnected(),"Duplicate login disconnects the previous connection");
                require(WorldMountAdapter.isMounted(server,id),"Dormant world mounts before vanilla world selection");
                var loaded=UniverseLogin.loaded(player,()->{throw new AssertionError("Playerdata loaded twice");});
                require(loaded.getString("Dimension").equals(saved.getString("Dimension")),"Resume preserves original universe identity");
                require(loads.get()==2&&resumes.incrementAndGet()==1,"Each connection loads once; only latest resumes");
                done.complete(null);
            } catch(Throwable failure){done.completeExceptionally(failure);}
        });
        try {
            for(UUID blocker:blockers){WorldMountAdapter.close(server,blocker);runtime.catalog().state(blocker,UniverseCatalog.State.SLEEPING);}
            for(int tick=0;tick<20;tick++)runtime.tick();
        }catch(Exception failure){done.completeExceptionally(failure);}
        return done.whenComplete((ignored,failure)->{firstChannel.finishAndReleaseAll();secondChannel.finishAndReleaseAll();});
    }
    private static void missing(MinecraftServer server,UniverseRuntime runtime,FakePlayer player,UUID id) {
        var path=runtime.storage().universe(id);var evidence=path.resolveSibling(id+"-missing-probe");
        try {
            WorldMountAdapter.close(server,id);runtime.catalog().state(id,UniverseCatalog.State.SLEEPING);
            require(path.getParent().equals(runtime.storage().root())&&evidence.getParent().equals(path.getParent()),"Fixture stays in temporary server universe root");
            Files.move(path,evidence);
        }catch(Exception failure){throw new RuntimeException(failure);}
        CompoundTag saved=new CompoundTag();saved.putString("Dimension",WorldMountAdapter.key(id).location().toString());
        CompoundTag persistent=new CompoundTag();
        NativeReturnPoints.departed(persistent,new NativeReturnPoints.Point(new ResourceLocation("minecraft:overworld"),1,80,1,0,0));
        NativeReturnPoints.loggedOut(persistent,new NativeReturnPoints.Point(new ResourceLocation("minecraft:overworld"),27.125,47.75,-19.875,71.5F,-12.25F));
        saved.put("ForgeData",persistent);
        var connection=new Connection(PacketFlow.SERVERBOUND);var channel=new EmbeddedChannel(connection);
        AtomicInteger resumes=new AtomicInteger();
        try {
            UniverseLogin.place(connection,player,()->saved,()->{
                var loaded=UniverseLogin.loaded(player,()->{throw new AssertionError("Recovery loaded playerdata twice");});
                require(loaded.getString("Dimension").equals("minecraft:overworld"),"Missing world selects native dimension");
                require(player.getX()==27.125&&player.getY()==47.75&&player.getZ()==-19.875,"Exact last native logout point, without safe-Y adjustment");
                require(player.getYRot()==71.5F&&player.getXRot()==-12.25F,"Exact rotation retained");
                resumes.incrementAndGet();
            });
            require(resumes.get()==1&&!Files.exists(path),"Missing universe resumes once and is never recreated");
            require(runtime.catalog().get(id).state()==UniverseCatalog.State.MISSING,"Missing identity remains recorded");
        }finally{channel.finishAndReleaseAll();}
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
