package cn.zzydd.ricktechnology.addon.parallel;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.ICapabilitySerializable;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.event.AttachCapabilitiesEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** Registered only by the disposable probe mod; these are never production classes. */
public final class ModCompatibilityFixtures {
    public static final String MOD_ID="parallel_world_probe";
    public static final ResourceLocation CAP_ID=new ResourceLocation(MOD_ID,"opaque_energy");
    private static final DeferredRegister<net.minecraft.world.level.block.Block> BLOCKS=
        DeferredRegister.create(ForgeRegistries.BLOCKS,MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> MACHINES=
        DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES,MOD_ID);
    private static final DeferredRegister<EntityType<?>> ENTITIES=
        DeferredRegister.create(ForgeRegistries.ENTITY_TYPES,MOD_ID);
    private static final DeferredRegister<net.minecraft.world.item.Item> ITEMS=
        DeferredRegister.create(ForgeRegistries.ITEMS,MOD_ID);
    public static final RegistryObject<net.minecraft.world.item.RecordItem> RUIN_DISC=ITEMS.register("ruin_disc",
        RuinDisc::new);
    private static final class RuinDisc extends net.minecraft.world.item.RecordItem {
        RuinDisc(){super(1,net.minecraft.sounds.SoundEvents.MUSIC_DISC_13,new net.minecraft.world.item.Item.Properties().stacksTo(1),178);}
    }
    public static final RegistryObject<FixtureBlock> CONTAINER_BLOCK=BLOCKS.register("local_container",()->new FixtureBlock(0));
    public static final RegistryObject<FixtureBlock> HANDLER_BLOCK=BLOCKS.register("local_handler",()->new FixtureBlock(1));
    public static final RegistryObject<FixtureBlock> PRIVATE_BLOCK=BLOCKS.register("private_machine",()->new FixtureBlock(2));
    public static final RegistryObject<BlockEntityType<ContainerMachine>> CONTAINER=MACHINES.register("local_container",
        ()->machineType(ContainerMachine::new,CONTAINER_BLOCK.get()));
    public static final RegistryObject<BlockEntityType<HandlerMachine>> HANDLER=MACHINES.register("local_handler",
        ()->machineType(HandlerMachine::new,HANDLER_BLOCK.get()));
    public static final RegistryObject<BlockEntityType<PrivateMachine>> PRIVATE=MACHINES.register("private_machine",
        ()->machineType(PrivateMachine::new,PRIVATE_BLOCK.get()));
    public static final RegistryObject<EntityType<FixtureEntity>> ENTITY=ENTITIES.register("local_entity",
        ()->EntityType.Builder.<FixtureEntity>of(FixtureEntity::new,MobCategory.MISC).sized(.5F,.5F)
            .clientTrackingRange(4).build(MOD_ID+":local_entity"));
    private static final Map<Object,CapabilityState> ATTACHED=Collections.synchronizedMap(new WeakHashMap<>());

