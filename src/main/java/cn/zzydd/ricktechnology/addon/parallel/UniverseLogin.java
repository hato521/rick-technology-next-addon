package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import cn.zzydd.ricktechnology.addon.citadel.CitadelRespawns;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.ChunkPos;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Native playerdata is loaded once, then dormant worlds are prepared before vanilla chooses the login world. */
public final class UniverseLogin {
    private record Loaded(ServerPlayer player,CompoundTag data) {}
    private record Pending(Connection connection,ServerPlayer player) {}
    private static final ThreadLocal<Loaded> RESUMING = new ThreadLocal<>();
    private static final Map<MinecraftServer,Map<UUID,Pending>> PENDING = new IdentityHashMap<>();
    private UniverseLogin() {}
    public static CompoundTag loaded(ServerPlayer player,Supplier<CompoundTag> original) {
        Loaded saved=RESUMING.get();return saved!=null&&saved.player()==player?saved.data():original.get();
    }
    public static void place(Connection connection,ServerPlayer player,Supplier<CompoundTag> load,Runnable original) {
        Map<UUID,Pending> waiting=PENDING.computeIfAbsent(player.server,server->new HashMap<>());
        Pending previous=waiting.remove(player.getUUID());
        if(previous!=null&&previous.connection()!=connection)
            reject(previous.connection(),Component.translatable("multiplayer.disconnect.duplicate_login"));
        var initialSpawn=CitadelRespawns.initialLoginSpawn(player);
        CompoundTag data=load.get();
        if(data==null){resume(connection,player,null,original);return;}
        cn.zzydd.ricktechnology.addon.citadel.CitadelPlayerLocation.restore(player,data);
        ResourceLocation dimension=ResourceLocation.tryParse(data.getString("Dimension"));
        if(CitadelAccess.isCitadel(dimension)&&!CitadelAccess.open(player.server)) {
            UniverseRespawns.seedCitadelFallback(player);
            Pending pending=new Pending(connection,player);waiting.put(player.getUUID(),pending);
            redirectCitadel(waiting,pending,data,initialSpawn,original);
            return;
        }
        UUID id=dimension==null?null:WorldMountAdapter.id(dimension);
        if(id==null){resume(connection,player,data,original);return;}
        UniverseRuntime runtime=UniverseRuntime.get(player.server);
        var entry=runtime.catalog().get(id);
        UniverseDimension child=UniverseDimension.of(dimension);
        boolean missing=entry==null||entry.state()==UniverseCatalog.State.MISSING||entry.state()==UniverseCatalog.State.DELETED
            ||!Files.isRegularFile(WorldMountAdapter.metadata(runtime.storage().universe(id),child));
        if(missing) {
            if(entry!=null&&entry.state()!=UniverseCatalog.State.DELETED&&entry.state()!=UniverseCatalog.State.MISSING
                    &&!Files.isDirectory(runtime.storage().universe(id)))
                runtime.catalog().state(id,UniverseCatalog.State.MISSING);
            if(!NativeReturnPoints.applyToPlayerData(data)) {
                reject(connection,Component.translatable("message.rick_technology_addon.universe.recovery_missing"));return;
            }
            var point=NativeReturnPoints.recovery(data.getCompound("ForgeData")).orElseThrow();
            player.moveTo(point.x(),point.y(),point.z(),point.yaw(),point.pitch());
            resume(connection,player,data,original);
            Diagnostics.info("UNIVERSE_MISSING_LOGIN_RECOVERED","player",player.getUUID(),"universe",id);return;
        }
        Pending pending=new Pending(connection,player);waiting.put(player.getUUID(),pending);
        runtime.prepare(id,child,new ChunkPos(player.blockPosition())).whenCompleteAsync((level,failure)->{
            if(!waiting.remove(player.getUUID(),pending)||!connection.isConnected())return;
            if(failure!=null) {
                Diagnostics.error("UNIVERSE_LOGIN_PREPARE_FAILED",failure,"player",player.getUUID(),"universe",id);
                reject(connection,Component.translatable("message.rick_technology_addon.universe.preparation_failed"));return;
            }
            try { resume(connection,player,data,original); }
            catch(RuntimeException error) {
                Diagnostics.error("UNIVERSE_LOGIN_RESUME_FAILED",error,"player",player.getUUID(),"universe",id);
                reject(connection,Component.translatable("message.rick_technology_addon.universe.preparation_failed"));
            }
        },player.server);
    }
    private static void redirectCitadel(Map<UUID,Pending> waiting,Pending pending,CompoundTag data,
            UniverseRespawns.Point initialSpawn,Runnable original) {
        ServerPlayer player=pending.player();
        Connection connection=pending.connection();
        UUID id=player.getUUID();
        BooleanSupplier active=()->waiting.get(id)==pending&&connection.isConnected();
        CitadelRespawns.prepare(player,false,active).whenCompleteAsync((destination,failure)->{
            try(destination) {
                if(!active.getAsBoolean())return;
                if(failure!=null)throw new IllegalStateException("Citadel login fallback preparation failed",failure);
                if(!CitadelRespawns.stillUsable(destination)) {
                    destination.close();
                    redirectCitadel(waiting,pending,data,initialSpawn,original);
                    return;
                }
                waiting.remove(id,pending);
                CitadelRespawns.redirectLogin(player,data,destination,initialSpawn);
                resume(connection,player,data,original);
            } catch(RuntimeException error) {
                waiting.remove(id,pending);
                Diagnostics.error("CITADEL_LOGIN_REDIRECT_FAILED",error,"player",id);
                reject(connection,Component.translatable("message.rick_technology_addon.universe.preparation_failed"));
            }
        },player.server);
    }
    public static void tick(MinecraftServer server) {
        Map<UUID,Pending> waiting=PENDING.get(server);
        if(waiting!=null)waiting.values().removeIf(pending->!pending.connection().isConnected());
    }
    public static void stopping(MinecraftServer server) {
        Map<UUID,Pending> waiting=PENDING.remove(server);
        if(waiting==null)return;
        for(Pending pending:waiting.values())reject(pending.connection(),Component.translatable("multiplayer.disconnect.server_shutdown"));
        waiting.clear();
    }
    private static void reject(Connection connection,Component reason) {
        if(connection.getPacketListener() instanceof net.minecraft.server.network.ServerLoginPacketListenerImpl listener
                && listener instanceof LoginAdmission admission && admission.rtaddon$awaitingPlacement()) listener.disconnect(reason);
        else connection.disconnect(reason);
    }
    private static void resume(Connection connection,ServerPlayer player,CompoundTag data,Runnable original) {
        if(connection.getPacketListener() instanceof LoginAdmission admission) admission.rtaddon$admit();
        Loaded previous=RESUMING.get();RESUMING.set(new Loaded(player,data));
        try{original.run();}finally{if(previous==null)RESUMING.remove();else RESUMING.set(previous);}
    }
}
