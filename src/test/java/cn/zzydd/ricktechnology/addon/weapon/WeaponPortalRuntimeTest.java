package cn.zzydd.ricktechnology.addon.weapon;

import cn.zzydd.mcmod.rick_technology.portal.*;
import cn.zzydd.mcmod.rick_technology.registry.ModSoundEvents;
import cn.zzydd.mcmod.rick_technology.util.EntityPortalData;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.*;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.phys.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.Predicate;
import java.util.jar.*;

/** Real bullet sweep -> native portal lookup/partner/exit/rotation/in-place travel.
 * The fixture supplies loaded terrain, ticket bookkeeping, sound sink and Forge persistent NBT only.
 * Cross-dimension reconstruction, real chunk generation and a complete FML server are not simulated.
 */
public final class WeaponPortalRuntimeTest {
    private static final List<AddonNetwork.WeaponTrace> TRACES=new ArrayList<>();
    private static final List<AddonNetwork.WeaponImpact> IMPACTS=new ArrayList<>();
    /** Record the channel send boundary; production packet creation and motion remain unchanged. */
    private static final class Channel extends net.minecraftforge.network.simple.SimpleChannel {
        private Channel(){super(null);}
        @Override public <MSG> void send(net.minecraftforge.network.PacketDistributor.PacketTarget target,MSG message){
            assert target.getDirection()==net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT;
            if(message instanceof AddonNetwork.WeaponTrace trace)TRACES.add(trace);
            else if(message instanceof AddonNetwork.WeaponImpact impact)IMPACTS.add(impact);
            else throw new AssertionError("Unexpected packet: "+message);
        }
    }
    private static final class World extends ServerLevel {
        MinecraftServer server;Chunks chunks;WorldBorder border;Map<UUID,Entity> entities;int clips,sounds,explosions,particles;
        Vec3 explosionPoint,particlePoint;
        List<ServerPlayer> observers;List<Entity> targets=List.of();
        ResourceKey<Level> dimensionKey;
        private World(){super(null,null,null,null,null,null,null,false,0,null,false,null);}
        @Override public MinecraftServer getServer(){return server;}
        @Override public ServerChunkCache getChunkSource(){return chunks;}
        @Override public long getGameTime(){return 100;}
        @Override public boolean isPositionEntityTicking(BlockPos pos){return chunks.ready;}
        @Override public ResourceKey<Level> dimension(){return dimensionKey;}
        @Override public List<ServerPlayer> players(){return observers;}
        @Override public int getMinBuildHeight(){return -64;}
        @Override public int getHeight(){return 384;}
        @Override public WorldBorder getWorldBorder(){return border;}
        @Override public BlockState getBlockState(BlockPos pos){return pos.getX()==5?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState();}
        @Override public net.minecraft.world.level.material.FluidState getFluidState(BlockPos pos){return getBlockState(pos).getFluidState();}
        @Override public BlockHitResult clip(ClipContext context){clips++;return super.clip(context);}
        @Override public List<Entity> getEntities(Entity except,AABB bounds,Predicate<? super Entity> predicate){return targets.stream().filter(e->e!=except&&e.getBoundingBox().intersects(bounds)&&predicate.test(e)).toList();}
        @Override public <T extends Entity> List<T> getEntities(net.minecraft.world.level.entity.EntityTypeTest<Entity,T> type,AABB bounds,Predicate<? super T> predicate){return List.of();}
        @Override public Entity getEntity(UUID id){return entities.get(id);}
        @Override public boolean noCollision(Entity entity,AABB box){return true;}
        @Override public void playSound(Player except,double x,double y,double z,SoundEvent event,SoundSource source,float volume,float pitch){
            sounds++;if(event==SoundEvents.GENERIC_EXPLODE){explosions++;explosionPoint=new Vec3(x,y,z);}
        }
        @Override public <T extends net.minecraft.core.particles.ParticleOptions> int sendParticles(T particle,double x,double y,double z,int count,double dx,double dy,double dz,double speed){
            assert particle==net.minecraft.core.particles.ParticleTypes.EXPLOSION_EMITTER;
            particles++;particlePoint=new Vec3(x,y,z);return 1;
        }
    }
    private static final class Chunks extends ServerChunkCache {
        LevelChunk column;boolean ready;Set<String> tickets;Set<ChunkPos> requested;
        private Chunks(){super(null,null,null,null,null,null,0,0,false,null,null,null);}
        @Override public LevelChunk getChunkNow(int x,int z){return ready?column:null;}
        @Override public ChunkAccess getChunk(int x,int z,ChunkStatus status,boolean create){throw new AssertionError("Projectile must not synchronously load/generate chunks");}
        @Override public <T> void addRegionTicket(TicketType<T> type,ChunkPos pos,int distance,T id){assert distance==0||distance==2;requested.add(pos);tickets.add(pos+":"+distance+":"+id);}
        @Override public <T> void removeRegionTicket(TicketType<T> type,ChunkPos pos,int distance,T id){assert distance==0||distance==2;tickets.remove(pos+":"+distance+":"+id);}
    }
    public static void main(String[] args)throws Exception{
        if(args.length==0){launchWithForgeData();return;}
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        var uf=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");uf.setAccessible(true);var unsafe=(sun.misc.Unsafe)uf.get(null);
        var channelField=AddonNetwork.class.getDeclaredField("channel");channelField.setAccessible(true);
        Object oldChannel=channelField.get(null);channelField.set(null,unsafe.allocateInstance(Channel.class));
        try{
        World world=(World)unsafe.allocateInstance(World.class);world.server=(MinecraftServer)unsafe.allocateInstance(DedicatedServer.class);
        world.dimensionKey=Level.OVERWORLD;
        ServerPlayer observer=(ServerPlayer)unsafe.allocateInstance(ServerPlayer.class);
        var positionField=Entity.class.getDeclaredField("position");positionField.setAccessible(true);positionField.set(observer,new Vec3(5,64,0));
        world.observers=List.of(observer);world.targets=List.of();
        world.border=new WorldBorder();world.entities=new HashMap<>();world.chunks=(Chunks)unsafe.allocateInstance(Chunks.class);
        var randomField=Level.class.getDeclaredField("random");randomField.setAccessible(true);randomField.set(world,net.minecraft.util.RandomSource.create(42));
        world.chunks.column=(LevelChunk)unsafe.allocateInstance(LevelChunk.class);world.chunks.tickets=new HashSet<>();world.chunks.requested=new HashSet<>();
        var sound=ModSoundEvents.PORTAL_TRAVEL.getClass().getDeclaredField("value");sound.setAccessible(true);sound.set(ModSoundEvents.PORTAL_TRAVEL,SoundEvents.PORTAL_TRAVEL);
        @SuppressWarnings("unchecked") EntityType<PortalEntity> portalType=(EntityType<PortalEntity>)(Object)EntityType.ARMOR_STAND;
        PortalEntity source=new PortalEntity(portalType,world),target=new PortalEntity(portalType,world);
        UUID owner=UUID.randomUUID(),pair=UUID.randomUUID();
        source.configure(owner,pair,target.getUUID(),Level.OVERWORLD.location(),PortalStyle.GREEN,Direction.WEST,new Vec3(4,64.25,0));
        target.configure(owner,pair,source.getUUID(),Level.OVERWORLD.location(),PortalStyle.GREEN,Direction.SOUTH,new Vec3(100,64.25,0));
        var phaseField=PortalEntity.class.getDeclaredField("PHASE");phaseField.setAccessible(true);
        @SuppressWarnings("unchecked") EntityDataAccessor<Integer> phase=(EntityDataAccessor<Integer>)phaseField.get(null);
        source.getEntityData().set(phase,PortalEntity.PHASE_STABLE);target.getEntityData().set(phase,PortalEntity.PHASE_STABLE);
        source.setTransmissionEnabled(true);target.setTransmissionEnabled(true);
        PortalPairService.registerLoaded(source);PortalPairService.registerLoaded(target);
        world.entities.put(source.getUUID(),source);world.entities.put(target.getUUID(),target);
        @SuppressWarnings("unchecked") EntityType<PortalBullet> bulletType=(EntityType<PortalBullet>)(Object)EntityType.ARROW;
        PortalBullet bullet=new PortalBullet(bulletType,world);CompoundTag shot=new CompoundTag();shot.putUUID("WeaponShooter",owner);
        bullet.readAdditionalSaveData(shot);bullet.setPos(0,64,0);bullet.setDeltaMovement(8,0,0);
        assert bullet.getBbWidth()==.0625F&&bullet.getBbHeight()==.0625F:"Rhino physical dimensions";
        world.chunks.ready=false;bullet.tick();
        assert bullet.getX()==0&&world.clips==0&&!bullet.isRemoved():"Cold footprint pauses before any world clipping";
        assert TRACES.isEmpty():"Waiting in a cold chunk must not create a flight trace";
        assert world.chunks.requested.size()==4&&world.chunks.requested.stream().allMatch(chunk->chunk.x<=0):
            "The portal at x=4 truncates ticket requests; unused travel past the entrance must not load";
        world.chunks.ready=true;
        assert world.clip(new ClipContext(bullet.position(),bullet.position().add(8,0,0),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,bullet)).getLocation().x==5;
        bullet.tick();
        assert TRACES.isEmpty():"Single projectiles must not broadcast a separate trace";
        assert !bullet.isRemoved()&&Math.abs(bullet.getX()-100)<1e-7:"The real native same-level teleport moved the same bullet before the wall hit";
        assert Math.abs(bullet.getDeltaMovement().x)<1e-7&&Math.abs(bullet.getDeltaMovement().z-8)<1e-7:"Native basis transformation rotates the full Rhino 8-block velocity";
        assert Math.abs(bullet.xo-bullet.getX())<1e-7&&Math.abs(bullet.zo-bullet.getZ())<1e-7:"Native transfer resets previous position to bound the next sweep";
        assert EntityPortalData.hasExitLock(bullet)&&EntityPortalData.exitLock(bullet).equals(target.getUUID());
        assert world.sounds==2:"Native portal travel emits entry and exit sounds";
        assert world.chunks.tickets.isEmpty():"Successful traversal immediately releases entrance tickets";
        CompoundTag saved=new CompoundTag();bullet.addAdditionalSaveData(saved);
        assert saved.getUUID("WeaponShooter").equals(owner)&&saved.getInt("WeaponAge")==2;
        PortalBullet restored=new PortalBullet(bulletType,world);restored.readAdditionalSaveData(saved);
        CompoundTag again=new CompoundTag();restored.addAdditionalSaveData(again);
        assert again.getUUID("WeaponShooter").equals(owner)&&again.getInt("WeaponAge")==2;
        assert again.getBoolean("WeaponYellow"):"Legacy unsaved-color bullets retain their previous yellow appearance";
        bullet.discard();assert world.chunks.tickets.isEmpty():"Removal releases all projectile tickets";
        // The new M79 dimensions/color/velocity must use the same native portal path as Rhino.
        for(boolean yellow:new boolean[]{false,true}){
            CompoundTag grenadeData=shot.copy();grenadeData.putBoolean("WeaponBlast",true);grenadeData.putBoolean("WeaponYellow",yellow);
            PortalBullet grenade=new PortalBullet(bulletType,world);grenade.readAdditionalSaveData(grenadeData);
            grenade.setPos(3,64,0);grenade.setDeltaMovement(1.875,0,0);grenade.tick();
            assert !grenade.isRemoved()&&Math.abs(grenade.getX()-100)<1e-7&&grenade.blast()&&grenade.yellow()==yellow;
            assert grenade.getBbWidth()==.5F&&grenade.getBbHeight()==.5F;
            assert grenade.getDeltaMovement().distanceTo(new Vec3(0,0,1.875))<1e-7&&EntityPortalData.hasExitLock(grenade);
            assert world.chunks.tickets.isEmpty():"Already active portal chunks need no projectile tickets";
            grenade.discard();
        }
        // A loaded portal is only a candidate; the nearer wall must still block traversal.
        source.setPos(6,64.25,0);int priorSounds=world.sounds;
        PortalBullet obstructed=new PortalBullet(bulletType,world);obstructed.readAdditionalSaveData(shot);
        obstructed.setPos(0,64,0);obstructed.setDeltaMovement(8,0,0);obstructed.tick();
        assert obstructed.isRemoved()&&world.sounds==priorSounds:"Portal preselection cannot skip a nearer wall";
        PortalPairService.unregister(source);PortalPairService.unregister(target);
        TRACES.clear();
        PortalBullet reflected=new PortalBullet(bulletType,world);reflected.readAdditionalSaveData(shot);reflected.setPos(0,64,0);reflected.setDeltaMovement(9,0,0);
        int[] impacts={0};
        java.util.function.Consumer<net.minecraftforge.event.entity.ProjectileImpactEvent> listener=event->{
            if(event.getProjectile()==reflected){impacts[0]++;event.setCanceled(true);reflected.setDeltaMovement(-9,0,0);}
        };
        // Outside ModLauncher, Forge's event transformer has not injected no-arg event constructors.
        // Ask the real event helper to construct its normal parent/child listener lists directly.
        var eventLists=net.minecraftforge.eventbus.api.EventListenerHelper.class.getDeclaredMethod("getListenerListInternal",Class.class,boolean.class);
        eventLists.setAccessible(true);eventLists.invoke(null,net.minecraftforge.event.entity.EntityEvent.class,true);
        eventLists.invoke(null,net.minecraftforge.event.entity.ProjectileImpactEvent.class,true);
        // Forge's game bus starts shut down until the FML lifecycle starts it.
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.start();
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.NORMAL,false,net.minecraftforge.event.entity.ProjectileImpactEvent.class,listener);
        try{
            reflected.tick();assert impacts[0]==1&&!reflected.isRemoved()&&reflected.getDeltaMovement().x==-9:
                "Real Forge impact cancellation must preserve third-party reflection velocity: callbacks="+impacts[0]+", removed="+reflected.isRemoved()+", velocity="+reflected.getDeltaMovement();
            assert TRACES.isEmpty():"Reflection must not produce a separate trail";
            CompoundTag reflectedState=new CompoundTag();reflected.addAdditionalSaveData(reflectedState);
            assert reflectedState.getUUID("WeaponShooter").equals(owner):"Reflection cannot erase original-shooter immunity";
        }finally{net.minecraftforge.common.MinecraftForge.EVENT_BUS.unregister(listener);reflected.discard();}
        assert world.chunks.tickets.isEmpty();
        entityContacts(unsafe,world,bulletType,owner);
        int oldExplosions=world.explosions,oldParticles=world.particles,oldImpacts=IMPACTS.size();
        PortalBullet single=new PortalBullet(bulletType,world);single.readAdditionalSaveData(shot);single.setPos(4,64,0);single.setDeltaMovement(9,0,0);
        single.tick();assert single.isRemoved();
        assert TRACES.isEmpty():"Even immediate hits use only the bullet entity light";
        assert world.explosions==oldExplosions&&world.particles==oldParticles:"Single impacts must not play blast feedback";
        assert IMPACTS.size()==oldImpacts;
        CompoundTag blastShot=shot.copy();blastShot.putBoolean("WeaponBlast",true);
        int oldTraces=TRACES.size();
        PortalBullet blast=new PortalBullet(bulletType,world);blast.readAdditionalSaveData(blastShot);blast.setPos(4,64,0);blast.setDeltaMovement(1.5,0,0);
        assert blast.getBbWidth()==.5F&&blast.getBbHeight()==.5F:"M79 physical dimensions survive NBT restoration";
        blast.tick();assert blast.isRemoved();
        assert world.explosions==oldExplosions&&world.particles==oldParticles:"Cosmetic packet replaces native TNT feedback";
        assert IMPACTS.size()==oldImpacts+1&&IMPACTS.get(oldImpacts).point().equals(new Vec3(5,64,0))
            &&IMPACTS.get(oldImpacts).dimension().equals(Level.OVERWORLD.location()):"One cosmetic packet at the real hit point";
        assert world.getBlockState(new BlockPos(5,64,0)).is(Blocks.STONE):"Blast feedback leaves terrain intact";
        assert TRACES.size()==oldTraces:"Blast mode must not use single-shot trace rendering";
        for(boolean muzzleBlocked:new boolean[]{false,true})for(boolean cancel:new boolean[]{true,false}){
            CompoundTag stoppedShot=blastShot.copy();stoppedShot.putBoolean("WeaponMuzzleBlocked",muzzleBlocked);
            PortalBullet stopped=new PortalBullet(bulletType,world);stopped.readAdditionalSaveData(stoppedShot);stopped.setPos(4,64,0);stopped.setDeltaMovement(1.5,0,0);
            int[] calls={0};
            java.util.function.Consumer<net.minecraftforge.event.entity.ProjectileImpactEvent> blocker=event->{
                if(event.getProjectile()==stopped){
                    calls[0]++;
                    if(cancel)event.setCanceled(true);
                    else event.setImpactResult(net.minecraftforge.event.entity.ProjectileImpactEvent.ImpactResult.STOP_AT_CURRENT_NO_DAMAGE);
                }
            };
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.NORMAL,false,net.minecraftforge.event.entity.ProjectileImpactEvent.class,blocker);
            try{stopped.tick();assert calls[0]==1:"Muzzle obstruction must use the same real Forge impact event";assert stopped.isRemoved()!=cancel;}
            finally{net.minecraftforge.common.MinecraftForge.EVENT_BUS.unregister(blocker);stopped.discard();}
            assert world.explosions==oldExplosions&&world.particles==oldParticles&&IMPACTS.size()==oldImpacts+1:"Canceled or no-damage-stop impacts cannot emit false explosions";
        }
        assert world.chunks.tickets.isEmpty();
        // Simulate a third-party event relocating the entity. The trace remains in its source world.
        PortalBullet relocated=new PortalBullet(bulletType,world);relocated.readAdditionalSaveData(shot);relocated.setPos(4,64,0);relocated.setDeltaMovement(9,0,0);
        World otherWorld=(World)unsafe.allocateInstance(World.class);otherWorld.border=new WorldBorder();otherWorld.dimensionKey=Level.NETHER;
        var setLevel=Entity.class.getDeclaredMethod("setLevel",Level.class);setLevel.setAccessible(true);
        java.util.function.Consumer<net.minecraftforge.event.entity.ProjectileImpactEvent> relocate=event->{
            if(event.getProjectile()==relocated){
                event.setCanceled(true);
                try{setLevel.invoke(relocated,otherWorld);}catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
                relocated.setPos(1000,64,0);
            }
        };
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.NORMAL,false,net.minecraftforge.event.entity.ProjectileImpactEvent.class,relocate);
        try{
            relocated.tick();
            assert relocated.level()==otherWorld&&relocated.getX()==1000&&TRACES.isEmpty():"Third-party relocation is preserved without an extra trail";
        }finally{net.minecraftforge.common.MinecraftForge.EVENT_BUS.unregister(relocate);relocated.discard();}
        assert world.chunks.tickets.isEmpty();
        System.out.println("PASS projectile impact feedback: real tick emits exactly one cosmetic impact packet at the hit point; single-shot, canceled and no-damage-stop impacts stay quiet; no terrain change in the isolated fixture.");
        System.out.println("PASS single visual policy: no independent trace packets on ordinary hit, reflection, portal travel or third-party relocation; entity light is the only single-shot display.");
        System.out.println("PASS native projectile portal: Rhino 8-block sweep and green/yellow M79 .5-size/1.875-speed use actual pair lookup and in-place transfer x=4 to x=100, rotated velocity, exit lock and previous-coordinate reset; a nearer wall still wins; tickets stop at entrance instead of unused travel past the entrance and release after traversal; cold waits without world clipping; shooter/age save roundtrip; real Forge cancellation including muzzle obstruction preserves reflection and original shooter. Same-dimension isolated fixture, not FML/cross-dimension/chunk generation.");
        }finally{channelField.set(null,oldChannel);TRACES.clear();IMPACTS.clear();}
    }
    /** Production tick -> real Forge impact event: both modes hit the body before the back wall,
     * even when feet would sort behind it or the muzzle starts inside the body. */
    private static void entityContacts(sun.misc.Unsafe unsafe,World world,EntityType<PortalBullet> type,UUID owner)throws Exception{
        var store=cn.zzydd.ricktechnology.addon.server.ServerRuntime.class.getDeclaredField("bindingStore");store.setAccessible(true);
        store.set(cn.zzydd.ricktechnology.addon.server.ServerRuntime.get(world.server),new cn.zzydd.ricktechnology.addon.server.BindingStore());
        Creature target=(Creature)unsafe.allocateInstance(Creature.class);target.world=world;target.id=UUID.randomUUID();target.data=new CompoundTag();
        var position=Entity.class.getDeclaredField("position");position.setAccessible(true);position.set(target,new Vec3(4.9,64,0));
        target.setBoundingBox(EntityType.ZOMBIE.getDimensions().makeBoundingBox(new Vec3(4.9,64,0)));world.targets=List.of(target);
        for(boolean blast:new boolean[]{false,true})for(boolean inside:new boolean[]{false,true}){
            PortalBullet bullet=new PortalBullet(type,world);CompoundTag tag=new CompoundTag();tag.putUUID("WeaponShooter",owner);tag.putBoolean("WeaponBlast",blast);
            bullet.readAdditionalSaveData(tag);Vec3 start=new Vec3(inside?4.8:3.4,65.8,0);bullet.setPos(start);bullet.setDeltaMovement(blast?1.875:8,0,0);
            Vec3 contact=inside?start:new Vec3(target.getBoundingBox().minX,65.8,0);int[] calls={0};
            java.util.function.Consumer<net.minecraftforge.event.entity.ProjectileImpactEvent> listener=event->{
                if(event.getProjectile()!=bullet)return;calls[0]++;
                assert event.getRayTraceResult() instanceof EntityHitResult hit&&hit.getEntity()==target:"Body is in front of the wall; feet distance must not turn this into a wall hit";
                assert event.getRayTraceResult().getLocation().distanceTo(contact)<1e-8:"Impact must use real body contact in both modes";
                event.setImpactResult(net.minecraftforge.event.entity.ProjectileImpactEvent.ImpactResult.STOP_AT_CURRENT_NO_DAMAGE);
            };
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.NORMAL,false,net.minecraftforge.event.entity.ProjectileImpactEvent.class,listener);
            try{bullet.tick();assert calls[0]==1&&bullet.isRemoved();}finally{net.minecraftforge.common.MinecraftForge.EVENT_BUS.unregister(listener);bullet.discard();}
        }
        world.targets=List.of();
        System.out.println("PASS single/grenade entity contact: actual production tick and Forge impact event use real zombie AABB contact ahead of a back wall, including muzzle-inside case; feet are not used for occlusion. No damage-policy or laser changes.");
    }
    private static final class Creature extends net.minecraft.world.entity.monster.Zombie implements net.minecraftforge.common.extensions.IForgeEntity {
        UUID id;World world;CompoundTag data;
        private Creature(){super(null);}
        @Override public UUID getUUID(){return id;}
        @Override public Level level(){return world;}
        @Override public float getHealth(){return 100;}
        @Override public Iterable<net.minecraft.world.item.ItemStack> getAllSlots(){return List.of();}
        @Override public CompoundTag getPersistentData(){return data;}
        @Override public <T> net.minecraftforge.common.util.LazyOptional<T> getCapability(net.minecraftforge.common.capabilities.Capability<T> capability,net.minecraft.core.Direction direction){throw new AssertionError();}
        @Override public boolean canUpdate(){throw new AssertionError();}
        @Override public void canUpdate(boolean value){throw new AssertionError();}
        @Override public Collection<net.minecraft.world.entity.item.ItemEntity> captureDrops(){throw new AssertionError();}
        @Override public Collection<net.minecraft.world.entity.item.ItemEntity> captureDrops(Collection<net.minecraft.world.entity.item.ItemEntity> drops){throw new AssertionError();}
        @Override public boolean canTrample(BlockState state,BlockPos pos,float fall){throw new AssertionError();}
        @Override public boolean isAddedToWorld(){throw new AssertionError();}
        @Override public void onAddedToWorld(){throw new AssertionError();}
        @Override public void onRemovedFromWorld(){throw new AssertionError();}
        @Override public void revive(){throw new AssertionError();}
        @Override public double getFluidTypeHeight(net.minecraftforge.fluids.FluidType type){throw new AssertionError();}
        @Override public net.minecraftforge.fluids.FluidType getMaxHeightFluidType(){throw new AssertionError();}
        @Override public boolean isInFluidType(java.util.function.BiPredicate<net.minecraftforge.fluids.FluidType,Double> predicate,boolean all){throw new AssertionError();}
        @Override public boolean isInFluidType(){throw new AssertionError();}
        @Override public net.minecraftforge.fluids.FluidType getEyeInFluidType(){throw new AssertionError();}
    }
    private static void launchWithForgeData()throws Exception{
        // Forge adds this real per-entity NBT API. The distribution's vanilla compile JAR omits it.
        // Supply its storage semantics only; no teleport, projectile or collision method is replaced.
        ClassNode entity=new ClassNode();try(var in=WeaponPortalRuntimeTest.class.getClassLoader().getResourceAsStream("net/minecraft/world/entity/Entity.class")){new ClassReader(in).accept(entity,0);}
        entity.fields.add(new FieldNode(Opcodes.ACC_PRIVATE,"rtaddon$fixturePersistentData","Lnet/minecraft/nbt/CompoundTag;",null,null));
        MethodNode method=new MethodNode(Opcodes.ACC_PUBLIC,"getPersistentData","()Lnet/minecraft/nbt/CompoundTag;",null,null);
        String name=entity.name,tag="net/minecraft/nbt/CompoundTag";Label done=new Label();
        method.visitCode();method.visitVarInsn(Opcodes.ALOAD,0);method.visitFieldInsn(Opcodes.GETFIELD,name,"rtaddon$fixturePersistentData","L"+tag+";");
        method.visitInsn(Opcodes.DUP);method.visitJumpInsn(Opcodes.IFNONNULL,done);method.visitInsn(Opcodes.POP);method.visitVarInsn(Opcodes.ALOAD,0);
        method.visitTypeInsn(Opcodes.NEW,tag);method.visitInsn(Opcodes.DUP);method.visitMethodInsn(Opcodes.INVOKESPECIAL,tag,"<init>","()V",false);
        method.visitInsn(Opcodes.DUP_X1);method.visitFieldInsn(Opcodes.PUTFIELD,name,"rtaddon$fixturePersistentData","L"+tag+";");
        method.visitLabel(done);method.visitFrame(Opcodes.F_SAME1,0,null,1,new Object[]{tag});method.visitInsn(Opcodes.ARETURN);method.visitMaxs(3,1);method.visitEnd();entity.methods.add(method);
        ClassWriter writer=new ClassWriter(ClassWriter.COMPUTE_MAXS);entity.accept(writer);
        Path overlay=Path.of("build/test-projectile-entity-fixture.jar").toAbsolutePath();
        try(var out=new JarOutputStream(Files.newOutputStream(overlay))){
            out.putNextEntry(new JarEntry(entity.name+".class"));out.write(writer.toByteArray());out.closeEntry();
        }
        String cp=overlay+java.io.File.pathSeparator+System.getProperty("java.class.path");
        int code=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),"-ea","-cp",cp,WeaponPortalRuntimeTest.class.getName(),"native").inheritIO().start().waitFor();
        if(code!=0)throw new AssertionError("Native projectile portal fixture failed: "+code);
    }
}
