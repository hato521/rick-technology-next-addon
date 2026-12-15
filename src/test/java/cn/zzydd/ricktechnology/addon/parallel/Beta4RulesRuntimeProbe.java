package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypointStore;
import cn.zzydd.ricktechnology.addon.parallel.theme.ParallelRuinSpawners;
import cn.zzydd.ricktechnology.addon.parallel.theme.ParallelThemeScan;
import cn.zzydd.ricktechnology.addon.server.PortalLedger;
import cn.zzydd.ricktechnology.addon.server.ServerRuntime;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.entity.TrappedChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Disposable real Forge fixture. Native entity NBT/events, emergency packet and chest power. */
public final class Beta4RulesRuntimeProbe {
    public static CompletableFuture<Void> run(MinecraftServer server){
        try {
            pin(server);
            guards(server.overworld());
            nativeSpawner(server.overworld());
            return trap(server);
        } catch(Throwable failure){return CompletableFuture.failedFuture(failure);}
    }
    private static void pin(MinecraftServer server){
        var player=new ProbePlayer(server.overworld());
        var gun=new ItemStack(ModItems.RICK_PORTAL_GUN.get());player.setItemInHand(InteractionHand.MAIN_HAND,gun);
        player.containerMenu=new PortalGunMenu(1,player.getInventory(),InteractionHand.MAIN_HAND,
            PlayerPortalTarget.target(player,player.level().dimension().location()),1);
        var dimension=WorldMountAdapter.key(UUID.randomUUID()).location();
        require(PortalWaypointStore.create(player,"parallel",0,100,0,dimension,false,0),"Native parallel coordinate saving stays allowed");
        var point=PortalWaypointStore.get(player).get(0);
        var ledger=PortalLedger.get(server);UUID previous=UUID.randomUUID();ledger.pin(player.getUUID(),previous);
        ServerRuntime.get(server).emergency.pin(player,point.id());
        require(previous.equals(ledger.pin(player.getUUID())),"Rejected parallel pin preserves previous emergency selection");
        require(player.notices.equals(List.of("parallel_point")),"Rejected pin emits red-notice reason once");
        require(PortalWaypointStore.get(player).size()==1,"Rejected pin preserves ordinary saved coordinates");
        require(PortalWaypointStore.create(player,"native",0,100,0,server.overworld().dimension().location(),false,0),"Native coordinate save");
        var nativePoint=PortalWaypointStore.get(player).get(0);
        ServerRuntime.get(server).emergency.pin(player,nativePoint.id());
        require(nativePoint.id().equals(ledger.pin(player.getUUID())),"Native emergency pin works");
        require(PortalWaypointStore.update(player,nativePoint.id(),"edited parallel",0,100,0,dimension,false,0),"Native coordinate editing accepts parallel world");
        var priorGun=gun.copy();int notices=player.notices.size();
        ServerRuntime.get(server).emergency.fire(player,null);
        require(ItemStack.matches(priorGun,gun)&&player.notices.size()==notices+1
            &&player.notices.get(notices).equals("parallel_point"),"Editing a pinned point into parallel world rejects fire before resources or target changes");
        ServerRuntime.get(server).emergency.pin(player,nativePoint.id());
        require(ledger.pin(player.getUUID())==null,"Native pin toggles off");
        // Old saved parallel pins may be removed; existing coordinates are never erased.
        ledger.pin(player.getUUID(),point.id());ServerRuntime.get(server).emergency.pin(player,point.id());
        require(ledger.pin(player.getUUID())==null,"Old parallel emergency pin can be removed");
        System.out.println("BETA4_EMERGENCY_PIN_PASS");
    }
    private static void guards(ServerLevel level){
        var pos=new BlockPos(40,220,40);var chunk=level.getChunkAt(pos);
        var scan=new ParallelThemeScan(chunk,UniverseCatalog.Theme.WAR);
        var types=new HashSet<String>();
        for(int seed=0;seed<48;seed++){
            var biomeKey=seed<16?net.minecraft.world.level.biome.Biomes.PLAINS:seed<32?net.minecraft.world.level.biome.Biomes.DESERT:net.minecraft.world.level.biome.Biomes.SWAMP;
            var biome=level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.BIOME).getHolderOrThrow(biomeKey);
            chunk.fillBiomesFromNoise((x,y,z,sampler)->biome,null);
            var spawner=ParallelRuinSpawners.create(scan,pos,seed);
            var saved=spawner.saveWithFullMetadata();
            var restored=new SpawnerBlockEntity(pos,Blocks.SPAWNER.defaultBlockState());restored.load(saved);
            var data=restored.saveWithFullMetadata().getCompound("SpawnData").getCompound("entity");
            types.add(data.getString("id"));
            var mob=(Mob)EntityType.loadEntityRecursive(data,level,e->e);
            require(mob!=null,"Native spawn entity loads");
            mob.moveTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
            float baseHealth=mob.getMaxHealth();var attack=mob.getAttribute(Attributes.ATTACK_DAMAGE);
            double baseAttack=attack==null?0:attack.getValue();
            require(level.addFreshEntity(mob),"Native entity join succeeds");
            require(mob.getMaxHealth()==baseHealth*3&&mob.getHealth()==baseHealth*3,"Guard receives exactly triple native health");
            if(attack!=null)require(Math.abs(attack.getValue()-baseAttack*1.5)<1e-9,"Guard receives 1.5 native attack");
            if(mob instanceof Creeper){
                var hit=new LivingHurtEvent(mob,level.damageSources().explosion(mob,mob),10);
                MinecraftForge.EVENT_BUS.post(hit);require(hit.getAmount()==15,"Marked creeper explosion damage is multiplied once");
            }
            mob.setHealth(2);var entitySave=new CompoundTag();mob.save(entitySave);mob.discard();
            var reload=(Mob)EntityType.loadEntityRecursive(entitySave,level,e->e);require(level.addFreshEntity(reload),"Guard reload joins");
            require(reload.getMaxHealth()==baseHealth*3&&reload.getHealth()==2,"Reload neither multiplies again nor heals");reload.discard();
        }
        require(types.containsAll(Set.of("minecraft:zombie","minecraft:spider","minecraft:creeper","minecraft:husk","minecraft:slime")),"Base guard pool and biome-specific husk/slime are reachable");
        System.out.println("BETA4_RUIN_GUARDS_PASS "+types);
    }
    private static void nativeSpawner(ServerLevel level){
        var pos=new BlockPos(40,220,40);var chunk=level.getChunkAt(pos);
        for(int dx=-5;dx<=5;dx++)for(int dz=-5;dz<=5;dz++)for(int dy=-1;dy<=4;dy++)
            level.setBlockAndUpdate(pos.offset(dx,dy,dz),dy==-1?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos,Blocks.SPAWNER.defaultBlockState());
        var scan=new ParallelThemeScan(chunk,UniverseCatalog.Theme.WAR);
        var spawner=ParallelRuinSpawners.create(scan,pos,617);
        chunk.setBlockEntity(spawner);spawner.setLevel(level);
        var player=new ProbePlayer(level);player.moveTo(42,220,42,0,0);level.addNewPlayer(player);
        var joined=new ArrayList<Mob>();
        Consumer<net.minecraftforge.event.entity.EntityJoinLevelEvent> observer=event->{
            if(event.getLevel()==level&&event.getEntity() instanceof Mob mob
                &&((net.minecraftforge.common.extensions.IForgeEntity)mob).getPersistentData().getBoolean("rtaddonRuinGuard"))joined.add(mob);
        };
        MinecraftForge.EVENT_BUS.addListener(observer);
        try{
            var data=spawner.saveWithFullMetadata();data.putShort("Delay",(short)0);spawner.load(data);
            for(int tries=0;tries<100&&joined.isEmpty();tries++)spawner.getSpawner().serverTick(level,pos);
            require(!joined.isEmpty(),"Real native BaseSpawner tick produces the marked guard");
            for(var mob:joined)require(mob.getMaxHealth()==mob.getAttribute(Attributes.MAX_HEALTH).getBaseValue()*3,
                "Native spawner output has triple health after actual insertion");
            System.out.println("BETA4_NATIVE_SPAWNER_TICK_PASS spawned="+joined.size());
        }finally{
            MinecraftForge.EVENT_BUS.unregister(observer);for(var mob:joined)mob.discard();player.discard();
            level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
        }
    }
    private static CompletableFuture<Void> trap(MinecraftServer server){
        var level=server.overworld();var pos=new BlockPos(56,240,56);level.getChunkAt(pos);
        for(int dx=-4;dx<=4;dx++)for(int dz=-4;dz<=4;dz++)for(int dy=-2;dy<=3;dy++)level.setBlockAndUpdate(pos.offset(dx,dy,dz),Blocks.AIR.defaultBlockState());
        for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++)level.setBlockAndUpdate(pos.offset(dx,-1,dz),Blocks.TNT.defaultBlockState());
        level.setBlockAndUpdate(pos,Blocks.TRAPPED_CHEST.defaultBlockState());
        var chest=(TrappedChestBlockEntity)level.getBlockEntity(pos);var player=new ProbePlayer(level);
        player.moveTo(pos.getX(),pos.getY(),pos.getZ(),0,0);chest.startOpen(player);
        var bounds=new AABB(pos).inflate(8);
        var primed=level.getEntitiesOfClass(PrimedTnt.class,bounds);
        require(!primed.isEmpty(),"Opening native trapped chest primes TNT underneath");
        for(var tnt:primed)tnt.setFuse(1);
        var done=new CompletableFuture<Void>();
        Consumer<TickEvent.ServerTickEvent> listener=new Consumer<>(){
            int ticks;
            @Override public void accept(TickEvent.ServerTickEvent event){
                if(event.getServer()!=server||event.phase!=TickEvent.Phase.END)return;
                if(++ticks<100)return;
                try{
                    for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++)
                        require(!level.getBlockState(pos.offset(dx,-1,dz)).is(Blocks.TNT),"All nine TNT blocks joined native chain explosion");
                    require(level.getEntitiesOfClass(PrimedTnt.class,bounds).isEmpty(),"TNT chain completed");
                    System.out.println("BETA4_TRAPPED_CHEST_TNT_PASS");done.complete(null);
                }catch(Throwable failure){done.completeExceptionally(failure);}
                finally{MinecraftForge.EVENT_BUS.unregister(this);}
            }
        };
        MinecraftForge.EVENT_BUS.addListener(listener);return done;
    }
    private static final class ProbePlayer extends FakePlayer {
        final List<String> notices=new ArrayList<>();
        ProbePlayer(ServerLevel level){
            super(level,new GameProfile(UUID.randomUUID(),"Beta4Rules"));
            // Forge PacketDistributor writes to Connection directly, bypassing the game listener.
            var transport=new Connection(PacketFlow.SERVERBOUND){
                @Override public void send(Packet<?> packet){
                    if(packet instanceof ClientboundCustomPayloadPacket payload&&payload.getIdentifier().toString().equals("rick_technology_addon:entity_target")){
                        var data=new net.minecraft.network.FriendlyByteBuf(payload.getData().duplicate());
                        if(data.readVarInt()==12)notices.add(data.readUtf(48));
                    }
                }
                @Override public void send(Packet<?> packet,PacketSendListener listener){send(packet);}
            };
            connection=new ServerGamePacketListenerImpl(level.getServer(),transport,this){
                @Override public void send(Packet<?> packet){transport.send(packet);}
                @Override public void send(Packet<?> packet,PacketSendListener listener){transport.send(packet);}
            };
        }
    }
    private static void require(boolean condition,String text){if(!condition)throw new AssertionError(text);}
}
