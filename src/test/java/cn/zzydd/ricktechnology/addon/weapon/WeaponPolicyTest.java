package cn.zzydd.ricktechnology.addon.weapon;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.ricktechnology.addon.core.Availability;
import cn.zzydd.ricktechnology.addon.phase.VoidAccess;
import cn.zzydd.ricktechnology.addon.server.Binding;
import cn.zzydd.ricktechnology.addon.server.BindingStore;
import cn.zzydd.ricktechnology.addon.server.ServerRuntime;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradeKind;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.dedicated.DedicatedPlayerList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import java.util.IdentityHashMap;
import java.util.UUID;

/** Real public target policy with isolated ownership/world fields; no running server is implied. */
final class WeaponPolicyTest {
    private static final class World extends ServerLevel {
        MinecraftServer server;
        net.minecraft.core.RegistryAccess registries;
        private World(){super(null,null,null,null,null,null,null,false,0,null,false,null);}
        @Override public MinecraftServer getServer(){return server;}
        @Override public net.minecraft.core.RegistryAccess registryAccess(){return registries;}
    }
    private static final class Server extends DedicatedServer {
        boolean pvp;Roster roster;
        private Server(){super(null,null,null,null,null,null,null,null);}
        @Override public boolean isPvpAllowed(){return pvp;}
        @Override public DedicatedPlayerList getPlayerList(){return roster;}
    }
    private static final class Roster extends DedicatedPlayerList {
        Human owner;
        private Roster(){super(null,null,null);}
        @Override public ServerPlayer getPlayer(UUID id){return owner!=null&&owner.getUUID().equals(id)?owner:null;}
    }
    private static final class Human extends WeaponDamageRuntimeTest.Human {
        UUID id;World world;Inventory inventory;boolean friendlyFire;
        boolean captureHit,zeroDamage,rejectHit;int hitCount;float hitAmount;net.minecraft.world.damagesource.DamageSource hitSource;
        private Human(){super();}
        @Override public UUID getUUID(){return id;}
        @Override public net.minecraft.world.entity.EntityType<?> getType(){return net.minecraft.world.entity.EntityType.PLAYER;}
        @Override public Level level(){return world;}
        @Override public ServerLevel serverLevel(){return world;}
        @Override public boolean isSpectator(){return false;}
        @Override public boolean canHarmPlayer(Player other){return friendlyFire;}
        @Override public Inventory getInventory(){return inventory;}
        @Override public double getAttributeValue(net.minecraft.world.entity.ai.attributes.Attribute attribute){return attribute==net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH?100:0;}
        @Override public boolean hurt(net.minecraft.world.damagesource.DamageSource source,float amount){
            if(!captureHit)return super.hurt(source,amount);
            assert WeaponDamage.suppressKnockback(this,source)&&!WeaponDamage.bypassAbsorption(this,source):"Ordinary laser retains absorption";
            hitCount++;hitAmount=amount;hitSource=source;
            if(rejectHit)return false;
            if(!zeroDamage)damage(source,amount);
            return true;
        }
    }
    private static final class Creature extends net.minecraft.world.entity.decoration.ArmorStand implements net.minecraftforge.common.extensions.IForgeEntity {
        UUID id;World world;CompoundTag data;
        private Creature(){super(null,0,0,0);}
        @Override public UUID getUUID(){return id;}
        @Override public Level level(){return world;}
        @Override public float getHealth(){return 100;}
        @Override public Iterable<ItemStack> getAllSlots(){return java.util.List.of();}
        @Override public CompoundTag getPersistentData(){return data;}
        @Override public <T> net.minecraftforge.common.util.LazyOptional<T> getCapability(net.minecraftforge.common.capabilities.Capability<T> capability,net.minecraft.core.Direction direction){throw new AssertionError();}
        // Compile-only Forge APIs: target policy must never invoke these world/fluid hooks.
        @Override public boolean canUpdate(){throw new AssertionError();}
        @Override public void canUpdate(boolean value){throw new AssertionError();}
        @Override public java.util.Collection<net.minecraft.world.entity.item.ItemEntity> captureDrops(){throw new AssertionError();}
        @Override public java.util.Collection<net.minecraft.world.entity.item.ItemEntity> captureDrops(java.util.Collection<net.minecraft.world.entity.item.ItemEntity> drops){throw new AssertionError();}
        @Override public boolean canTrample(net.minecraft.world.level.block.state.BlockState state,net.minecraft.core.BlockPos pos,float fall){throw new AssertionError();}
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
    static void verify(sun.misc.Unsafe unsafe)throws Exception{
        Server server=(Server)unsafe.allocateInstance(Server.class);server.pvp=true;
        World world=(World)unsafe.allocateInstance(World.class);world.server=server;
        Human owner=human(unsafe,world,1),target=human(unsafe,world,2);
        Roster roster=(Roster)unsafe.allocateInstance(Roster.class);roster.owner=owner;server.roster=roster;
        ServerRuntime runtime=ServerRuntime.get(server);
        BindingStore store=new BindingStore();var storeField=ServerRuntime.class.getDeclaredField("bindingStore");storeField.setAccessible(true);storeField.set(runtime,store);
        assert WeaponDamage.canHit(owner,target,false)&&!WeaponDamage.canHit(owner,owner,false);
        ((VoidAccess)(Object)target).rtaddon$voidMode((byte)1);
        assert !WeaponDamage.canHit(owner,target,false):"World bullet passes straight through void target";
        assert WeaponDamage.canHit(owner,target,true):"Void bullet hits void player";
        ((VoidAccess)(Object)target).rtaddon$voidMode((byte)0);
        assert !WeaponDamage.canHit(owner,target,true):"Void bullet passes through world entity";
        server.pvp=false;assert !WeaponDamage.canHit(owner,target,false);server.pvp=true;
        owner.friendlyFire=false;assert !WeaponDamage.canHit(owner,target,false);owner.friendlyFire=true;
        roster.owner=null;
        assert !WeaponDamage.canHit(world,owner.id,target,false):"Offline shooter cannot bypass player team-friendly-fire checks";
        Creature creature=(Creature)unsafe.allocateInstance(Creature.class);creature.id=new UUID(0,3);creature.world=world;creature.data=new CompoundTag();
        assert WeaponDamage.canHit(world,owner.id,creature,false):"Offline shooter's in-flight bullet still hits ordinary creatures";
        roster.owner=owner;assert WeaponDamage.canHit(owner,target,false):"Online shooter retains normal player targeting";
        store.put(owner.id,new Binding(target.id,target.id,"manual",true,"minecraft:overworld",0,0,true,Availability.LIVE));
        assert !WeaponDamage.canHit(owner,target,false):"Manual bound player remains protected even with friendly fire enabled";
        store.remove(owner.id,target.id);
        var registry=(MappedRegistry<Item>)BuiltInRegistries.ITEM;
        var frozen=MappedRegistry.class.getDeclaredField("frozen");frozen.setAccessible(true);
        var holders=MappedRegistry.class.getDeclaredField("unregisteredIntrusiveHolders");holders.setAccessible(true);
        frozen.setBoolean(registry,false);holders.set(registry,new IdentityHashMap<>());
        Item gun;
        try{gun=Registry.register(registry,new ResourceLocation("rtaddon_test:damage_gun"),new PortalGunItem(PortalGunTier.RICK,new Item.Properties()));}
        finally{registry.freeze();}
        ItemStack protectedGun=new ItemStack(gun);CompoundTag row=new CompoundTag();row.putString("id",UpgradeKind.ANTI_CRUSH.id());row.putByte("Count",(byte)1);row.putByte("Slot",(byte)0);
        ListTag modules=new ListTag();modules.add(row);protectedGun.getOrCreateTagElement(ModuleStore.KEY).put("Items",modules);
        target.inventory.setItem(0,protectedGun);
        assert WeaponDamage.canHit(owner,target,false):"Anti-crush protects the opening gun's ordinary doors, not its carrier in combat";
        target.inventory.setItem(0,ItemStack.EMPTY);assert WeaponDamage.canHit(owner,target,false);
        verifyRemoteLaser(unsafe,server,world,owner,target,store);
        ServerRuntime.stop(server);
        System.out.println("PASS weapon target policy, phase, PvP, teams, offline shooter, explicit binding and no immunity from carrying anti-crush");
    }
    private static void verifyRemoteLaser(sun.misc.Unsafe unsafe,Server server,World origin,Human owner,Human target,BindingStore store)throws Exception{
        World remote=(World)unsafe.allocateInstance(World.class);remote.server=server;
        var damage=new MappedRegistry<net.minecraft.world.damagesource.DamageType>(net.minecraft.core.registries.Registries.DAMAGE_TYPE,com.mojang.serialization.Lifecycle.stable());
        Registry.register(damage,cn.zzydd.mcmod.rick_technology.portal.ModDamageTypes.PORTAL_SEVERANCE,new net.minecraft.world.damagesource.DamageType("portal_severance",0));
        damage.freeze();remote.registries=new net.minecraft.core.RegistryAccess.ImmutableRegistryAccess(java.util.List.of(damage));
        target.world=remote;target.captureHit=true;
        try{
            assert !WeaponDamage.laserHit(owner,target,false,.01,0):"Original-world call cannot reach a remote target";
            assert WeaponDamage.laserHit(owner,remote,target,false,.01,0):"Portal path must damage in the destination world";
            assert target.hitCount==1&&target.hitAmount==1&&target.hitSource.getEntity()==owner:"Destination hit retains original shooter and damage formula";
            assert !WeaponDamage.suppressKnockback(target,target.hitSource):"Remote hit cleans up laser scope";
            server.pvp=false;assert !WeaponDamage.laserHit(owner,remote,target,false,.01,0);server.pvp=true;
            owner.friendlyFire=false;assert !WeaponDamage.laserHit(owner,remote,target,false,.01,0);owner.friendlyFire=true;
            store.put(owner.id,new Binding(target.id,target.id,"remote",true,"minecraft:the_nether",0,0,true,Availability.LIVE));
            assert !WeaponDamage.laserHit(owner,remote,target,false,.01,0);store.remove(owner.id,target.id);
            ((VoidAccess)(Object)target).rtaddon$voidMode((byte)1);
            assert !WeaponDamage.laserHit(owner,remote,target,false,.01,0);
            ((VoidAccess)(Object)target).rtaddon$voidMode((byte)0);
            World foreign=(World)unsafe.allocateInstance(World.class);foreign.server=(Server)unsafe.allocateInstance(Server.class);
            assert !WeaponDamage.laserHit(owner,foreign,target,false,.01,0):"A path cannot cross server instances";
            assert target.hitCount==1:"Protected remote targets never reach the damage edge";
            target.health=100;target.absorption=0;target.zeroDamage=true;target.invulnerableTime=17;
            assert !WeaponDamage.laserHit(owner,remote,target,false,.0025,0):"Native accepted zero damage is not an effective laser hit";
            assert target.hitAmount==.25F&&target.health==100&&target.absorption==0&&target.invulnerableTime==17:
                "Quarter-point damage stays fractional and a zero result never executes or alters health";
            assert !WeaponDamage.suppressKnockback(target,target.hitSource):"Zero damage clears the scoped context";
            target.zeroDamage=false;target.rejectHit=true;
            assert !WeaponDamage.laserHit(owner,remote,target,false,.0025,0)&&target.health==100:
                "Native hurt=false cannot increment pressure or trigger another damage attempt";
            target.rejectHit=false;target.absorption=1;
            assert WeaponDamage.laserHit(owner,remote,target,false,.0025,0)&&target.health==100&&target.absorption==.75F:
                "Actual absorption loss is an effective hit even before health falls";
            target.absorption=0;
            assert WeaponDamage.laserHit(owner,remote,target,false,.0025,0)&&target.health==99.75F:
                "Actual quarter-point health damage is neither rounded to zero nor raised to one";

        }finally{target.world=origin;target.captureHit=false;}
        System.out.println("PASS portal laser damage routing: destination registry/world with original shooter, unchanged amount and scoped no-knockback, server PvP/team/manual binding/phase protections and foreign-server refusal; hurt edge recorded separately from native damage regression");
    }
    private static Human human(sun.misc.Unsafe unsafe,World world,long id)throws Exception{
        Human p=(Human)unsafe.allocateInstance(Human.class);p.id=new UUID(0,id);p.world=world;p.inventory=new Inventory(p);p.friendlyFire=true;p.setHealth(100);return p;
    }
}
