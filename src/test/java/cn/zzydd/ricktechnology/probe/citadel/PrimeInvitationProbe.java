package cn.zzydd.ricktechnology.probe.citadel;

import cn.zzydd.ricktechnology.addon.mixin.PrimeCraftingMenuAccess;
import cn.zzydd.ricktechnology.addon.citadel.resident.ResidentDoor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import cn.zzydd.ricktechnology.addon.prime.*;
import cn.zzydd.ricktechnology.addon.advancement.AddonAdvancement;
import cn.zzydd.ricktechnology.addon.api.HuntInvitation;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.*;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.*;

public final class PrimeInvitationProbe {
    private static BlockPos tablePos;
    private static Item blue() { return ForgeRegistries.ITEMS.getValue(new ResourceLocation("rick_technology:blue_portal_gun")); }
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    private static ServerPlayer player(MinecraftServer server, String name) {
        return player(server, name, UUID.randomUUID());
    }
    private static ServerPlayer player(MinecraftServer server, String name, UUID id) {
        var level = server.overworld();
        var p = new ServerPlayer(server, level, new GameProfile(id, name));
        p.connection = new ServerGamePacketListenerImpl(server, new Connection(PacketFlow.SERVERBOUND), p) {
            @Override public void send(Packet<?> packet) {}
            @Override public void send(Packet<?> packet, PacketSendListener listener) {}
        };
        p.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
        p.moveTo(tablePos.getX() + 2.5, tablePos.getY(), tablePos.getZ() + .5, 0, 0);
        return p;
    }
    private static void ticks(ServerPlayer p, int n) {
        ticks(n, p);
    }
    private static void ticks(int n, ServerPlayer... players) {
        var level = players[0].serverLevel();
        var clock = players[0].server.getWorldData().overworldData();
        for (int i = 0; i < n; i++) {
            clock.setGameTime(level.getGameTime() + 1);
            for (var door : doors(level)) level.tickNonPassenger(door);
            for (var player : players) {
                var actor = actor(player);
                if (actor != null) level.tickNonPassenger(actor);
                PrimeInvitation.tick(new TickEvent.PlayerTickEvent(TickEvent.Phase.END, player));
            }
        }
    }
    private static CraftingMenu table(ServerPlayer p) {
        var m = new CraftingMenu(1, p.getInventory(), ContainerLevelAccess.create(p.serverLevel(), tablePos));
        p.containerMenu = m;
        return m;
    }
    private static void take(ServerPlayer p, boolean shift) {
        var menu = table(p);
        var slot = menu.getSlot(0);
        slot.set(new ItemStack(blue()));
        if (shift) menu.quickMoveStack(p, 0);
        else slot.onTake(p, slot.remove(1));
    }
    private static PrimeActor actor(ServerPlayer player) {
        return player.serverLevel().getEntitiesOfClass(PrimeActor.class, new AABB(tablePos).inflate(12),
            e -> player.getUUID().equals(e.owner())).stream().findFirst().orElse(null);
    }
    private static List<ResidentDoor> doors(ServerLevel level) {
        return level.getEntitiesOfClass(ResidentDoor.class, new AABB(tablePos).inflate(15));
    }
    private record Entrance(PrimeActor actor, ResidentDoor door, Vec3 start) {
        boolean holding() { return actor.position().distanceToSqr(start) < 1e-8 && actor.step() == null; }
    }
    private static List<PrimeActor> closeAndArrive(ServerPlayer... players) {
        var level = players[0].serverLevel();
        Set<ResidentDoor> before = new HashSet<>(doors(level));
        ticks(20, players);
        check(before.containsAll(doors(level)), "Worktable left open must hold every door");
        var entrances = new ArrayList<Entrance>();
        long openAt = level.getGameTime();
        for (var player : players) {
            check(actor(player) == null, "Worktable left open must hold its actor");
            player.closeContainer(); // All tables close in the same game tick.
            var fresh = doors(level).stream().filter(d -> !before.contains(d)).toList();
            var actor = actor(player);
            check(fresh.size() == 1 && actor != null && !actor.arrived() && actor.step() == null,
                "Closing the real table immediately starts its silent portal entrance");
            var door = fresh.get(0);
            for (var active : entrances) check(active.door.position().distanceToSqr(door.position()) > .36,
                "Simultaneous invitations need visibly separate entry doors");
            before.add(door);
            entrances.add(new Entrance(actor, door, actor.position()));
        }
        for (int i = 0; entrances.stream().anyMatch(e -> !e.door.opened()) && i < 200; i++) {
            ticks(1, players);
            check(entrances.stream().allMatch(Entrance::holding), "Prime walked or spoke during portal expansion");
        }
        check(entrances.stream().allMatch(e -> e.door.opened()), "Entry doors never fully expanded");
        long full = level.getGameTime();
        ticks(3, players);
        check(entrances.stream().allMatch(Entrance::holding), "Prime moved before four full-open ticks");
        ticks(1, players);
        for (var e : entrances) check(e.actor.position().distanceToSqr(e.start) > 1e-8 && e.actor.step() == null,
            "No walking step at entry fully-open + 4");
        long walk = level.getGameTime();
        for (int i = 0; entrances.stream().anyMatch(e -> !e.actor.arrived()) && i < 100; i++) {
            for (var e : entrances) check(e.actor.arrived() || e.actor.step() == null, "First line started before Prime walked out");
            ticks(1, players);
        }
        for (var e : entrances) check(e.actor.arrived() && e.actor.position().distanceToSqr(e.start) > .25, "Prime never walked through the entry");
        if (entrances.stream().anyMatch(e -> e.actor.step() == null)) ticks(1, players);
        for (var e : entrances) {
            check(e.actor.step() == PrimeScript.P1 && e.actor.elapsed() == 0, "P1 starts at its first audio tick after arrival");
            System.out.println("PRIME_STAGE_ENTRY player=" + e.actor.owner() + " open=" + openAt + " full=" + full
                + " firstMovement=" + walk + " firstSpeech=" + level.getGameTime());
        }
        return entrances.stream().map(Entrance::actor).toList();
    }
    private static Map<BlockPos,BlockState> enclose(ServerLevel level, PrimeActor actor) {
        var saved = new HashMap<BlockPos,BlockState>();
        var base = actor.blockPosition();
        for (var pos : BlockPos.betweenClosed(base.offset(-3,0,-3), base.offset(3,2,3))) {
            if (actor.getBoundingBox().intersects(new AABB(pos))) continue;
            saved.put(pos.immutable(), level.getBlockState(pos));
            level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        }
        return saved;
    }
    private static void leave(ServerPlayer owner, PrimeActor actor, boolean flat) {
        Vec3 start = actor.position();
        var level = owner.serverLevel();
        ResidentDoor door = null;
        for (int i = 0; i < 31 && door == null; i++) {
            door = doors(level).stream().filter(d -> !d.opened()).findFirst().orElse(null);
            if (door == null) ticks(owner, 1);
        }
        check(door != null, "Exit door missing");
        double horizontal = door.position().subtract(start).horizontalDistanceSqr();
        boolean atFeet = horizontal < .16 && Math.abs(door.getY() - start.y) < .4;
        check(atFeet == flat, "Expected " + (flat ? "underfoot door" : "upright door") + ", offset=" + door.position().subtract(start));
        for (int i = 0; !door.opened() && i < 200; i++) {
            ticks(owner, 1);
            check(!actor.isRemoved() && actor.position().distanceToSqr(start) < 1e-8 && actor.sunk(0) == 0,
                "Exit motion during expansion");
        }
        check(door.opened(), "Exit door never fully expanded");
        var ending = actor.step() == PrimeScript.REFUSE_EXIT ? AddonAdvancement.PRIME_REFUSAL : AddonAdvancement.PRIME_ACCEPTANCE;
        check(ending.pending(owner), "No achievement before Prime crosses the door");
        check(HuntInvitation.traces(owner).isEmpty(), "Do not publish the arrival door before final refusal");
        long full = level.getGameTime();
        ticks(owner, 3);
        check(!actor.isRemoved() && actor.position().distanceToSqr(start) < 1e-8 && actor.sunk(0) == 0, "Exit motion before +4");
        ticks(owner, 1);
        check(!actor.isRemoved() && (flat ? actor.sunk(1) > 0 : actor.position().distanceToSqr(start) > 1e-8), "Exit motion missing at +4");
        long walk = level.getGameTime();
        for (int i = 0; !actor.isRemoved() && i < 100; i++) ticks(owner, 1);
        check(actor.isRemoved(), "Prime never completed exit");
        check(!ending.pending(owner), "Award the chosen ending after the full exit");
        if (ending == AddonAdvancement.PRIME_REFUSAL) {
            check(HuntInvitation.qualified(owner), "Final refusal qualifies");
            var traces = HuntInvitation.traces(owner);
            check(!traces.isEmpty() && traces.size() <= 2 && traces.stream().allMatch(trace -> trace.dimension().equals(level.dimension())),
                "Publish real local door traces with same-chunk deduplication");
        } else check(!HuntInvitation.qualified(owner) && HuntInvitation.traces(owner).isEmpty(), "Final acceptance never qualifies");
        System.out.println("PRIME_STAGE_EXIT flat=" + flat + " full=" + full + " firstMovement=" + walk + " gone=" + level.getGameTime());
    }
    private static PrimeActor restored(ServerPlayer owner, PrimeScript step, int elapsed) {
        for (int i = 0; i < 240; i++) {
            ticks(owner, 1);
            var actor = actor(owner);
            if (actor != null && actor.step() != null) {
                check(actor.arrived() && actor.step() == step && actor.elapsed() == elapsed,
                    "Restored cue must start at its saved offset after any re-entry");
                return actor;
            }
        }
        throw new AssertionError("Restored invitation did not resume");
    }
    private static void login(ServerPlayer p) { PrimeInvitation.login(new PlayerEvent.PlayerLoggedInEvent(p)); }
    private static void choose(ServerPlayer p, PrimeActor actor, int round, boolean join) {
        actor.interact(p, InteractionHand.MAIN_HAND);
        PrimeInvitation.answer(p, new PrimeInvitation.Answer(actor.getUUID(), round, join));
    }
    // Two distinct JVMs use this profile. Only the production world's SavedData crosses the restart.
    private static void restartCheckpoint(MinecraftServer server, String mode) {
        UUID id = UUID.fromString("287d330c-b992-49ae-951f-54076e54ec1c");
        var owner = player(server, "PrimeRestart", id);
        login(owner);
        if (mode.equals("legacy-first-p3")) {
            var actor = restored(owner, PrimeScript.FIRST_WAIT, 0);
            ticks(owner, 1199);
            check(actor.step() == PrimeScript.FIRST_WAIT, "Previous beta5 save must get the full first answer window");
            choose(owner, actor, 1, false);
            check(actor.step() == PrimeScript.LONELY, "Old first-round record resumed at the first answer");
            ticks(owner, 26);
            check(actor.step() == PrimeScript.SECOND_P3, "Refusal still leads to the full second-round speech");
            System.out.println("PRIME_OLD_SAVE_PASS legacy=FIRST_P3 window=1200 next=LONELY,SECOND_P3");
            return;
        }
        if (mode.equals("seed")) {
            take(owner, true);
            var actor = closeAndArrive(owner).get(0);
            ticks(owner, 407);
            check(actor != null && actor.step() == PrimeScript.FIRST_WAIT, "Seed first choice");
            choose(owner, actor, 1, false);
            ticks(owner, 26);
            check(actor.step() == PrimeScript.SECOND_P3, "Seed begins full second P3");
            ticks(owner, 137);
            check(actor.step() == PrimeScript.SECOND_P3, "Still in second P3 at the checkpoint");
            System.out.println("PRIME_RESTART_SEED owner=" + id + " phase=SECOND_P3 elapsed=137");
            return;
        }
        check(mode.equals("resume"), "Expected seed or resume");
        var actor = restored(owner, PrimeScript.SECOND_P3, 137);
        ticks(owner, 171);
        check(actor.step() == PrimeScript.SECOND_P3, "Second P3 still speaking at 308 ticks");
        ticks(owner, 1);
        check(actor.step() == PrimeScript.SECOND_WAIT, "Second P3 ends at 309 ticks");
        choose(owner, actor, 2, true);
        var reply = actor.step();
        check(Set.of(PrimeScript.GOOD,PrimeScript.HELL_YES,PrimeScript.OKAY).contains(reply), "Resume chose one acceptance");
        PrimeInvitation.answer(owner, new PrimeInvitation.Answer(actor.getUUID(),2,true));
        check(actor.step() == reply, "Duplicate packet cannot redraw reply");
        ticks(owner, reply.ticks);
        check(actor.step() == PrimeScript.WELCOME, "Single reward upon welcome");
        var gifts = owner.serverLevel().getEntitiesOfClass(ItemEntity.class, new AABB(tablePos).inflate(12), PrimeInvitation::reservedGift);
        check(gifts.size() == 1, "Exactly one protected gun after process restart");
        choose(owner, actor, 2, true);
        ticks(owner, 35);
        check(actor.step() == PrimeScript.ACCEPT_EXIT, "Accepted exit after welcome");
        check(owner.serverLevel().getEntitiesOfClass(ItemEntity.class,new AABB(tablePos).inflate(12),
            PrimeInvitation::reservedGift).size() == 1, "Repeated answers cannot create a second gun");
        System.out.println("PRIME_RESTART_RESUME_PASS owner=" + id + " offset=137 stillSpeaking=308 choiceAt=309 gifts=1 variant=" + reply);
        gifts.get(0).discard();
    }
    public static void run(MinecraftServer server) {
        var level = server.overworld();
        // A newly created world can spawn hundreds of blocks from (0,0). Its spawn chunks
        // already publish tracked entities, which the synthetic clients need to observe the actual actors.
        var spawn = level.getSharedSpawnPos();
        tablePos = new BlockPos((spawn.getX() & ~15) + 7, 242, (spawn.getZ() & ~15) + 7);
        level.getChunkAt(tablePos);
        for (var pos : BlockPos.betweenClosed(tablePos.offset(-6,0,-6), tablePos.offset(7,3,7)))
            level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        for (var pos : BlockPos.betweenClosed(tablePos.offset(-6,-1,-6), tablePos.offset(7,-1,7)))
            level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(tablePos, Blocks.CRAFTING_TABLE.defaultBlockState());
        String restart = System.getProperty("prime.storyRestart", "");
        if (!restart.isEmpty()) { restartCheckpoint(server, restart); return; }
        var old = player(server, "PrimeOld");
        old.getStats().setValue(old, Stats.ITEM_CRAFTED.get(blue()), 1);
        login(old); take(old, true); old.closeContainer(); ticks(old, 1);
        check(actor(old) == null, "Legacy blue craft");
        var a = player(server, "PrimeOne");
        var b = player(server, "PrimeTwo");
        a.gameMode.changeGameModeForPlayer(GameType.CREATIVE);
        a.getInventory().add(new ItemStack(blue()));
        login(a); take(a, false); a.closeContainer(); ticks(a, 1);
        check(actor(a) == null, "Creative extraction");
        a.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
        b.getStats().setValue(b, Stats.ITEM_CRAFTED.get(ForgeRegistries.ITEMS.getValue(new ResourceLocation("rick_technology:green_portal_gun"))), 1);
        login(b);
        var m = table(a);
        level.setBlockAndUpdate(tablePos, Blocks.FLETCHING_TABLE.defaultBlockState());
        var grid = ((PrimeCraftingMenuAccess)m).rtaddon$grid();
        PrimeInvitation.crafted(new PlayerEvent.ItemCraftedEvent(a, new ItemStack(blue()), grid));
        a.closeContainer(); ticks(a, 1);
        check(actor(a) == null, "Other crafting station using vanilla menu");
        level.setBlockAndUpdate(tablePos, Blocks.CRAFTING_TABLE.defaultBlockState());
        take(a, true); take(b, false);
        var actors = closeAndArrive(a, b);
        var first = actors.get(0);
        var second = actors.get(1);
        check(first != second && !first.owner().equals(second.owner()), "Separate invitees and stock result slots");
        check(!first.getBoundingBox().intersects(second.getBoundingBox()), "Simultaneous actors overlap at the same table and facing");
        check(!first.isAttackable() && first.skipAttackInteraction(b) && !first.isPushable(), "Non-living presentation");
        ticks(a, 275); check(first.step() == PrimeScript.P1, "P1 ended early");
        ticks(a, 1); check(first.step() == PrimeScript.P2, "P1 end immediately starts P2");
        ticks(a, 130); check(first.step() == PrimeScript.P2, "P2 ended early");
        ticks(a, 1); check(first.step() == PrimeScript.FIRST_WAIT, "No P3 of either length in the first invitation");
        choose(b, first, 1, true); check(first.step() == PrimeScript.FIRST_WAIT, "Other invitee's answer");
        choose(a, first, 1, false);
        check(first.step() == PrimeScript.LONELY, "02A only on deliberate refusal");
        ticks(a, 26); check(first.step() == PrimeScript.SECOND_P3, "First refusal then full P3");
        PrimeInvitation.logout(new PlayerEvent.PlayerLoggedOutEvent(a));
        login(a); first = restored(a, PrimeScript.SECOND_P3, 0);
        ticks(a, 309); check(first.step() == PrimeScript.SECOND_WAIT, "Second 60-second window");
        choose(a, first, 2, false); check(first.step() == PrimeScript.DECLINE, "06");
        ticks(a, 39); check(first.step() == PrimeScript.THREAT, "07 / P5");
        ticks(a, 44); check(first.step() == PrimeScript.REFUSE_EXIT, "Wait for actual portal before retaliation");

        leave(a, first, false);

        ticks(b, 407); check(second.step() == PrimeScript.FIRST_WAIT, "B first deadline");
        ticks(b, 1199); check(second.step() == PrimeScript.FIRST_WAIT, "No early first timeout");
        ticks(b, 1); check(second.step() == PrimeScript.SECOND_TAIL, "Silent P3 [6.44,15.44]");
        ticks(b, 180); check(second.step() == PrimeScript.SECOND_WAIT, "Tail complete");
        choose(b, second, 2, true);
        var reply = second.step();
        check(Set.of(PrimeScript.GOOD,PrimeScript.HELL_YES,PrimeScript.OKAY).contains(reply), "One confirmed acceptance");
        ticks(b, reply.ticks); check(second.step() == PrimeScript.WELCOME, "Reward with 08");
        var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(tablePos).inflate(12), PrimeInvitation::reservedGift);
        check(drops.size() == 1, "Exactly one gift");
        var gift = drops.get(0);
        var other = new EntityItemPickupEvent(a, gift); PrimeInvitation.pickup(other);
        var self = new EntityItemPickupEvent(b, gift); PrimeInvitation.pickup(self);
        check(other.isCanceled() && !self.isCanceled() && gift.hasPickUpDelay(), "Player and mob reservation");
        var hopper = new net.minecraft.world.SimpleContainer(5);
        check(!net.minecraft.world.level.block.entity.HopperBlockEntity.addItem(hopper, gift), "Hopper reservation");
        for (int i=0;i<200;i++) gift.tick();
        check(!PrimeInvitation.reservedGift(gift) && !gift.hasPickUpDelay(), "Gift public at tick 200");
        PrimeInvitation.answer(b, new PrimeInvitation.Answer(second.getUUID(),2,true));
        var confined = enclose(level, second);
        try {
            ticks(b,35); check(second.step() == PrimeScript.ACCEPT_EXIT, "Single gift followed by exit");
            leave(b, second, true);
        } finally {
            confined.forEach(level::setBlockAndUpdate);
        }
        check(PrimeScript.SECOND_WAIT.next() == PrimeScript.THREAT && PrimeScript.THREAT.next() == PrimeScript.REFUSE_EXIT, "Silent second refusal");
        for (int i=0;i<3;i++) check(PrimeScript.FIRST_WAIT.answer(true,i) == PrimeScript.SECOND_WAIT.answer(true,i)
            && PrimeScript.FIRST_WAIT.answer(true,i).next() == PrimeScript.WELCOME, "Acceptance alternative " + i);
        for (PrimeScript cue : PrimeScript.values()) if (cue.sound != null)
            check(ForgeRegistries.SOUND_EVENTS.containsKey(PrimeInvitation.soundId(cue.sound)), "Registered sound " + cue.sound);
        PrimeInvitation.logout(new PlayerEvent.PlayerLoggedOutEvent(a));
        PrimeInvitation.logout(new PlayerEvent.PlayerLoggedOutEvent(b));
        gift.discard();
        var silent = player(server,"PrimeSilent");
        login(silent);
        take(silent,false);
        var unanswered = closeAndArrive(silent).get(0);
        ticks(silent,407+1200+180+1200);
        check(unanswered.step()==PrimeScript.THREAT && AddonAdvancement.PRIME_REFUSAL.pending(silent),
            "Second timeout leads to the threat without announcing refusal early");
        ticks(silent,44);
        leave(silent,unanswered,false);

        var eager = player(server,"PrimeEager");
        login(eager);
        take(eager,false);
        var accepted = closeAndArrive(eager).get(0);
        ticks(eager,407);
        choose(eager,accepted,1,true);
        ticks(eager,accepted.step().ticks+35);
        leave(eager,accepted,false);
        System.out.println("PRIME_ENDINGS_PASS first_or_second_accept second_refusal_or_timeout full_exit_only");
        System.out.println("PRIME_INVITATION_PASS table_close_entrance upright_underfoot_exit open_plus_four first_P1_P2 second_full_or_tail deadlines_resume ten_second_gift");
    }
}
