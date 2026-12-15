package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndService;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.Lifecycle;
import net.minecraft.Util;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.progress.ChunkProgressListener;
import net.minecraft.world.entity.npc.CatSpawner;
import net.minecraft.world.entity.npc.WanderingTraderSpawner;
import net.minecraft.world.level.levelgen.PatrolSpawner;
import net.minecraft.world.level.levelgen.PhantomSpawner;
import net.minecraft.world.entity.ai.village.VillageSiege;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.LevelVersion;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.minecraft.world.level.storage.WorldData;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.LevelEvent;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Owns only runtime worlds and their independent data. Catalog, admission, holds and deletion belong to UniverseRuntime.
 * Linked: ParallelWorldContext, ParallelServerDataMixin, ParallelLevelMixin and ParallelStorageMixin.
 * 【主附属】在当前存档内挂载自有维度。BTC 独立存档使用单独的挂载入口。
 */
public final class WorldMountAdapter {
    private static final String NAMESPACE="rick_technology_addon";
    private static final Map<ServerLevel,Mount> MOUNTS=new IdentityHashMap<>();
    private static final Map<LevelStorageSource.LevelStorageAccess,Path> PATHS=new IdentityHashMap<>();
    private static final Map<Path, SharedAccess> GROUPS=new java.util.HashMap<>();
    private static final class SharedAccess {
        final LevelStorageSource.LevelStorageAccess access;
        int users;
        SharedAccess(LevelStorageSource.LevelStorageAccess access) { this.access=access; }
    }
    private static final ChunkProgressListener NO_PROGRESS=new ChunkProgressListener() {
        public void updateSpawnPos(ChunkPos pos){}
        public void onStatusChange(ChunkPos pos,ChunkStatus status){}
        public void start(){}
        public void stop(){}
    };
    private record Mount(UUID id,UniverseDimension dimension,Path root,LevelStorageSource.LevelStorageAccess access,
                         PrimaryLevelData data,LevelStem stem) {}
    private WorldMountAdapter(){}

    public static void mountFixed(MinecraftServer server, ResourceKey<Level> key, LevelStem stem) {
        requireServerThread(server);
        var worlds = ForgeWorlds.worldMap(server);
        if (worlds.containsKey(key)) throw new IllegalStateException("Dimension already mounted: " + key.location());
        LevelStorageSource.LevelStorageAccess storage = net.minecraftforge.fml.util.ObfuscationReflectionHelper.getPrivateValue(
            MinecraftServer.class, server, "f_129744_");
        var data = server.getWorldData();
        var level = new ServerLevel(server, Util.backgroundExecutor(), storage,
            new net.minecraft.world.level.storage.DerivedLevelData(data, data.overworldData()), key, stem, NO_PROGRESS,
            server.overworld().isDebug(), BiomeManager.obfuscateSeed(server.overworld().getSeed()), List.of(), false, null);
        worlds.put(key, level);
        ForgeWorlds.changed(server, null);
        MinecraftForge.EVENT_BUS.post(new LevelEvent.Load(level));
        Diagnostics.info("CITADEL_RUNTIME_MOUNTED", "dimension", key.location());
    }

