package cn.zzydd.ricktechnology.addon.prime;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.advancement.AddonAdvancement;
import cn.zzydd.ricktechnology.addon.api.HuntInvitation;
import cn.zzydd.ricktechnology.addon.api.HuntInvitation.Trace;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import cn.zzydd.ricktechnology.addon.mixin.PrimeCraftingMenuAccess;
import cn.zzydd.ricktechnology.addon.parallel.ParallelChunkRules;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.*;
import java.util.*;

/** Linked to PrimeActor, PrimeDialogue and PrimeRetaliation. The actor never owns the player's entitlement. */
@Mod.EventBusSubscriber(modid = RickTechnologyAddon.ID)
public final class PrimeInvitation {
    private static final String GIFT = "rick_technology_addon:prime_gift";
    private static final ResourceLocation BLUE = new ResourceLocation("rick_technology", "blue_portal_gun");
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, RickTechnologyAddon.ID);
    private static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, RickTechnologyAddon.ID);
    public static final RegistryObject<EntityType<PrimeActor>> ACTOR = TYPES.register("prime_rick",
        () -> EntityType.Builder.<PrimeActor>of(PrimeActor::new, MobCategory.MISC).sized(.6F, 1.8F)
            .noSave().noSummon().fireImmune().clientTrackingRange(6).updateInterval(1).build("prime_rick"));
    public record Open(UUID actor) {}
    public record Answer(UUID actor, int round, boolean join) {}
    private PrimeInvitation() {}
    public static void register(IEventBus bus) {
        TYPES.register(bus);
        Arrays.stream(PrimeScript.values()).map(s -> s.sound).filter(Objects::nonNull).distinct().forEach(sound -> {
            var id = soundId(sound);
            SOUNDS.register(id.getPath(), () -> SoundEvent.createVariableRangeEvent(id));
        });
        SOUNDS.register(bus);
    }
    public static ResourceLocation soundId(String name) { return new ResourceLocation(RickTechnologyAddon.ID, "prime_" + name); }

    public static List<Trace> refusalTraces(ServerPlayer player) {
        if (!HuntInvitation.qualified(player)) return List.of();
        PrimeStoryData.Record record = PrimeStoryData.get(player.getServer()).players.get(player.getUUID());
        if (record == null || record.step != PrimeScript.DONE) return List.of();
        if (record.arrival == null) return record.exit == null ? List.of() : List.of(record.exit);
        if (record.exit == null || record.arrival.dimension().equals(record.exit.dimension())
                && new net.minecraft.world.level.ChunkPos(record.arrival.center())
                    .equals(new net.minecraft.world.level.ChunkPos(record.exit.center()))) return List.of(record.arrival);
        return List.of(record.arrival, record.exit);
    }

    static void recordArrival(PrimeActor actor, Trace point) {
        var data = PrimeStoryData.get(((net.minecraft.server.level.ServerLevel)actor.level()).getServer());
        var record = data.players.get(actor.owner());
        if (record == null || record.actor != actor || record.arrival != null) return;
        record.arrival = point;
        data.setDirty();
    }

    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer) return;
        var data = PrimeStoryData.get(player.server);
        if (data.players.containsKey(player.getUUID())) return;
        var blue = ForgeRegistries.ITEMS.getValue(BLUE);
        if (blue == null) return;
        // Sample the old save once, before any extraction can increment ITEM_CRAFTED.
        data.players.put(player.getUUID(), new PrimeStoryData.Record(player.getStats().getValue(Stats.ITEM_CRAFTED.get(blue)) == 0));
        data.setDirty();
    }
    @SubscribeEvent public static void crafted(PlayerEvent.ItemCraftedEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p instanceof FakePlayer || p.gameMode.getGameModeForPlayer() != GameType.SURVIVAL
            || !BLUE.equals(ForgeRegistries.ITEMS.getKey(event.getCrafting().getItem())) || p.containerMenu.getClass() != CraftingMenu.class) return;
        var access = (PrimeCraftingMenuAccess)p.containerMenu;
        if (event.getInventory() != access.rtaddon$grid() || !access.rtaddon$table().evaluate((level, pos) ->
                level == p.level() && level.hasChunkAt(pos) && level.getBlockState(pos).is(Blocks.CRAFTING_TABLE), false)) return;
        var data = PrimeStoryData.get(p.server);
        var r = data.players.get(p.getUUID());
        if (r == null || !r.eligible || r.step != null) return;
        r.eligible = false;
        r.step = PrimeScript.P1;
        r.craftingMenu = (CraftingMenu)p.containerMenu;
        data.setDirty();
        Diagnostics.debug("PRIME_FIRST_CRAFT", "player", p.getUUID());
    }
    @SubscribeEvent public static void closed(PlayerContainerEvent.Close event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !(event.getContainer() instanceof CraftingMenu)) return;
        var data = PrimeStoryData.get(player.server);
        var record = data.players.get(player.getUUID());
        if (record == null || record.craftingMenu != event.getContainer()) return;
        record.craftingMenu = null;
        if (player.isAlive() && record.actor == null) appear(player, record);
    }

    private static void appear(ServerPlayer player, PrimeStoryData.Record record) {
        record.actor = PrimeActor.spawn(player, record);
        if (record.actor == null) {
            record.retry = 19;
            return;
        }
        Diagnostics.debug("PRIME_APPEARED", "player", player.getUUID(), "step", record.step, "elapsed", record.elapsed);
    }

    @SubscribeEvent public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.player instanceof ServerPlayer p && !(p instanceof FakePlayer)) advance(p);
    }
    static void advance(ServerPlayer p) {
        var data = PrimeStoryData.get(p.server);
        var r = data.players.get(p.getUUID());
        if (r == null || r.step == null || r.step == PrimeScript.DONE) return;
        if (r.actor != null && (r.actor.isRemoved() || r.actor.level() != p.level() || !p.isAlive())) detach(r);
        if (!p.isAlive() || r.craftingMenu == p.containerMenu) return;
        r.craftingMenu = null;
        if (r.actor == null) {
            if (r.retry > 0) { r.retry--; return; }
            appear(p, r);
            if (r.actor == null) return;
        }
        if (r.actor.step() == null) {
            if (!r.actor.arrived()) return;
            r.actor.sync(r.step, r.elapsed);
            return;
        }
        if (r.step.exit()) {
            if (!r.actor.enteredDoor(p)) return;
            boolean rejected = r.step == PrimeScript.REFUSE_EXIT;
            if (rejected) r.exit = r.actor.doorTrace();
            else r.arrival = null;
            r.step = PrimeScript.DONE;
            detach(r);
            data.setDirty();
            // Account for the actual departure, including a timed-out second invitation.
            (rejected ? AddonAdvancement.PRIME_REFUSAL : AddonAdvancement.PRIME_ACCEPTANCE).award(p);
            if (rejected) PrimeRetaliation.start(p);
            Diagnostics.debug("PRIME_DEPARTED", "player", p.getUUID(), "retaliation", rejected);
            return;
        }
        r.actor.follow(p);
        if (++r.elapsed >= r.step.ticks) change(p, r, r.step.next());
        data.setDirty();
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) clearVisual(p);
    }
    @SubscribeEvent public static void changedWorld(PlayerEvent.PlayerChangedDimensionEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) clearVisual(p);
    }
    private static void clearVisual(ServerPlayer p) {
        var r = PrimeStoryData.get(p.server).players.get(p.getUUID());
        if (r != null) detach(r);
    }
    private static void detach(PrimeStoryData.Record r) {
        if (r.actor != null) r.actor.removeVisual();
        r.actor = null;
        r.craftingMenu = null;
        r.retry = 0;
    }
    public static void answer(ServerPlayer p, Answer packet) {
        var data = PrimeStoryData.get(p.server);
        var r = data.players.get(p.getUUID());
        if (r == null || r.actor == null || r.actor.isRemoved() || !p.isAlive() || r.actor.level() != p.level()
            || r.actor.distanceToSqr(p) > 36 || !r.actor.getUUID().equals(packet.actor()) || !r.actor.opened
            || r.step.round() == 0 || r.step.round() != packet.round()) return;
        // The same right-clicked panel can remain open across the two rounds.
        change(p, r, r.step.answer(packet.join(), packet.join() ? p.getRandom().nextInt(3) : 0));
        data.setDirty();
    }
    private static void change(ServerPlayer player, PrimeStoryData.Record r, PrimeScript next) {
        r.step = next;
        r.elapsed = 0;
        r.actor.sync(next, 0);
        if (next == PrimeScript.WELCOME) gift(player, r.actor);
        Diagnostics.debug("PRIME_SCRIPT", "player", player.getUUID(), "step", next);
    }
    private static void gift(ServerPlayer player, PrimeActor actor) {
        double yaw = Math.toRadians(actor.getYRot());
        var origin = actor.position().add(-.32 * Math.cos(yaw) - .35 * Math.sin(yaw), 1.1,
            -.32 * Math.sin(yaw) + .35 * Math.cos(yaw));
        var stack = ParallelChunkRules.greenGun(new Random(player.getRandom().nextLong()));
        var item = new ItemEntity(player.level(), origin.x, origin.y, origin.z, stack);
        item.setDeltaMovement(player.position().add(0, 1, 0).subtract(origin).normalize().scale(.25).add(0, .13, 0));
        EntityIdentity.data(item).putUUID(GIFT, player.getUUID());
        player.serverLevel().addFreshEntity(item);
    }
    public static boolean reservedGift(ItemEntity item) {
        return item.getAge() < 200 && item.getItem().is(cn.zzydd.mcmod.rick_technology.registry.ModItems.RICK_PORTAL_GUN.get())
            && EntityIdentity.data(item).hasUUID(GIFT);
    }
    @SubscribeEvent public static void pickup(EntityItemPickupEvent event) {
        var item = event.getItem();
        if (reservedGift(item) && !EntityIdentity.data(item).getUUID(GIFT).equals(event.getEntity().getUUID())) event.setCanceled(true);
    }
}
