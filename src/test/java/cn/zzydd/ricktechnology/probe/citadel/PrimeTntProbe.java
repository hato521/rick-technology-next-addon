package cn.zzydd.ricktechnology.probe.citadel;

import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypointStore;
import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.registry.ModSoundEvents;
import cn.zzydd.ricktechnology.addon.citadel.resident.ResidentDoor;
import net.minecraftforge.event.PlayLevelSoundEvent;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.api.HuntInvitation;
import cn.zzydd.ricktechnology.addon.prime.PrimeRetaliation;
import cn.zzydd.ricktechnology.addon.server.PortalLedger;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.vehicle.MinecartTNT;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class PrimeTntProbe {
    private final List<PrimedTnt> drops = new ArrayList<>();
    private boolean cancelDrop, cancelBlast;
    private ResidentDoor dropDoor;
    private long closedAt = -1;

    @SubscribeEvent public void sound(PlayLevelSoundEvent.AtPosition e) {
        if (dropDoor != null && e.getSound() != null && e.getSound().value() == ModSoundEvents.PORTAL_CLOSE.get()
                && e.getPosition().distanceToSqr(dropDoor.position()) < 2) closedAt = e.getLevel().getGameTime();
    }

    @SubscribeEvent public void spawn(EntityJoinLevelEvent e) {
        if (e.getEntity() instanceof ResidentDoor door && door.getXRot() != 0) {
            dropDoor = door;
            closedAt = -1;
        }
        if (e.getEntity() instanceof PrimedTnt tnt) {
            drops.add(tnt);
            if (cancelDrop) e.setCanceled(true);
        }
    }
    @SubscribeEvent public void blast(ExplosionEvent.Start e) {
        if (cancelBlast) e.setCanceled(true);
    }

    public static void run(MinecraftServer server) {
        PrimeTntProbe probe = new PrimeTntProbe();
        MinecraftForge.EVENT_BUS.register(probe);
        try {
            ServerLevel level = server.overworld();
            BlockPos base = level.getSharedSpawnPos().atY(229);
            for (int x = -2; x <= 2; x++)
                for (int z = -2; z <= 2; z++) level.getChunk((base.getX() >> 4)+x, (base.getZ() >> 4)+z);
            if (Boolean.getBoolean("prime.tntTimingOnly")) {
                probe.timing(level, base);
                return;
            }
            probe.delays(level, base);
            probe.huntIncidents(level, base.offset(4,0,-8));
            probe.damage(level, base.offset(0, 9, 0));
        } finally {
            MinecraftForge.EVENT_BUS.unregister(probe);
        }
    }

    private void huntIncidents(ServerLevel level, BlockPos base) {
        int before=drops.size();
        Player p=new Player(level,base,UUID.randomUUID());
        UUID first=UUID.randomUUID(), second=UUID.randomUUID();
        PrimeRetaliation.start(p);
        require(!HuntInvitation.retaliate(p,first)&&!HuntInvitation.retaliate(p,second),"both hunt nodes wait behind original");
        ticks(p,100);
        finishOpening(p);
        drops.get(before).discard();
        require(HuntInvitation.retaliate(p,first)&&HuntInvitation.retaliate(p,first)
            &&!HuntInvitation.retaliate(p,second),"repeat receipt and independent next node");
        cancelDrop=true;
        finishOpening(p);
        cancelDrop=false;
        require(level.getEntity(drops.get(before+1).getUUID())==null&&!HuntInvitation.retaliate(p,second),
            "protected veto preserves the hunt incident as due");
        ticks(p,600);
        finishOpening(p);
        drops.get(before+2).discard();
        require(HuntInvitation.retaliate(p,second),"second hunt node admitted after the first");
        finishOpening(p);
        drops.get(before+3).discard();
        require(HuntInvitation.retaliate(p,first)&&HuntInvitation.retaliate(p,second),"old receipts don't requeue");
        ticks(p,100);
        require(drops.size()==before+4,"exactly original plus two authorized hunt drops and one protection veto");
        System.out.println("HUNT_TNT_INCIDENT_PASS occupied queue, protection veto, retry, two independent UUID receipts");
    }

    private void timing(ServerLevel level, BlockPos base) {
        Player p = new Player(level,base,UUID.randomUUID());
        PrimeRetaliation.start(p);
        ticks(p,99);
        require(dropDoor==null && drops.isEmpty(),"door before due time");
        ticks(p,1);
        require(dropDoor!=null && drops.isEmpty(),"gate must appear first");
        var origin=dropDoor.position();
        finishOpening(p);
        require(drops.size()==1 && drops.get(0).getFuse()==40 && drops.get(0).position().equals(origin),
            "one lit TNT must start at the gate");
        ticks(p,120);
        require(drops.size()==1, "repeat drop");
        drops.get(0).discard();
        System.out.println("PRIME_DROP_TIMING_PASS nativeOpening="+ServerConfig.portalOpenTicks()+" additionalTicks=4 fuse=40 closeAtDrop=true");
    }

    private void finishOpening(ServerPlayer player) {
        require(dropDoor != null && !dropDoor.isRemoved(), "missing open drop gate");
        ServerLevel level = player.serverLevel();
        var clock = player.server.getWorldData().overworldData();
        int before = drops.size();
        long start = level.getGameTime();
        int animation = ServerConfig.portalOpenTicks();
        for (int tick=1; tick<=animation+4; tick++) {
            clock.setGameTime(start+tick);
            level.tickNonPassenger(dropDoor);
            ticks(player,1);
            if (tick<animation+4) require(drops.size()==before && closedAt<start, "TNT/close too early at "+tick);
            if (tick==animation) require(dropDoor.opened(), "native gate opening duration");
        }
        require(drops.size()==before+1 && closedAt==start+animation+4, "release and close must share the due tick");
    }

    private void delays(ServerLevel level, BlockPos base) {
        Player p = new Player(level, base, UUID.randomUUID());
        level.setBlockAndUpdate(base.below(), Blocks.BEDROCK.defaultBlockState());
        p.setOnGround(false);
        PrimeRetaliation.start(p);
        ticks(p, 101);
        require(drops.isEmpty(), "air consumed a drop");
        level.setBlockAndUpdate(base, Blocks.WATER.defaultBlockState());
        p.move(MoverType.SELF, new Vec3(0,-.1,0));
        p.refreshFluid();
        require(p.onGround() && p.isInWater(), "actual water on solid ground");
        ticks(p, 120);
        require(drops.isEmpty(), "water consumed a drop");
        level.removeBlock(base,false);
        Player respawn = new Player(level, base, p.getUUID());
        ticks(respawn, 1);
        finishOpening(respawn);
        require(drops.size()==1 && drops.get(0).getFuse()==40, "dry respawn did not resume the one due drop");
        require(drops.get(0).position().distanceTo(respawn.position().add(0,3,2))<.001, "front offset");
        drops.get(0).discard();
        ticks(respawn, 2000);
        require(drops.size()==1, "duplicate after respawn");

        BlockPos front = base.offset(0,3,2);
        for (int x=-2; x<=2; x++) level.setBlockAndUpdate(front.offset(x,0,0), Blocks.BEDROCK.defaultBlockState());
        BlockPos head = base.above(2);
        Player headCase = new Player(level, base, UUID.randomUUID());
        PrimeRetaliation.start(headCase);
        ticks(headCase, 1899);
        require(drops.size()==1, "before third attempt");
        ticks(headCase, 1);
        finishOpening(headCase);
        require(drops.size()==2 && drops.get(1).blockPosition().equals(head), "head fallback at tick 1900");
        drops.get(1).discard();

        level.setBlockAndUpdate(head, Blocks.BEDROCK.defaultBlockState());
        Player pinned = new Player(level, base, UUID.randomUUID());
        BlockPos pin = base.offset(7, 0, 6);
        require(PortalWaypointStore.create(pinned,"test",pin.getX(),pin.getY(),pin.getZ(),level.dimension().location(),false,0), "create pin");
        PortalLedger.get(pinned.server).pin(pinned.getUUID(), PortalWaypointStore.get(pinned).get(0).id());
        PrimeRetaliation.start(pinned);
        ticks(pinned, 1900);
        finishOpening(pinned);
        require(drops.size()==3 && drops.get(2).blockPosition().equals(pin), "loaded emergency pin");
        drops.get(2).discard();

        Player unloaded = new Player(level, base, UUID.randomUUID());
        BlockPos remote = base.offset(160000,0,160000);
        require(PortalWaypointStore.create(unloaded,"cold",remote.getX(),remote.getY(),remote.getZ(),level.dimension().location(),false,0),"cold waypoint");
        PortalLedger.get(unloaded.server).pin(unloaded.getUUID(), PortalWaypointStore.get(unloaded).get(0).id());
        PrimeRetaliation.start(unloaded);
        ticks(unloaded,1900);
        require(drops.size()==3 && level.getChunkSource().getChunkNow(remote.getX()>>4,remote.getZ()>>4)==null,"unloaded pin forced a chunk or dropped");
        Player missing = new Player(level,base,UUID.randomUUID());
        PrimeRetaliation.start(missing);
        ticks(missing,1900);
        require(drops.size()==3, "missing pin");
        for (int x=-2; x<=2; x++) level.removeBlock(front.offset(x,0,0),false);
        level.removeBlock(head,false);
        ticks(missing,2400);
        require(drops.size()==3, "stationary search repeated");
        missing.setPos(missing.getX()+16,missing.getY(),missing.getZ());
        ticks(missing,1);
        finishOpening(missing);
        require(drops.size()==4, "pending did not follow new chunk");
        drops.get(3).discard();

        Player canceled = new Player(level,base,UUID.randomUUID());
        PrimeRetaliation.start(canceled);
        cancelDrop = true;
        ticks(canceled,100);
        finishOpening(canceled);
        cancelDrop = false;
        ticks(canceled,1900);
        require(drops.size()==5 && level.getEntity(drops.get(4).getUUID())==null, "protection veto retried");
        Player second = new Player(level,base,UUID.randomUUID());
        for (int x=-2; x<=2; x++) level.setBlockAndUpdate(front.offset(x,0,0), Blocks.BEDROCK.defaultBlockState());
        PrimeRetaliation.start(second);
        ticks(second,100);
        for (int x=-2; x<=2; x++) level.removeBlock(front.offset(x,0,0),false);
        ticks(second,599);
        require(drops.size()==5, "early second attempt");
        ticks(second,1);
        finishOpening(second);
        require(drops.size()==6, "second attempt at 35 s");
        drops.get(5).discard();
    }

    private void damage(ServerLevel level, BlockPos base) {
        boolean terrain = AddonConfig.settings().primeTntDamagesTerrain();
        Player victim = new Player(level,base,UUID.randomUUID());
        level.addNewPlayer(victim);
        victim.setHealth(4);
        ObfuscationReflectionHelper.setPrivateValue(ServerPlayer.class,victim,0,"f_8921_");
        Player witness = new Player(level,base.east(),UUID.randomUUID());
        level.addNewPlayer(witness);
        witness.setHealth(1);
        ObfuscationReflectionHelper.setPrivateValue(ServerPlayer.class,witness,0,"f_8921_");
        var pig = EntityType.PIG.create(level);
        pig.moveTo(victim.getX()+.2,victim.getY(),victim.getZ()+.4);
        pig.setNoAi(true);
        pig.setHealth(2);
        level.addFreshEntity(pig);

        BlockPos site = base.south();
        BlockPos left = site.east(), right = left.east(), barrel = site.west(), other = site.south(), chain = site.north().west();
        level.setBlock(left,Blocks.CHEST.defaultBlockState().setValue(ChestBlock.TYPE,ChestType.LEFT),2);
        level.setBlock(right,Blocks.CHEST.defaultBlockState().setValue(ChestBlock.TYPE,ChestType.RIGHT),2);
        require(level.getBlockState(left).getValue(ChestBlock.TYPE)==ChestType.LEFT
            && level.getBlockState(right).getValue(ChestBlock.TYPE)==ChestType.RIGHT, "double chest fixture");
        BlockPos single = site.north().east();
        level.setBlock(single,Blocks.CHEST.defaultBlockState(),2);
        level.setBlockAndUpdate(barrel,Blocks.BARREL.defaultBlockState());
        level.setBlockAndUpdate(other,Blocks.TRAPPED_CHEST.defaultBlockState());
        level.setBlockAndUpdate(chain,Blocks.TNT.defaultBlockState());
        for (BlockPos at : List.of(left,right,barrel,single))
            ((Container)level.getBlockEntity(at)).setItem(0,new ItemStack(Items.DIAMOND,3));
        var crystal = EntityType.END_CRYSTAL.create(level);
        var cart = EntityType.TNT_MINECART.create(level);
        Vec3 center = Vec3.atBottomCenterOf(site);
        crystal.moveTo(center.x-1,center.y+1,center.z);
        cart.moveTo(center.x+1,center.y+1,center.z);
        level.addFreshEntity(crystal);
        level.addFreshEntity(cart);
        PrimeRetaliation.start(victim);
        ticks(victim,99);
        int before = drops.size();
        ticks(victim,1);
        finishOpening(victim);
        require(drops.size()==before+1,"one at 5 s");
        PrimedTnt tnt = drops.get(before);
        // Exercise actual vanilla fuse expiry at a deterministic position, including Forge explosion and hurt events.
        tnt.moveTo(center);
        tnt.setDeltaMovement(Vec3.ZERO);
        tnt.setNoGravity(true);
        for (int i=0; i<39; i++) tnt.tick();
        require(tnt.isAlive() && tnt.getFuse()==1 && victim.getHealth()==4,"40-tick fuse");
        tnt.tick();
        require(victim.isAlive() && victim.getHealth()==1,"player health "+victim.getHealth());
        require(witness.isAlive() && witness.getHealth()==1,"bystander already at half a heart");
        require(!pig.isAlive(),"mob survived lethal blast");
        require(!crystal.isRemoved() && !cart.isRemoved() && !cart.isPrimed(),"explosive entity chain");
        require(drops.size()==before+1,"block TNT chained");
        for (BlockPos at : List.of(left,right,barrel,single))
            require(level.getBlockEntity(at) instanceof Container box && box.getItem(0).getCount()==3,"container inventory at "+at);
        require(level.getBlockState(other).isAir()==terrain && level.getBlockState(chain).isAir()==terrain,"terrain "+terrain);

        BlockPos check = site.offset(-5,0,-5);
        level.setBlockAndUpdate(check,Blocks.DIRT.defaultBlockState());
        cancelBlast = true;
        level.explode(tnt,check.getX()+.5,check.getY()+.5,check.getZ()+.5,4,net.minecraft.world.level.Level.ExplosionInteraction.TNT);
        cancelBlast = false;
        require(level.getBlockState(check).is(Blocks.DIRT),"protection canceled explosion");
        var normal = new PrimedTnt(level,check.getX(),check.getY(),check.getZ(),null);
        level.setBlockAndUpdate(check,Blocks.TNT.defaultBlockState());
        level.explode(normal,check.getX()+.5,check.getY()+.5,check.getZ()+.5,4,net.minecraft.world.level.Level.ExplosionInteraction.TNT);
        require(drops.size()>before+1,"ordinary TNT chain disabled");
        System.out.println("PRIME_TNT_PASS terrain="+terrain+" playerHealth=1 mobKilled=true fuse=40 schedule=100,700,1900 vetoAndPin=true");
    }

    private static void ticks(ServerPlayer player,int n) {
        var event = new TickEvent.PlayerTickEvent(TickEvent.Phase.END,player);
        for (int i=0;i<n;i++) PrimeRetaliation.tick(event);
    }
    private static void require(boolean v,String msg) {
        if (!v) throw new AssertionError(msg);
    }
    private static final class Player extends ServerPlayer {
        void refreshFluid() { updateInWaterStateAndDoFluidPushing(); }
        Player(ServerLevel level,BlockPos pos,UUID id) {
            super(level.getServer(),level,new GameProfile(id,"TntProbe"));
            setPos(Vec3.atBottomCenterOf(pos));
            setOnGround(true);
            connection = new ServerGamePacketListenerImpl(server,new Connection(PacketFlow.SERVERBOUND),this) {
                @Override public void send(Packet<?> p) {}
                @Override public void send(Packet<?> p, PacketSendListener listener) {}
            };
        }
    }
}