    public static ResourceKey<Level> key(UUID id) {
        return key(id,UniverseDimension.OVERWORLD);
    }
    public static ResourceKey<Level> key(UUID id,UniverseDimension dimension) { return dimension.key(id); }
    /** A namespaced key alone is not evidence of a mounted or authorized universe. */
    public static UUID id(Level level) {return id(level.dimension().location());}
    public static UUID id(ResourceLocation location) {
        if(!NAMESPACE.equals(location.getNamespace()))return null;
        if(UniverseDimension.of(location)==null)return null;
        String[] parts=location.getPath().split("/");
        try{return UUID.fromString(parts[1]);}
        catch(IllegalArgumentException invalid){return null;}
    }
    /** FieldResidents uses the mounted identity each game tick without reparsing dimension keys. */
    public static synchronized UUID mountedId(ServerLevel level) {
        Mount mount = MOUNTS.get(level);
        return mount == null ? null : mount.id();
    }
    public static synchronized boolean owns(ServerLevel level) {return MOUNTS.containsKey(level);}
    public static boolean isMounted(MinecraftServer server,UUID id) {
        return !levels(server,id).isEmpty();
    }
    public static List<ServerLevel> levels(MinecraftServer server,UUID id) {
        return java.util.Arrays.stream(UniverseDimension.values()).map(child->server.getLevel(key(id,child)))
            .filter(level->level!=null&&owns(level)).toList();
    }
    public static Path metadata(Path root,UniverseDimension dimension) {
        return root.resolve(dimension.suffix()).resolve("universe-world.dat");
    }
    public static boolean busy(ServerLevel level) {
        return level.getChunkSource().chunkMap.hasWork() || level.getChunkSource().getPendingTasksCount() != 0;
    }
    /** Minecraft has already closed its levels; release our independent session locks and references. */
    public static synchronized void stopped(MinecraftServer server) {
        for(var iterator=MOUNTS.entrySet().iterator();iterator.hasNext();) {
            var entry=iterator.next();if(entry.getKey().getServer()!=server)continue;
            MirrorChunkPipeline.detach(entry.getKey());
            try{release(entry.getValue());}catch(IOException failure){Diagnostics.error("UNIVERSE_STORAGE_CLOSE_FAILED",failure,"universe",entry.getValue().id());}
            iterator.remove();
        }
    }
    public static synchronized Long seed(ServerLevel level) {
        Mount mount=MOUNTS.get(level);
        return mount==null?null:mount.data().worldGenOptions().seed();
    }
    public static synchronized WorldData data(ServerLevel level) {
        Mount mount=MOUNTS.get(level);return mount==null?null:mount.data();
    }
    public static synchronized Path dimensionPath(LevelStorageSource.LevelStorageAccess access,
                                                  ResourceKey<Level> key,Path original) {
        Path root=PATHS.get(access);
        UniverseDimension child=UniverseDimension.of(key.location());
        return root!=null&&id(key.location())!=null?root.resolve(child.suffix()):original;
    }