    private ModCompatibilityFixtures() {}
    /** The offline vanilla compile library lacks Forge's access transformer for the supplier. */
    @SuppressWarnings("unchecked")
    private static <T extends BlockEntity> BlockEntityType<T> machineType(
            java.util.function.BiFunction<BlockPos,BlockState,T> factory,net.minecraft.world.level.block.Block block) {
        try {
            var constructor=BlockEntityType.class.getDeclaredConstructors()[0];
            constructor.setAccessible(true);
            Class<?> supplier=constructor.getParameterTypes()[0];
            Object proxy=java.lang.reflect.Proxy.newProxyInstance(supplier.getClassLoader(),new Class<?>[]{supplier},
                (instance,method,args)->factory.apply((BlockPos)args[0],(BlockState)args[1]));
            return (BlockEntityType<T>)constructor.newInstance(proxy,java.util.Set.of(block),null);
        }catch(ReflectiveOperationException failure){throw new IllegalStateException(failure);}
    }
    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);MACHINES.register(modBus);ENTITIES.register(modBus);ITEMS.register(modBus);
        MinecraftForge.EVENT_BUS.addGenericListener(BlockEntity.class,ModCompatibilityFixtures::attachMachine);
        MinecraftForge.EVENT_BUS.addGenericListener(LevelChunk.class,ModCompatibilityFixtures::attachChunk);
        MinecraftForge.EVENT_BUS.addGenericListener(Entity.class,ModCompatibilityFixtures::attachEntity);
        MinecraftForge.EVENT_BUS.addListener(ModCompatibilityFixtures::entityJoined);
    }
    private static void attachMachine(AttachCapabilitiesEvent<BlockEntity> event) {
        if(event.getObject() instanceof Machine)attach(event);
    }
    private static void attachChunk(AttachCapabilitiesEvent<LevelChunk> event) { attach(event); }
    private static void attachEntity(AttachCapabilitiesEvent<Entity> event) {
        if(event.getObject() instanceof FixtureEntity)attach(event);
    }
    private static <T> void attach(AttachCapabilitiesEvent<T> event) {
        var state=new CapabilityState();ATTACHED.put(event.getObject(),state);
        event.addCapability(CAP_ID,state);event.addListener(state.optional::invalidate);
    }
    private static void entityJoined(EntityJoinLevelEvent event) {
        if(event.getEntity() instanceof FixtureEntity entity)entity.joins++;
    }
    public static CapabilityState capability(Object owner) {
        var value=ATTACHED.get(owner);
        if(value==null)throw new AssertionError("Forge never attached fixture capability to "+owner);
        return value;
    }

    public static final class FixtureBlock extends BaseEntityBlock {
        private final int kind;
        private FixtureBlock(int kind) {super(BlockBehaviour.Properties.of().strength(1));this.kind=kind;}
        @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state) {
            return switch(kind) {
                case 0->new ContainerMachine(pos,state);
                case 1->new HandlerMachine(pos,state);
                default->new PrivateMachine(pos,state);
            };
        }
        @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level,BlockState state,BlockEntityType<T> type) {
            return level.isClientSide?null:(world,pos,block,machine)->((Machine)machine).runtimeTicks++;
        }
    }
    public abstract static class Machine extends BlockEntity {
        public CompoundTag payload=new CompoundTag();
        public int runtimeTicks,loads,removals;
        protected Machine(BlockEntityType<?> type,BlockPos pos,BlockState state) {super(type,pos,state);}
        // Forge adds this lifecycle method at runtime; the vanilla compile facade omits it.
        public void onLoad() {loads++;}
        @Override public void setRemoved() {removals++;super.setRemoved();}
        @Override public void load(CompoundTag data) {super.load(data);payload=data.getCompound("OpaqueMachineState").copy();}
        @Override protected void saveAdditional(CompoundTag data) {super.saveAdditional(data);data.put("OpaqueMachineState",payload.copy());}
    }
    public static final class ContainerMachine extends Machine implements Container {
        private final NonNullList<ItemStack> items=NonNullList.withSize(3,ItemStack.EMPTY);
        public ContainerMachine(BlockPos pos,BlockState state) {super(CONTAINER.get(),pos,state);}
        @Override public void load(CompoundTag data) {super.load(data);items.clear();ContainerHelper.loadAllItems(data,items);}
        @Override protected void saveAdditional(CompoundTag data) {super.saveAdditional(data);ContainerHelper.saveAllItems(data,items);}
        @Override public int getContainerSize() {return items.size();}
        @Override public boolean isEmpty() {return items.stream().allMatch(ItemStack::isEmpty);}
        @Override public ItemStack getItem(int slot) {return items.get(slot);}
        @Override public ItemStack removeItem(int slot,int count) {var item=ContainerHelper.removeItem(items,slot,count);setChanged();return item;}
        @Override public ItemStack removeItemNoUpdate(int slot) {return ContainerHelper.takeItem(items,slot);}
        @Override public void setItem(int slot,ItemStack stack) {items.set(slot,stack);setChanged();}
        @Override public boolean stillValid(Player player) {return true;}
        @Override public void clearContent() {items.clear();setChanged();}
    }
    public static final class HandlerMachine extends Machine {
        public final ItemStackHandler items=new ItemStackHandler(3) {
            @Override protected void onContentsChanged(int slot) {HandlerMachine.this.setChanged();}
        };
        private final LazyOptional<IItemHandler> optional=LazyOptional.of(()->items);
        public HandlerMachine(BlockPos pos,BlockState state) {super(HANDLER.get(),pos,state);}
        public <T> LazyOptional<T> getCapability(Capability<T> capability,Direction side) {
            return capability==ForgeCapabilities.ITEM_HANDLER?optional.cast():LazyOptional.empty();
        }
        @Override public void load(CompoundTag data) {super.load(data);items.deserializeNBT(data.getCompound("MachineStorage"));}
        @Override protected void saveAdditional(CompoundTag data) {super.saveAdditional(data);data.put("MachineStorage",items.serializeNBT());}
        @Override public void setRemoved() {optional.invalidate();super.setRemoved();}
    }
    public static final class PrivateMachine extends Machine {
        public CompoundTag privateVault=new CompoundTag();
        public PrivateMachine(BlockPos pos,BlockState state) {super(PRIVATE.get(),pos,state);}
        @Override public void load(CompoundTag data) {super.load(data);privateVault=data.getCompound("PrivateVault").copy();}
        @Override protected void saveAdditional(CompoundTag data) {super.saveAdditional(data);data.put("PrivateVault",privateVault.copy());}
    }
    public static final class FixtureEntity extends Entity {
        public CompoundTag payload=new CompoundTag();
        public int persistedTicks,joins;
        public FixtureEntity(EntityType<? extends FixtureEntity> type,Level level) {super(type,level);setNoGravity(true);}
        @Override protected void defineSynchedData() {}
        @Override public void tick() {super.tick();persistedTicks++;}
        @Override protected void readAdditionalSaveData(CompoundTag data) {
            payload=data.getCompound("OpaqueEntityState").copy();persistedTicks=data.getInt("FixtureTicks");
        }
        @Override protected void addAdditionalSaveData(CompoundTag data) {
            data.put("OpaqueEntityState",payload.copy());data.putInt("FixtureTicks",persistedTicks);
        }
    }
    public static final class CapabilityState implements ICapabilitySerializable<CompoundTag>,IEnergyStorage {
        public CompoundTag data=new CompoundTag();
        private final LazyOptional<IEnergyStorage> optional=LazyOptional.of(()->this);
        @Override public <T> LazyOptional<T> getCapability(Capability<T> cap,Direction side) {
            return cap==ForgeCapabilities.ENERGY?optional.cast():LazyOptional.empty();
        }
        @Override public CompoundTag serializeNBT() {return data.copy();}
        @Override public void deserializeNBT(CompoundTag tag) {data=tag.copy();}
        @Override public int receiveEnergy(int amount,boolean simulate) {return 0;}
        @Override public int extractEnergy(int amount,boolean simulate) {return 0;}
        @Override public int getEnergyStored() {return data.getInt("Energy");}
        @Override public int getMaxEnergyStored() {return 1000000;}
        @Override public boolean canExtract() {return false;}
        @Override public boolean canReceive() {return false;}
    }
}
