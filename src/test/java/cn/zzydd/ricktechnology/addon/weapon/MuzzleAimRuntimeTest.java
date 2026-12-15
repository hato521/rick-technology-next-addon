package cn.zzydd.ricktechnology.addon.weapon;

import cn.zzydd.ricktechnology.addon.server.BindingStore;
import cn.zzydd.ricktechnology.addon.server.ServerRuntime;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.phys.*;
import java.util.*;
import java.util.function.Predicate;

/** Real native DDA and voxel shapes; only world/chunk storage is isolated. */
public final class MuzzleAimRuntimeTest {
    private static final class World extends ServerLevel {
        Chunks chunks;Map<BlockPos,BlockState> blocks;MinecraftServer server;List<Entity> targets=List.of();
        private World(){super(null,null,null,null,null,null,null,false,0,null,false,null);}
        @Override public ServerChunkCache getChunkSource(){return chunks;}
        @Override public MinecraftServer getServer(){return server;}
        @Override public int getMinBuildHeight(){return -64;}
        @Override public int getHeight(){return 384;}
        @Override public BlockState getBlockState(BlockPos pos){throw new AssertionError("No direct/synchronous Level reads");}
        @Override public List<Entity> getEntities(Entity except,AABB box,Predicate<? super Entity> filter){
            return targets.stream().filter(e->e!=except&&e.getBoundingBox().intersects(box)&&filter.test(e)).toList();
        }
    }
    private static final class Chunks extends ServerChunkCache {
        Column column;Set<Long> cold;
        private Chunks(){super(null,null,null,null,null,null,0,0,false,null,null,null);}
        @Override public LevelChunk getChunkNow(int x,int z){return cold.contains(ChunkPos.asLong(x,z))?null:column;}
        @Override public ChunkAccess getChunk(int x,int z,ChunkStatus status,boolean create){throw new AssertionError("No synchronous loading");}
    }
    private static final class Column extends LevelChunk {
        World world;
        private Column(){super(null,new ChunkPos(0,0));}
        @Override public BlockState getBlockState(BlockPos pos){return world.blocks.getOrDefault(pos,Blocks.AIR.defaultBlockState());}
        @Override public Map<BlockPos,BlockEntity> getBlockEntities(){return Map.of();}
    }
    private static final class Shooter extends ServerPlayer {
        World world;Vec3 look;HumanoidArm arm;UUID id;
        private Shooter(){super(null,null,null);}
        @Override public ServerLevel serverLevel(){return world;}
        @Override public Level level(){return world;}
        @Override public Vec3 getLookAngle(){return look;}
        @Override public HumanoidArm getMainArm(){return arm;}
        @Override public UUID getUUID(){return id;}
        @Override public ItemStack getItemBySlot(EquipmentSlot slot){return ItemStack.EMPTY;}
        @Override public boolean isDescending(){return false;}
    }
    public static void main(String[] args)throws Exception{
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        var uf=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");uf.setAccessible(true);var unsafe=(sun.misc.Unsafe)uf.get(null);
        World world=(World)unsafe.allocateInstance(World.class);world.blocks=new HashMap<>();world.targets=List.of();
        Chunks chunks=(Chunks)unsafe.allocateInstance(Chunks.class);chunks.cold=new HashSet<>();world.chunks=chunks;
        Column column=(Column)unsafe.allocateInstance(Column.class);column.world=world;chunks.column=column;
        Shooter shooter=(Shooter)unsafe.allocateInstance(Shooter.class);shooter.world=world;shooter.look=new Vec3(0,0,1);shooter.arm=HumanoidArm.RIGHT;shooter.id=UUID.randomUUID();
        var position=Entity.class.getDeclaredField("position");position.setAccessible(true);position.set(shooter,new Vec3(.5,64.5,.5));
        world.blocks.put(new BlockPos(0,64,10),Blocks.STONE.defaultBlockState());
        var shot=MuzzleAim.aim(shooter,InteractionHand.MAIN_HAND,30);
        assert !shot.obstructed()&&shot.targetHit();
        assert shot.origin().distanceTo(new Vec3(.28,64.28,1.15))<1e-9;
        assert shot.target().equals(new Vec3(.5,64.5,10)):"Eye ray remains authoritative sight point";
        assert shot.origin().add(shot.direction().scale(shot.origin().distanceTo(shot.target()))).distanceTo(shot.target())<1e-8;
        assert MuzzleAim.aim(shooter,InteractionHand.OFF_HAND,30).origin().distanceTo(new Vec3(.72,64.28,1.15))<1e-9;
        shooter.arm=HumanoidArm.LEFT;
        assert MuzzleAim.aim(shooter,InteractionHand.MAIN_HAND,30).origin().distanceTo(new Vec3(.72,64.28,1.15))<1e-9;
        shooter.arm=HumanoidArm.RIGHT;
        world.blocks.put(new BlockPos(0,64,1),Blocks.STONE.defaultBlockState());
        shot=MuzzleAim.aim(shooter,InteractionHand.MAIN_HAND,30);
        assert shot.obstructed()&&shot.origin().z==1:"Muzzle cannot spawn beyond a near wall";
        world.blocks.remove(new BlockPos(0,64,1));world.blocks.remove(new BlockPos(0,64,10));
        chunks.cold.add(ChunkPos.asLong(0,1));shot=MuzzleAim.aim(shooter,InteractionHand.MAIN_HAND,30);
        assert !shot.obstructed()&&shot.target().z==16:"Cold sight boundary stops without loading";
        chunks.cold.add(ChunkPos.asLong(0,0));assert MuzzleAim.aim(shooter,InteractionHand.MAIN_HAND,30).obstructed();
        chunks.cold.clear();position.set(shooter,new Vec3(.5,64.1,.5));
        world.blocks.put(new BlockPos(0,63,1),Blocks.STONE.defaultBlockState());
        assert MuzzleAim.aim(shooter,InteractionHand.MAIN_HAND,30).obstructed():"Low muzzle below eye must not fire through floor";
        world.blocks.clear();shooter.look=new Vec3(0,1,0);
        shot=MuzzleAim.aim(shooter,InteractionHand.MAIN_HAND,30);
        assert Double.isFinite(shot.direction().x)&&Math.abs(shot.direction().length()-1)<1e-8;
        livingTargets(unsafe,world,shooter,position);
        System.out.println("PASS muzzle aim: real native DDA/voxel shapes, unchanged eye sight target, finite vertical basis, main/off/left mirrors, near-wall/floor obstruction and cold chunk boundaries; actual zombie-sized living target policy, eye selection, single/grenade ballistic paths and exact-contact projectile entity sweep at 0.7/1/3/6 blocks, level/downward head/upper-edge/body aim and both hands. No synchronous world read or GPU camera claim.");
    }
    private static void livingTargets(sun.misc.Unsafe unsafe,World world,Shooter shooter,java.lang.reflect.Field position)throws Exception{
        world.server=(MinecraftServer)unsafe.allocateInstance(DedicatedServer.class);
        var store=ServerRuntime.class.getDeclaredField("bindingStore");store.setAccessible(true);
        store.set(ServerRuntime.get(world.server),new BindingStore());
        Creature target=(Creature)unsafe.allocateInstance(Creature.class);target.world=world;target.id=UUID.randomUUID();target.data=new CompoundTag();
        world.targets=List.of(target);
        var dimensions=EntityType.ZOMBIE.getDimensions();
        for(double distance:new double[]{3,6,.7,1})for(double eyeY:new double[]{65.62,66.62})
            for(double targetY:new double[]{64.8,65.7,64+dimensions.height-.01})
                for(HumanoidArm arm:HumanoidArm.values())for(InteractionHand hand:InteractionHand.values()){
                    Vec3 eye=new Vec3(.5,eyeY,.5),center=new Vec3(.5,64,.5+distance);
                    AABB box=dimensions.makeBoundingBox(center);target.setBoundingBox(box);position.set(target,center);
                    Vec3 sight=new Vec3(.5,targetY,box.minZ);
                    position.set(shooter,eye);shooter.look=sight.subtract(eye).normalize();shooter.arm=arm;
                    var shot=MuzzleAim.aim(shooter,hand,128);
                    assert !shot.obstructed()&&shot.targetHit()&&shot.target().distanceTo(sight)<1e-7:
                        "Eye ray must choose the living target, including its upper front edge";
                    for(boolean blast:new boolean[]{false,true}){
                        Vec3 velocity=MuzzleAim.velocity(shot,blast,false),start=shot.origin();
                        assert Math.abs(velocity.length()-(blast?1.875:8))<1e-8;
                        EntityHitResult hit=null;Vec3 contact=null;
                        for(int tick=0;tick<200&&hit==null;tick++){
                            Vec3 end=start.add(velocity);
                            contact=box.contains(start)?start:box.clip(start,end).orElse(null);
                            hit=ProjectileHits.find(world,shooter,start,end,new AABB(start,end).inflate(1),e->WeaponDamage.canHit(shooter,e,false));
                            start=end;velocity=BulletBallistics.next(velocity,blast,false);
                        }
                        assert hit!=null&&hit.getEntity()==target:"Both projectile modes must hit the sight target, including overlapping muzzle";
                        assert contact!=null&&hit.getLocation().distanceTo(contact)<1e-8:"Return actual AABB contact, not target feet";
                    }
                }
        world.targets=List.of();
    }
    /** Only entity storage/equipment/Forge capability boundaries are isolated; AABB and hit policy are real. */
    private static final class Creature extends net.minecraft.world.entity.monster.Zombie implements net.minecraftforge.common.extensions.IForgeEntity {
        UUID id;World world;CompoundTag data;
        private Creature(){super(null);}
        @Override public UUID getUUID(){return id;}
        @Override public Level level(){return world;}
        @Override public float getHealth(){return 100;}
        @Override public Iterable<ItemStack> getAllSlots(){return List.of();}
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
}