    /** create=true is only for a catalog-confirmed new identity; a missing existing universe is never recreated. */
    public static ServerLevel mount(MinecraftServer server,UUID id,long seed,Path root,boolean create)throws IOException {
        return mount(server,id,seed,root,create,level->{});
    }
    @FunctionalInterface public interface MountedSetup { void attach(ServerLevel level)throws IOException; }
    /** Installs the chunk admission/initialization boundary before any LevelEvent.Load listener runs. */
    public static ServerLevel mount(MinecraftServer server,UUID id,long seed,Path root,boolean create,MountedSetup setup)throws IOException {
        return mount(server,id,UniverseDimension.OVERWORLD,seed,root,create,setup);
    }
    public static ServerLevel mount(MinecraftServer server,UUID id,UniverseDimension child,long seed,Path root,
                                    boolean create,MountedSetup setup)throws IOException {
        requireServerThread(server);
        ResourceKey<Level> dimension=key(id,child);
        ServerLevel existing=server.getLevel(dimension);
        if(existing!=null) {
            if(!owns(existing))throw new IOException("Dimension key already owned: "+dimension.location());
            return existing;
        }
        Path directory=root.toAbsolutePath().normalize();
        if(!directory.getFileName().toString().equals(id.toString()))throw new IOException("Universe directory must use its UUID");
        Path state=metadata(directory,child);
        if(!create&&!Files.isRegularFile(state))throw new IOException("Existing universe data is missing: "+id);
        if(create&&Files.exists(state))throw new IOException("New universe identity already exists: "+id);
        Files.createDirectories(directory.resolve(child.suffix()));
        final LevelStorageSource.LevelStorageAccess access=acquire(directory,id);
        ServerLevel level=null;
        try {
            Mount mount=create?newMount(server,id,child,seed,directory,access):readMount(server,id,child,seed,directory,access);
            level=ParallelWorldContext.constructing(server,mount.data(),()->new ServerLevel(server,Util.backgroundExecutor(),
                access,mount.data(),dimension,mount.stem(),NO_PROGRESS,mount.data().isDebugWorld(),
                BiomeManager.obfuscateSeed(seed),child==UniverseDimension.OVERWORLD?
                    List.of(new PhantomSpawner(),new PatrolSpawner(),new CatSpawner(),
                        new VillageSiege(),new WanderingTraderSpawner(mount.data())):List.of(),true,null));
            synchronized(WorldMountAdapter.class){MOUNTS.put(level,mount);}
            level.getWorldBorder().applySettings(mount.data().getWorldBorder());
            saveMetadata(level);
            setup.attach(level);
            ForgeWorlds.worldMap(server).put(dimension,level);
            ForgeWorlds.changed(server,null);
            MinecraftForge.EVENT_BUS.post(new LevelEvent.Load(level));
            Diagnostics.info("UNIVERSE_MOUNTED","universe",id,"dimension",child,"seed",seed,"created",create);
            return level;
        }catch(Exception error) {
            if(level!=null) {
                ForgeWorlds.worldMap(server).remove(dimension,level);
                ForgeWorlds.changed(server,dimension);
                try { ParallelEndService.detach(level); }
                catch(Exception endClose){error.addSuppressed(endClose);}
                synchronized(WorldMountAdapter.class){MOUNTS.remove(level);}
                MirrorChunkPipeline.detach(level);
                try{level.close();}catch(Exception close){error.addSuppressed(close);}
            }
            try{release(directory,access);}catch(Exception close){error.addSuppressed(close);}
            if(error instanceof IOException io)throw io;
            throw new IOException("Unable to mount universe "+id,error);
        }
    }
    public static void close(MinecraftServer server,UUID id)throws IOException {
        requireServerThread(server);
        List<ServerLevel> levels=levels(server,id);
        // Preflight the entire group before closing any sibling (a Nether resident retains all).
        for(ServerLevel level:levels) {
            if(!level.players().isEmpty())throw new IOException("Universe still has players: "+id);
            if(MirrorChunkPipeline.busy(level)||ParallelEndAdmission.busy(level)||ParallelEndService.busy(level)||UniversePortals.busy(level))
                throw new IOException("Universe still has pending chunk work: "+id);
        }
        for(ServerLevel level:levels)closeLevel(server,level);
    }
    private static void closeLevel(MinecraftServer server,ServerLevel level)throws IOException {
        Mount mount;
        synchronized(WorldMountAdapter.class){mount=MOUNTS.get(level);}
        if(mount==null)return;
        level.getChunkSource().removeTicketsOnClosing();
        level.save(null,true,false);
        saveMetadata(level);
        ParallelEndService.detach(level);
        MinecraftForge.EVENT_BUS.post(new LevelEvent.Unload(level));
        // Remove from ticking before closing handles. Failure remains visible to the lifecycle owner.
        ForgeWorlds.worldMap(server).remove(level.dimension(),level);
        ForgeWorlds.changed(server,level.dimension());
        level.close();
        release(mount);
        MirrorChunkPipeline.detach(level);
        synchronized(WorldMountAdapter.class){MOUNTS.remove(level);}
        Diagnostics.info("UNIVERSE_UNMOUNTED","universe",mount.id(),"dimension",mount.dimension());
    }
    /** Called after normal ServerLevel.save too, so autosave persists independent time/weather. */
    public static void saveMetadata(ServerLevel level)throws IOException {
        Mount mount;
        synchronized(WorldMountAdapter.class){mount=MOUNTS.get(level);}
        if(mount==null)return;
        ParallelEndService.save(level);
        mount.data().setWorldBorder(level.getWorldBorder().createSettings());
        var ops=RegistryOps.create(NbtOps.INSTANCE,level.registryAccess());
        CompoundTag state=new CompoundTag();
        state.putInt("Schema",2);state.putUUID("Universe",mount.id());state.putString("Dimension",mount.dimension().suffix());
        state.put("Data",mount.data().createTag(level.registryAccess(),null));
        state.putString("Special",special(mount.data()).name());
        state.put("Generator",LevelStem.CODEC.encodeStart(ops,mount.stem()).getOrThrow(false,message->{
            throw new IllegalStateException(message);
        }));
        atomicWrite(metadata(mount.root(),mount.dimension()),state);
    }
    private static Mount newMount(MinecraftServer server,UUID id,UniverseDimension child,long seed,Path root,
                                   LevelStorageSource.LevelStorageAccess access) {
        WorldData host=server.getWorldData();
        var source=host.overworldData();
        var entry=UniverseCatalog.get(server).get(id);
        boolean alternate=child==UniverseDimension.OVERWORLD&&entry!=null
            &&entry.kind()==UniverseCatalog.Kind.DIFFERENT_SEED&&seed!=server.overworld().getSeed()&&entry.traits().preset()!=UniverseTraits.Preset.DEFAULT;
        var settings=new LevelSettings(id.toString(),source.getGameType(),source.isHardcore(),source.getDifficulty(),
            source.getAllowCommands(),source.getGameRules().copy(),host.getDataConfiguration());
        var data=new PrimaryLevelData(settings,new WorldOptions(seed,host.worldGenOptions().generateStructures(),false),
            child==UniverseDimension.OVERWORLD&&!alternate?special(host):PrimaryLevelData.SpecialWorldProperty.NONE,Lifecycle.stable());
        ServerLevel sourceLevel=server.getLevel(child.nativeKey());
        if(sourceLevel==null)throw new IllegalStateException("Native dimension is unavailable: "+child);
        data.setSpawn(sourceLevel.getSharedSpawnPos(),sourceLevel.getSharedSpawnAngle());
        data.setGameTime(source.getGameTime());data.setDayTime(source.getDayTime());
        data.setClearWeatherTime(source.getClearWeatherTime());data.setRainTime(source.getRainTime());
        data.setRaining(source.isRaining());data.setThunderTime(source.getThunderTime());data.setThundering(source.isThundering());
        data.setInitialized(true);data.setWorldBorder(server.overworld().getWorldBorder().createSettings());
        var sourceStem=new LevelStem(sourceLevel.dimensionTypeRegistration(),sourceLevel.getChunkSource().getGenerator());
        // Presets replace only the new foreign Overworld; the Nether/End retain their native stem.
        if(alternate) {
            var preset=entry.traits().preset()==UniverseTraits.Preset.AMPLIFIED
                ?net.minecraft.world.level.levelgen.presets.WorldPresets.AMPLIFIED
                :net.minecraft.world.level.levelgen.presets.WorldPresets.LARGE_BIOMES;
            sourceStem=server.registryAccess().registryOrThrow(Registries.WORLD_PRESET)
                .getHolderOrThrow(preset).value().overworld().orElseThrow();
        }
        var ops=RegistryOps.create(NbtOps.INSTANCE,server.registryAccess());
        var encoded=LevelStem.CODEC.encodeStart(ops,sourceStem).getOrThrow(false,message->{throw new IllegalStateException(message);});
        var stem=LevelStem.CODEC.parse(ops,encoded).getOrThrow(false,message->{throw new IllegalStateException(message);});
        return new Mount(id,child,root,access,data,stem);
    }
    private static Mount readMount(MinecraftServer server,UUID id,UniverseDimension child,long seed,Path root,
                                    LevelStorageSource.LevelStorageAccess access)throws IOException {
        CompoundTag state=NbtIo.readCompressed(metadata(root,child).toFile());
        if(state==null||state.getInt("Schema")!=2||!state.hasUUID("Universe")||!state.getUUID("Universe").equals(id)
                ||!child.suffix().equals(state.getString("Dimension")))
            throw new IOException("Invalid universe ownership metadata");
        CompoundTag raw=state.getCompound("Data");
        var dynamic=new Dynamic<>(NbtOps.INSTANCE,raw);
        var options=WorldOptions.CODEC.codec().parse(NbtOps.INSTANCE,raw.getCompound("WorldGenSettings"))
            .getOrThrow(false,message->{throw new IllegalStateException(message);});
        if(options.seed()!=seed)throw new IOException("Universe seed differs from catalog");
        var settings=LevelSettings.parse(dynamic,server.getWorldData().getDataConfiguration());
        var data=PrimaryLevelData.parse(dynamic,server.getFixerUpper(),raw.getInt("DataVersion"),null,settings,
            LevelVersion.parse(dynamic),PrimaryLevelData.SpecialWorldProperty.valueOf(state.getString("Special")),options,Lifecycle.stable());
        var ops=RegistryOps.create(NbtOps.INSTANCE,server.registryAccess());
        var stem=LevelStem.CODEC.parse(ops,state.get("Generator")).getOrThrow(false,message->{throw new IllegalStateException(message);});
        return new Mount(id,child,root,access,data,stem);
    }
    private static synchronized LevelStorageSource.LevelStorageAccess acquire(Path root,UUID id)throws IOException {
        SharedAccess shared=GROUPS.get(root);
        if(shared==null) {
            LevelStorageSource.LevelStorageAccess access;
            try { access=LevelStorageSource.createDefault(root.getParent()).validateAndCreateAccess(id.toString()); }
            catch(net.minecraft.world.level.validation.ContentValidationException invalid) {
                throw new IOException("Invalid universe storage directory",invalid);
            }
            shared=new SharedAccess(access); GROUPS.put(root,shared); PATHS.put(access,root);
        }
        shared.users++;
        return shared.access;
    }
    private static synchronized void release(Mount mount)throws IOException { release(mount.root(),mount.access()); }
    private static synchronized void release(Path root,LevelStorageSource.LevelStorageAccess access)throws IOException {
        SharedAccess shared=GROUPS.get(root);
        if(shared==null||shared.access!=access)throw new IOException("Universe storage ownership mismatch");
        if(shared.users==1) {
            access.close(); GROUPS.remove(root); PATHS.remove(access);
        } else shared.users--;
    }
    private static PrimaryLevelData.SpecialWorldProperty special(WorldData data) {
        return data.isDebugWorld()?PrimaryLevelData.SpecialWorldProperty.DEBUG:data.isFlatWorld()?
            PrimaryLevelData.SpecialWorldProperty.FLAT:PrimaryLevelData.SpecialWorldProperty.NONE;
    }
    public static void atomicWrite(Path destination,CompoundTag tag)throws IOException {
        Path temporary=destination.resolveSibling(destination.getFileName()+".tmp");
        NbtIo.writeCompressed(tag,temporary.toFile());
        try{Files.move(temporary,destination,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
        catch(java.nio.file.AtomicMoveNotSupportedException unsupported){Files.move(temporary,destination,StandardCopyOption.REPLACE_EXISTING);}
    }
    public static void requireServerThread(MinecraftServer server) {
        if(!server.isSameThread())throw new IllegalStateException("World operation requires the server thread");
    }
    /** Actual Forge 47.4.0 methods/fields, checked on the installed patched server JAR.
     * Reflection keeps these Forge-only members out of the vanilla compile dependency and its unit-test fixtures. */
    private static final class ForgeWorlds {
        private static final Method WORLD_MAP=method("forgeGetWorldMap"),DIRTY=method("markWorldsDirty"),ARRAY=method("getWorldArray");
        private static final Field TIMES=field("perWorldTickTimes");
        private static Method method(String name) {
            try{Method value=MinecraftServer.class.getDeclaredMethod(name);value.setAccessible(true);return value;}
            catch(ReflectiveOperationException error){throw new ExceptionInInitializerError(error);}
        }
        private static Field field(String name) {
            try{Field value=MinecraftServer.class.getDeclaredField(name);value.setAccessible(true);return value;}
            catch(ReflectiveOperationException error){throw new ExceptionInInitializerError(error);}
        }
        @SuppressWarnings("unchecked") static Map<ResourceKey<Level>,ServerLevel> worldMap(MinecraftServer server) {
            try{return (Map<ResourceKey<Level>,ServerLevel>)WORLD_MAP.invoke(server);}
            catch(ReflectiveOperationException error){throw new IllegalStateException(error);}
        }
        static void changed(MinecraftServer server,ResourceKey<Level> removed) {
            try{if(removed!=null)((Map<?,?>)TIMES.get(server)).remove(removed);DIRTY.invoke(server);ARRAY.invoke(server);}
            catch(ReflectiveOperationException error){throw new IllegalStateException(error);}
        }
    }
}
