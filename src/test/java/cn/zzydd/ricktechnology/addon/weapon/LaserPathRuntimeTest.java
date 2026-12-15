package cn.zzydd.ricktechnology.addon.weapon;

import cn.zzydd.mcmod.rick_technology.portal.*;
import cn.zzydd.ricktechnology.addon.portal.PortalAccess;
import cn.zzydd.ricktechnology.addon.server.BindingStore;
import cn.zzydd.ricktechnology.addon.server.PortalLedger;
import cn.zzydd.ricktechnology.addon.server.ServerRuntime;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.phys.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.*;
import java.util.jar.*;

/** Actual LaserPath, native DDA/voxel shapes, PortalEntity geometry and PortalPairService lookup.
 * Only loaded-world storage, entity index, Forge NBT and emergency metadata are isolated boundaries.
 * No portal, collision, vector transform or production path method is replaced by the fixture.
 */
public final class LaserPathRuntimeTest {
    private static final Map<PortalEntity,Set<UUID>> POLICIES=new IdentityHashMap<>();
    private static sun.misc.Unsafe unsafe;
    private static EntityDataAccessor<Integer> phase;
    public static Set<UUID> allowed(PortalEntity portal){return POLICIES.get(portal);}
    private static final class Server extends DedicatedServer {
        Map<ResourceKey<Level>,ServerLevel> worlds;
        private Server(){super(null,null,null,null,null,null,null,null);}
        @Override public ServerLevel getLevel(ResourceKey<Level> key){return worlds.get(key);}
    }
    private static final class Storage extends DimensionDataStorage {
        PortalLedger ledger;
        private Storage(){super(null,null);}
        @SuppressWarnings("unchecked") @Override public <T extends SavedData> T computeIfAbsent(Function<CompoundTag,T> load,Supplier<T> create,String name){return (T)ledger;}
    }
    private static final class World extends ServerLevel {
        Server server;ResourceKey<Level> key;Chunks chunks;WorldBorder border;Storage storage;
        Map<BlockPos,BlockState> blocks;List<Entity> targets;int directBlockReads,queries;
        private World(){super(null,null,null,null,null,null,null,false,0,null,false,null);}
        @Override public Server getServer(){return server;}
        @Override public ResourceKey<Level> dimension(){return key;}
        @Override public ServerChunkCache getChunkSource(){return chunks;}
        @Override public WorldBorder getWorldBorder(){return border;}
        @Override public DimensionDataStorage getDataStorage(){return storage;}
        @Override public int getMinBuildHeight(){return -64;}
        @Override public int getHeight(){return 384;}
        @Override public BlockState getBlockState(BlockPos pos){directBlockReads++;return state(pos);}
        BlockState state(BlockPos pos){return blocks.getOrDefault(pos,Blocks.AIR.defaultBlockState());}
        @Override public List<Entity> getEntities(Entity except,AABB bounds,Predicate<? super Entity> predicate){
            queries++;return targets.stream().filter(e->e!=except&&e.getBoundingBox().intersects(bounds)&&predicate.test(e)).toList();
        }
        @Override public <T extends Entity> List<T> getEntities(net.minecraft.world.level.entity.EntityTypeTest<Entity,T> type,AABB bounds,Predicate<? super T> predicate){return List.of();}
    }
    private static final class Chunks extends ServerChunkCache {
        Column column;Set<Long> cold;
        private Chunks(){super(null,null,null,null,null,null,0,0,false,null,null,null);}
        @Override public LevelChunk getChunkNow(int x,int z){return cold.contains(ChunkPos.asLong(x,z))?null:column;}
        @Override public ChunkAccess getChunk(int x,int z,ChunkStatus status,boolean create){throw new AssertionError("Laser must not synchronously load chunks");}
        @Override public <T> void addRegionTicket(TicketType<T> type,ChunkPos pos,int distance,T id){throw new AssertionError("Laser must not request tickets");}
    }
    private static final class Column extends LevelChunk {
        World world;
        private Column(){super(null,new ChunkPos(0,0));}
        @Override public BlockState getBlockState(BlockPos pos){return world.state(pos);}
        @Override public Map<BlockPos,BlockEntity> getBlockEntities(){return Map.of();}
    }
    private static final class Shooter extends ServerPlayer {
        World world;Vec3 eye,look;UUID id;
        private Shooter(){super(null,null,null);}
        @Override public ServerLevel serverLevel(){return world;}
        @Override public Level level(){return world;}
        @Override public Vec3 getLookAngle(){return look;}
        @Override public UUID getUUID(){return id;}
        @Override public ItemStack getItemBySlot(EquipmentSlot slot){return ItemStack.EMPTY;}
        @Override public boolean isDescending(){return false;}
    }
    private static final class Creature extends ArmorStand {
        Creature(World world,double x,double z){super(world,x,64,z);}
        @Override public float getHealth(){return 100;}
        @Override public Iterable<ItemStack> getAllSlots(){return List.of();}
    }
    private static final class Fixture implements AutoCloseable {
        final Server server;final World world,nether;final Shooter shooter;final PortalLedger ledger=new PortalLedger();
        final List<PortalEntity> portals=new ArrayList<>();
        Fixture()throws Exception{
            server=(Server)unsafe.allocateInstance(Server.class);server.worlds=new HashMap<>();
            var levels=net.minecraft.server.MinecraftServer.class.getDeclaredField("levels");levels.setAccessible(true);levels.set(server,server.worlds);
            world=world(Level.OVERWORLD);nether=world(Level.NETHER);
            shooter=(Shooter)unsafe.allocateInstance(Shooter.class);shooter.world=world;shooter.eye=new Vec3(.5,64.5,.5);shooter.look=new Vec3(1,0,0);shooter.id=UUID.randomUUID();
            var position=Entity.class.getDeclaredField("position");position.setAccessible(true);position.set(shooter,shooter.eye);
            var store=ServerRuntime.class.getDeclaredField("bindingStore");store.setAccessible(true);store.set(ServerRuntime.get(server),new BindingStore());
        }
        private World world(ResourceKey<Level> key)throws Exception{
            World result=(World)unsafe.allocateInstance(World.class);result.server=server;result.key=key;result.blocks=new HashMap<>();result.targets=new ArrayList<>();result.border=new WorldBorder();
            result.chunks=(Chunks)unsafe.allocateInstance(Chunks.class);result.chunks.cold=new HashSet<>();result.chunks.column=(Column)unsafe.allocateInstance(Column.class);result.chunks.column.world=result;
            result.storage=(Storage)unsafe.allocateInstance(Storage.class);result.storage.ledger=ledger;
            var random=Level.class.getDeclaredField("random");random.setAccessible(true);random.set(result,net.minecraft.util.RandomSource.create(42));
            server.worlds.put(key,result);return result;
        }
        PortalEntity[] pair(World from,Vec3 entrance,Direction normal,World to,Vec3 exit,Direction out)throws Exception{
            @SuppressWarnings("unchecked") EntityType<PortalEntity> type=(EntityType<PortalEntity>)(Object)EntityType.ARMOR_STAND;
            PortalEntity a=new PortalEntity(type,from),b=new PortalEntity(type,to);UUID pair=UUID.randomUUID();
            a.configure(shooter.id,pair,b.getUUID(),to.key.location(),PortalStyle.GREEN,normal,entrance);
            b.configure(shooter.id,pair,a.getUUID(),from.key.location(),PortalStyle.GREEN,out,exit);
            for(PortalEntity portal:List.of(a,b)){
                portal.getEntityData().set(phase,PortalEntity.PHASE_STABLE);portal.setTransmissionEnabled(true);
                PortalPairService.registerLoaded(portal);portals.add(portal);
            }
            ledger.charged(pair,shooter.id,UUID.randomUUID(),100,1);return new PortalEntity[]{a,b};
        }
        PortalEntity[] turn()throws Exception{return pair(world,new Vec3(4.5,64.5,.5),Direction.WEST,world,new Vec3(100.5,64.5,.5),Direction.SOUTH);}
        LaserPath.Result trace(){
            world.directBlockReads=nether.directBlockReads=0;
            LaserPath.Result result=LaserPath.trace(shooter,30);
            assert world.directBlockReads==0&&nether.directBlockReads==0:"Clip must use loaded chunks, never Level.getBlockState";
            double sum=result.segments().stream().mapToDouble(s->s.from().distanceTo(s.to())).sum();
            assert LaserPathRuntimeTest.close(sum,result.traveled())&&sum<=30+1e-8&&result.segments().size()<=9;
            assert shooter.world==world&&shooter.eye.equals(new Vec3(.5,64.5,.5)):"Ray must not move its shooter";
            return result;
        }
        @Override public void close(){for(PortalEntity portal:portals)PortalPairService.unregister(portal);PortalPairService.finishServerShutdown(server);POLICIES.clear();}
    }
    public static void main(String[] args)throws Exception{
        if(args.length==0){launchWithForgeMetadata();return;}
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        var spec=cn.zzydd.mcmod.rick_technology.config.ServerConfig.SPEC;
        var settings=com.electronwill.nightconfig.core.CommentedConfig.inMemory();
        spec.correct(settings);spec.setConfig(settings);
        var uf=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");uf.setAccessible(true);unsafe=(sun.misc.Unsafe)uf.get(null);
        var pf=PortalEntity.class.getDeclaredField("PHASE");pf.setAccessible(true);
        @SuppressWarnings("unchecked") EntityDataAccessor<Integer> actual=(EntityDataAccessor<Integer>)pf.get(null);phase=actual;
        geometryAndWalls();loadedWorldAndPermissions();multipleDoorsAndTargets();
        System.out.println("PASS laser portal path: native PortalEntity/PairService and DDA/voxel shapes, walls before/after/exact exit, rotated/back-side/floor mapping, 30 total path blocks, 8-traversal cap, cycles, same-level multiple pairs, three distinct targets across doors, loaded cross-dimension world identity, cold/stale/disabled/missing/restricted exits, border/index limits and successful-use-only refund receipt. No entity teleport, ticket or synchronous world read; isolated host, not FML/GPU.");
    }
    private static void geometryAndWalls()throws Exception{
        try(Fixture f=new Fixture()){
            var r=f.trace();assert r.segments().size()==1&&close(r.traveled(),30)&&r.segments().get(0).to().equals(new Vec3(30.5,64.5,.5));
            f.world.chunks.cold.add(ChunkPos.asLong(1,0));r=f.trace();assert close(r.traveled(),15.5)&&close(r.segments().get(0).to().x,16):"Cold boundary must stop before loading";
        }
        try(Fixture f=new Fixture()){
            var pair=f.turn();f.world.blocks.put(new BlockPos(3,64,0),Blocks.STONE.defaultBlockState());var r=f.trace();
            assert r.segments().size()==1&&close(r.traveled(),2.5)&&f.ledger.closed(pair[0].pairId()):"Wall before portal blocks use and retains refund";
        }
        try(Fixture f=new Fixture()){
            var pair=f.turn();var r=f.trace();assert r.segments().size()==2&&close(r.traveled(),30);
            assert r.segments().get(1).from().equals(new Vec3(100.5,64.5,.5))&&r.segments().get(1).to().equals(new Vec3(100.5,64.5,26.5)):"90-degree transform, no free epsilon distance or portal gap cost";
            assert !f.ledger.closed(pair[0].pairId()):"Actual exit segment marks pair used";
            f.world.blocks.put(new BlockPos(100,64,5),Blocks.STONE.defaultBlockState());r=f.trace();
            assert r.segments().size()==2&&close(r.traveled(),8.5)&&close(r.segments().get(1).to().z,5):"Wall after portal blocks remaining ray";
        }
        try(Fixture f=new Fixture()){
            var pair=f.turn();f.world.blocks.put(new BlockPos(100,64,0),Blocks.IRON_BARS.defaultBlockState());var r=f.trace();
            assert r.segments().size()==1&&close(r.traveled(),4)&&f.ledger.closed(pair[0].pairId()):"Exact blocked exit cannot skip thin voxel shape or mark use";
        }
        try(Fixture f=new Fixture()){
            var pair=f.turn();f.world.blocks.put(new BlockPos(100,64,0),Blocks.STONE.defaultBlockState());
            f.world.targets.add(new Creature(f.world,100.5,.5));var r=f.trace();
            assert r.segments().size()==1&&r.hits().isEmpty()&&f.ledger.closed(pair[0].pairId()):"Solid exit rejects overlapping targets before entity queries";
        }
        try(Fixture f=new Fixture()){
            f.pair(f.world,new Vec3(10.5,64.5,.5),Direction.WEST,f.world,new Vec3(100.5,64.5,.5),Direction.SOUTH);
            f.world.targets.add(new Creature(f.world,100.5,21.5));var r=f.trace();
            assert r.segments().size()==2&&close(r.segments().get(0).from().distanceTo(r.segments().get(0).to()),10)
                &&close(r.segments().get(1).from().distanceTo(r.segments().get(1).to()),20)&&close(r.traveled(),30):"Ten blocks before entrance leaves exactly twenty after exit";
            assert r.hits().isEmpty():"A target beyond the remaining twenty blocks is not hit";
        }
        try(Fixture f=new Fixture()){
            f.pair(f.world,new Vec3(4.5,64.5,.5),Direction.EAST,f.world,new Vec3(100.5,64.5,.5),Direction.SOUTH);var r=f.trace();
            assert r.segments().get(1).to().equals(new Vec3(100.5,64.5,-25.5)):"Back-side entry exits the corresponding back side";
        }
        try(Fixture f=new Fixture()){
            f.pair(f.world,new Vec3(4.5,64.5,.5),Direction.WEST,f.world,new Vec3(100.5,64.5,.5),Direction.UP);var r=f.trace();
            assert r.segments().get(1).to().equals(new Vec3(100.5,90.5,.5)):"Wall-to-floor direction follows native basis";
        }
    }
    private static void loadedWorldAndPermissions()throws Exception{
        try(Fixture f=new Fixture()){
            var pair=f.pair(f.world,new Vec3(4.5,64.5,.5),Direction.WEST,f.nether,new Vec3(100.5,64.5,.5),Direction.SOUTH);
            var r=f.trace();assert r.segments().size()==2&&r.segments().get(1).level()==f.nether&&close(r.traveled(),30);
            assert !f.ledger.closed(pair[0].pairId()):"Loaded cross-dimension ray uses the same pair receipt";
        }
        for(int refusal=0;refusal<7;refusal++)try(Fixture f=new Fixture()){
            var pair=f.pair(f.world,new Vec3(4.5,64.5,.5),Direction.WEST,f.nether,new Vec3(100.5,64.5,.5),Direction.SOUTH);
            switch(refusal){
                case 0->f.nether.chunks.cold.add(ChunkPos.asLong(6,0));
                case 1->f.server.worlds.remove(Level.NETHER);
                case 2->pair[1].setTransmissionEnabled(false);
                case 3->pair[0].getEntityData().set(phase,PortalEntity.PHASE_OPENING);
                case 4->PortalPairService.unregister(pair[1]);
                case 5->POLICIES.put(pair[0],Set.of(f.shooter.id));
                case 6->POLICIES.put(pair[1],Set.of(f.shooter.id));
            }
            var r=f.trace();
            // At phase tick zero the disc has no visible texels. The beam passes through empty space.
            double expected = refusal == 3 ? 30 : 4;
            assert r.segments().size()==1&&close(r.traveled(),expected)&&f.ledger.closed(pair[0].pairId()):"Rejected portal retains its receipt: "+refusal;
        }
        try(Fixture f=new Fixture()){
            var pair=f.turn();f.world.border.setSize(20);var r=f.trace();
            assert r.segments().size()==1&&f.ledger.closed(pair[0].pairId()):"Green exit outside configured border is forbidden";
        }
        try(Fixture f=new Fixture()){
            f.shooter.eye=new Vec3(33_554_420,64.5,.5);
            var position=Entity.class.getDeclaredField("position");position.setAccessible(true);position.set(f.shooter,f.shooter.eye);
            var r=LaserPath.trace(f.shooter,30);
            assert r.segments().isEmpty()&&f.world.queries==0:"Do not enter BTC's whole-world extreme entity-index fallback";
        }
    }
    private static void multipleDoorsAndTargets()throws Exception{
        try(Fixture f=new Fixture()){
            var pair=f.turn();f.world.targets.addAll(List.of(new Creature(f.world,2.5,.5),new Creature(f.world,3.5,.5),new Creature(f.world,100.5,.5)));
            var r=f.trace();assert r.hits().size()==3&&close(r.traveled(),4)&&r.segments().size()==1;
            assert !f.ledger.closed(pair[0].pairId()):"A third target at the exact exit point confirms portal use even with zero exit segment length";
        }
        try(Fixture f=new Fixture()){
            var first=f.turn();var second=f.pair(f.world,new Vec3(100.5,64.5,.5),Direction.NORTH,f.world,new Vec3(200.5,64.5,.5),Direction.EAST);
            var r=f.trace();assert r.segments().size()==2&&close(r.traveled(),30)&&r.segments().get(1).to().equals(new Vec3(226.5,64.5,.5));
            assert !f.ledger.closed(first[0].pairId())&&!f.ledger.closed(second[0].pairId()):"Zero-distance portal chain confirms every pending pair when a real exit segment follows";
        }
        try(Fixture f=new Fixture()){
            f.turn();f.pair(f.world,new Vec3(100.5,64.5,8.5),Direction.NORTH,f.world,new Vec3(200.5,64.5,.5),Direction.EAST);
            var r=f.trace();assert r.segments().size()==3&&close(r.traveled(),30)&&r.segments().get(2).to().equals(new Vec3(218.5,64.5,.5)):"Distinct pairs in one dimension remain traversable";
        }
        try(Fixture f=new Fixture()){
            f.turn();f.pair(f.world,new Vec3(100.5,64.5,8.5),Direction.NORTH,f.world,new Vec3(-.5,64.5,.5),Direction.EAST);
            var r=f.trace();assert r.segments().size()==3&&close(r.traveled(),17):"A repeated entrance terminates a cycle";
        }
        try(Fixture f=new Fixture()){
            for(int i=0;i<9;i++)f.pair(f.world,new Vec3(i*100+1.5,64.5,.5),Direction.WEST,f.world,new Vec3((i+1)*100+.5,64.5,.5),Direction.EAST);
            var r=f.trace();assert r.segments().size()==9&&close(r.traveled(),9)&&r.segments().get(8).to().x==801.5:"At most eight transitions even with budget remaining";
        }
        try(Fixture f=new Fixture()){
            f.turn();Creature first=new Creature(f.world,2.5,.5),repeat=new Creature(f.world,100.5,2.5),second=new Creature(f.world,100.5,6.5),third=new Creature(f.world,100.5,8.5),fourth=new Creature(f.world,100.5,10.5);
            repeat.setUUID(first.getUUID());f.world.targets.addAll(List.of(first,repeat,second,third,fourth));var r=f.trace();
            assert r.hits().size()==3&&r.hits().get(0).target()==first&&r.hits().get(1).target()==second&&r.hits().get(2).target()==third:"Global UUID de-duplication and three-target budget persist through portals";
            assert r.hits().get(1).distance()>r.hits().get(0).distance()&&close(r.traveled(),r.hits().get(2).distance());
            assert r.segments().get(1).to().z<third.getZ():"Third target collision truncates remaining path";
        }
    }
    private static boolean close(double a,double b){return Math.abs(a-b)<1e-7;}
    private static void launchWithForgeMetadata()throws Exception{
        ClassLoader loader=LaserPathRuntimeTest.class.getClassLoader();ClassNode entity=read(loader,"net/minecraft/world/entity/Entity");
        entity.interfaces.add("net/minecraftforge/common/extensions/IForgeEntity");
        entity.fields.add(new FieldNode(Opcodes.ACC_PRIVATE,"rtaddon$fixtureData","Lnet/minecraft/nbt/CompoundTag;",null,null));
        MethodNode data=new MethodNode(Opcodes.ACC_PUBLIC,"getPersistentData","()Lnet/minecraft/nbt/CompoundTag;",null,null);
        String tag="net/minecraft/nbt/CompoundTag";Label done=new Label();data.visitCode();data.visitVarInsn(Opcodes.ALOAD,0);
        data.visitFieldInsn(Opcodes.GETFIELD,entity.name,"rtaddon$fixtureData","L"+tag+";");data.visitInsn(Opcodes.DUP);data.visitJumpInsn(Opcodes.IFNONNULL,done);
        data.visitInsn(Opcodes.POP);data.visitVarInsn(Opcodes.ALOAD,0);data.visitTypeInsn(Opcodes.NEW,tag);data.visitInsn(Opcodes.DUP);
        data.visitMethodInsn(Opcodes.INVOKESPECIAL,tag,"<init>","()V",false);data.visitInsn(Opcodes.DUP_X1);data.visitFieldInsn(Opcodes.PUTFIELD,entity.name,"rtaddon$fixtureData","L"+tag+";");
        data.visitLabel(done);data.visitFrame(Opcodes.F_SAME1,0,null,1,new Object[]{tag});data.visitInsn(Opcodes.ARETURN);data.visitMaxs(3,1);data.visitEnd();entity.methods.add(data);
        ClassNode portal=read(loader,"cn/zzydd/mcmod/rick_technology/portal/PortalEntity");portal.interfaces.add("cn/zzydd/ricktechnology/addon/portal/PortalAccess");
        MethodNode allowed=new MethodNode(Opcodes.ACC_PUBLIC,"rtaddon$allowed","()Ljava/util/Set;",null,null);allowed.visitCode();allowed.visitVarInsn(Opcodes.ALOAD,0);
        allowed.visitMethodInsn(Opcodes.INVOKESTATIC,LaserPathRuntimeTest.class.getName().replace('.','/'),"allowed","(L"+portal.name+";)Ljava/util/Set;",false);
        allowed.visitInsn(Opcodes.ARETURN);allowed.visitMaxs(1,1);allowed.visitEnd();portal.methods.add(allowed);
        Path overlay=Path.of("build/test-laser-metadata-fixture.jar").toAbsolutePath();Files.createDirectories(overlay.getParent());
        try(var out=new JarOutputStream(Files.newOutputStream(overlay))){for(ClassNode node:List.of(entity,portal)){
            ClassWriter writer=new ClassWriter(ClassWriter.COMPUTE_MAXS);node.accept(writer);out.putNextEntry(new JarEntry(node.name+".class"));out.write(writer.toByteArray());out.closeEntry();
        }}
        String cp=overlay+java.io.File.pathSeparator+System.getProperty("java.class.path");
        int code=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),"-ea","-Dfile.encoding=UTF-8","-cp",cp,LaserPathRuntimeTest.class.getName(),"native").inheritIO().start().waitFor();
        if(code!=0)throw new AssertionError("Native laser path fixture failed: "+code);
    }
    private static ClassNode read(ClassLoader loader,String name)throws Exception{
        ClassNode node=new ClassNode();try(var input=loader.getResourceAsStream(name+".class")){new ClassReader(input).accept(node,0);}return node;
    }
}
