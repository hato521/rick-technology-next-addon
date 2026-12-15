package cn.zzydd.ricktechnology.probe.citadel;

import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import cn.zzydd.ricktechnology.addon.citadel.resident.CitadelResident;
import cn.zzydd.ricktechnology.addon.citadel.resident.CitadelResidents;
import cn.zzydd.ricktechnology.addon.citadel.resident.ResidentVoiceCue;
import com.mojang.authlib.GameProfile;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundSelectTradePacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.PlayLevelSoundEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import net.minecraftforge.registries.ForgeRegistries;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/** Tests the packaged addon in a disposable Forge world with captured vanilla sound packets. */
public final class CitadelVoiceProbe {
    private static final String PREFIX = "citadel.rick.";
    private final ServerLevel city;
    private final BlockPos home = CitadelAccess.HOME;
    private final CompletableFuture<Void> done = new CompletableFuture<>();
    private final EnumMap<ResidentVoiceCue, List<Long>> events = new EnumMap<>(ResidentVoiceCue.class);
    private final List<CitadelResident> residents = new ArrayList<>();
    private Listener buyer;
    private Listener browsing;
    private CitadelResident seller, browser, idle, hostile, arriving, trapped, normal, failedDoor, outside, escape, phased;
    private MerchantOffer offer;
    private AbstractContainerMenu oldMenu;
    private CitadelResident silentArrival;
    private float observeYaw;
    private boolean lookedLeft, lookedRight;
    private long origin = -1;
    private int waiting;

    private CitadelVoiceProbe(ServerLevel city) {
        this.city = city;
        for (var cue : ResidentVoiceCue.values()) events.put(cue, new ArrayList<>());
    }

    public static CompletableFuture<Void> run(MinecraftServer server) {
        return CompletableFuture.completedFuture(null).thenComposeAsync(ignored -> start(server),
            CompletableFuture.delayedExecutor(50, TimeUnit.MILLISECONDS, server));
    }

    private static CompletableFuture<Void> start(MinecraftServer server) {
        if (!CitadelAccess.open(server)) throw new AssertionError("Voice fixture needs an open city");
        var probe = new CitadelVoiceProbe(server.getLevel(CitadelAccess.KEY));
        MinecraftForge.EVENT_BUS.register(probe);
        probe.forceArea(true);
        return probe.done.whenCompleteAsync((ignored, failure) -> {
            MinecraftForge.EVENT_BUS.unregister(probe);
            probe.residents.forEach(Entity::discard);
            probe.forceArea(false);
        }, server);
    }

    private void forceArea(boolean forced) {
        var center = new ChunkPos(home);
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++)
            city.setChunkForced(center.x + dx, center.z + dz, forced);
    }

    @SubscribeEvent public void sound(PlayLevelSoundEvent.AtPosition event) {
        if (event.getSound() == null) return;
        String path = event.getSound().value().getLocation().getPath();
        if (!path.startsWith(PREFIX)) return;
        for (var cue : ResidentVoiceCue.values()) {
            for (int i = 0; i < cue.variants(); i++) {
                if (path.equals(cue.soundKey(i))) {
                    events.get(cue).add(city.getGameTime());
                    return;
                }
            }
        }
    }

    @SubscribeEvent public void rejectFixtureDoor(EntityJoinLevelEvent event) {
        if (failedDoor == null || event.getLevel() != city || event.getEntity() == failedDoor) return;
        if (new ResourceLocation("rick_technology_addon", "citadel_resident_door")
            .equals(ForgeRegistries.ENTITY_TYPES.getKey(event.getEntity().getType()))
            && event.getEntity().position().distanceToSqr(failedDoor.position()) < 40) event.setCanceled(true);
    }

    private void verifyObservation(int elapsed) {
        float turn = net.minecraft.util.Mth.wrapDegrees(normal.getYHeadRot() - observeYaw);
        lookedLeft |= turn > 25;
        lookedRight |= turn < -25;
        require(!normal.isRemoved(), "Normal resident left while observing");
        require(normal.getMainHandItem().isEmpty(), "Normal resident drew a gun before observing for 40 ticks");
        if (elapsed == 40) require(lookedLeft && lookedRight, "Expected visible head turns in both directions");
    }

    @SubscribeEvent public void tick(TickEvent.LevelTickEvent event) {
        if (event.level != city || event.phase != TickEvent.Phase.END || done.isDone()) return;
        try {
            if (origin < 0) {
                if (++waiting > 800) throw new AssertionError("City fixture never ticked");
                if (!city.isPositionEntityTicking(home)) return;
                origin = city.getGameTime();
                start();
                return;
            }
            int elapsed = (int)(city.getGameTime() - origin);
            if (elapsed >= 2 && elapsed <= 40) verifyObservation(elapsed);
            switch (elapsed) {
                case 1 -> verifyDamageAndAlert();
                case 40 -> verifySoldOutClick();
                case 41 -> require(!normal.getMainHandItem().isEmpty(), "Normal resident did not start drawing after 40 ticks");
                case 60 -> {
                    buyer.connection.handleSelectTrade(new ServerboundSelectTradePacket(0));
                    expect(ResidentVoiceCue.TRADE_FAIL, 1);
                }
                case 100 -> verifyTradeSuccess();
                case 150 -> beginEscapes();
                case 239, 240, 480, 719 -> expect(ResidentVoiceCue.BROWSE_NO_BUY, 0);
                case 720 -> {
                    expect(ResidentVoiceCue.BROWSE_NO_BUY, 1);
                    require(events.get(ResidentVoiceCue.BROWSE_NO_BUY).get(0) == origin + 720, "Third browse deadline");
                }
                case 980 -> finish();
                default -> { }
            }
        } catch (Throwable failure) {
            done.completeExceptionally(failure);
        }
    }

    private void start() throws Exception {
        int soundCount = 0;
        for (var cue : ResidentVoiceCue.values()) for (int i = 0; i < cue.variants(); i++) {
            var key = new ResourceLocation("rick_technology_addon", cue.soundKey(i));
            require(ForgeRegistries.SOUND_EVENTS.containsKey(key), "Missing registered sound " + key);
            require(ForgeRegistries.SOUND_EVENTS.getValue(key).getRange(.85F) == 16, "Range " + key);
            soundCount++;
        }
        require(soundCount == 86, "Expected 86 registered clips");
        for (int x = -27; x <= 27; x++) for (int z = -9; z <= 23; z++) {
            BlockPos pos = home.offset(x, 0, z);
            city.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
            city.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
            city.setBlockAndUpdate(pos.above(), Blocks.AIR.defaultBlockState());
        }
        seller = resident(city, home);
        buyer = new Listener(city, seller.getX() + 2, seller.getEyeY(), seller.getZ());
        seller.getOffers().clear();
        offer = new MerchantOffer(new ItemStack(Items.DIAMOND, 2), new ItemStack(Items.EMERALD), new ItemStack(Items.PAPER), 3, 1, 0);
        seller.getOffers().add(offer);
        verifyAudience();
        oldMenu = buyer.containerMenu;
        require(buyer.interactOn(seller, InteractionHand.MAIN_HAND).consumesAction() && buyer.containerMenu == oldMenu, "Reopened active menu");

        browser = resident(city, home.offset(4, 0, 0));
        browsing = new Listener(city, browser.getX(), browser.getY(), browser.getZ() + 2);
        setSeed(browser, random -> {
            random.nextInt(3); // Trade-open variant is chosen first.
            return random.nextInt(100) >= 35 && random.nextInt(100) >= 70;
        });
        require(browsing.interactOn(browser, InteractionHand.MAIN_HAND).consumesAction(), "Browse menu did not open");
        expect(ResidentVoiceCue.TRADE_OPEN, 2);

        buyer.connection.handleSelectTrade(new ServerboundSelectTradePacket(0));
        click(buyer, 3, 0, ClickType.PICKUP);
        click(buyer, 2, 0, ClickType.QUICK_CRAFT);
        expect(ResidentVoiceCue.TRADE_FAIL, 0);
        idle = resident(city, home.offset(8, 0, 0));
        setSeed(idle, random -> random.nextInt(100) < 15);
        hostile = resident(city, home.offset(12, 0, 0));
        arriving = resident(city, home.offset(0, 0, 8));
        setSeed(arriving, random -> {
            if (random.nextInt(100) >= 50) return false;
            random.nextInt(3); // Entry variant, followed by the arrival resident's first idle opportunity.
            return random.nextInt(100) >= 15;
        });
        silentArrival = resident(city, home.offset(5, 0, 7));
        setSeed(silentArrival, random -> random.nextInt(100) >= 50 && random.nextInt(100) >= 15);
        var arrive = CitadelResident.class.getDeclaredMethod("arrive", ServerLevel.class, BlockPos.class, BlockPos.class);
        arrive.setAccessible(true);
        require((boolean)arrive.invoke(arriving, city, home.offset(0, 0, 8), home.offset(0, 0, 10)), "Arrival door failed");
        require((boolean)arrive.invoke(silentArrival, city, home.offset(5, 0, 7), home.offset(5, 0, 9)), "Silent arrival door failed");
        expect(ResidentVoiceCue.ENTRY, 0);

        BlockPos cage = home.offset(-8, 0, 6);
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            if (dx != 0 || dz != 0) city.setBlockAndUpdate(cage.offset(dx, 0, dz), Blocks.OAK_FENCE.defaultBlockState());
        }
        trapped = resident(city, cage);
        field(field(trapped, "mind").get(trapped), "nextWander").setLong(field(trapped, "mind").get(trapped), 0);
        normal = resident(city, home.offset(3, 0, 17));
        // Move the actual gun back into storage before the test, using the same gear operation as arrival.
        Object gear = field(normal, "gear").get(normal);
        var idleHand = gear.getClass().getDeclaredMethod("idleHand", CitadelResident.class);
        idleHand.setAccessible(true);
        for (int attempt = 0; attempt < 128 && !normal.getMainHandItem().isEmpty(); attempt++) idleHand.invoke(gear, normal);
        require(normal.getMainHandItem().isEmpty(), "Could not set up hands for retirement");
        observeYaw = normal.getYRot();
        field(normal, "idleRemaining").setInt(normal, 1);
        failedDoor = resident(city, home.offset(-19, 0, 19));
        field(failedDoor, "idleRemaining").setInt(failedDoor, 1);
        ServerLevel overworld = city.getServer().overworld();
        BlockPos loaded = overworld.getSharedSpawnPos().above(5);
        for (int dx = -6; dx <= 6; dx++) for (int dz = -6; dz <= 6; dz++) {
            overworld.setBlockAndUpdate(loaded.offset(dx, -1, dz), Blocks.STONE.defaultBlockState());
        }
        outside = resident(overworld, loaded);
    }

    private void verifyAudience() {
        var other = new Listener(city, seller.getX() + 15, seller.getEyeY(), seller.getZ());
        var far = new Listener(city, seller.getX() + 16, seller.getEyeY(), seller.getZ());
        var wrongLevel = new Listener(city.getServer().overworld(), seller.getX(), seller.getEyeY(), seller.getZ());
        List<ServerPlayer> players = ObfuscationReflectionHelper.getPrivateValue(
            PlayerList.class, city.getServer().getPlayerList(), "f_11196_");
        var observers = List.of(buyer, other, far, wrongLevel);
        players.addAll(observers);
        try {
            require(buyer.interactOn(seller, InteractionHand.MAIN_HAND).consumesAction(), "Native merchant open failed");
            require(buyer.sounds.size() == 1 && other.sounds.size() == 1 && far.sounds.isEmpty() && wrongLevel.sounds.isEmpty(),
                "Audience did not match 16-block in-dimension broadcast");
            var sound = buyer.sounds.get(0);
            require(sound.getSound().value() == other.sounds.get(0).getSound().value()
                && sound.getSeed() == other.sounds.get(0).getSeed() && sound.getSource() == SoundSource.NEUTRAL
                && sound.getVolume() == .85F && sound.getPitch() == 1 && Math.abs(sound.getY() - seller.getEyeY()) < .125,
                "Variant, category, volume or position differed");
            System.out.println("CITADEL_VOICE_AUDIENCE_PASS same_variant=2 radius=16 different_dimension_excluded");
        } finally {
            players.removeAll(observers);
        }
    }

    private void verifySoldOutClick() {
        var menu = buyer.containerMenu;
        menu.getSlot(0).set(new ItemStack(Items.DIAMOND, 1));
        click(buyer, 2, 0, ClickType.PICKUP);
        buyer.connection.handleSelectTrade(new ServerboundSelectTradePacket(0));
        expect(ResidentVoiceCue.TRADE_FAIL, 0);
        offer.setToOutOfStock();
        click(buyer, 2, 0, ClickType.QUICK_MOVE);
        cityLocked(() -> buyer.connection.handleSelectTrade(new ServerboundSelectTradePacket(0)));
        buyer.connection.handleSelectTrade(new ServerboundSelectTradePacket(-1));
        expect(ResidentVoiceCue.TRADE_FAIL, 0);
        buyer.connection.handleSelectTrade(new ServerboundSelectTradePacket(0));
        buyer.connection.handleSelectTrade(new ServerboundSelectTradePacket(0));
        expect(ResidentVoiceCue.TRADE_FAIL, 1);
        require(cn.zzydd.ricktechnology.addon.advancement.AddonAdvancement.TRADE.pending(buyer),"Invalid and sold-out slots never award trade");
    }

    private void verifyTradeSuccess() {
        offer.resetUses();
        var menu = buyer.containerMenu;
        menu.getSlot(0).set(new ItemStack(Items.EMERALD, 2));
        menu.getSlot(1).set(new ItemStack(Items.DIAMOND, 4));
        require(menu.getSlot(2).hasItem(), "Native swapped payment should produce output");
        click(buyer, 2, 0, ClickType.QUICK_MOVE);
        require(offer.getUses() == 2 && buyer.getInventory().countItem(Items.PAPER) == 2, "Native shift-buy did not complete both trades");
        expect(ResidentVoiceCue.TRADE_SUCCESS, 1);
        require(!cn.zzydd.ricktechnology.addon.advancement.AddonAdvancement.TRADE.pending(buyer),"Paid merchant result awarded trade");
        System.out.println("ADVANCEMENT_CITADEL_TRADE_PASS native merchant result");
        buyer.closeContainer();
        offer.setToOutOfStock();
        ((MerchantMenu)oldMenu).tryMoveItems(0);
        expect(ResidentVoiceCue.TRADE_FAIL, 1);
        seller.discard();
        System.out.println("CITADEL_VOICE_TRADE_PASS native_sold_out_row selection_cooldown in_stock_and_empty_result_silent sale_locked_closed");
    }

    private void verifyDamageAndAlert() throws Exception {
        var hurt = resident(city, home.offset(17, 0, 4));
        setSeed(hurt, random -> random.nextInt(100) < 40);
        hurt.hurt(city.damageSources().generic(), 0);
        expect(ResidentVoiceCue.HURT, 0);
        hurt.setAbsorptionAmount(5);
        hurt.invulnerableTime = 0;
        float health = hurt.getHealth();
        hurt.hurt(city.damageSources().generic(), 2);
        require(hurt.getHealth() == health && hurt.getAbsorptionAmount() == 3, "Absorption-only hit failed");
        expect(ResidentVoiceCue.HURT, 1);
        hurt.invulnerableTime = 0;
        hurt.hurt(city.damageSources().generic(), 1);
        expect(ResidentVoiceCue.HURT, 1);
        hurt.invulnerableTime = 0;
        hurt.hurt(city.damageSources().genericKill(), 1000);
        hurt.die(city.damageSources().genericKill());
        expect(ResidentVoiceCue.DEATH, 1);
        expect(ResidentVoiceCue.HURT, 1);
        var attacker = new Listener(city, hostile.getX(), hostile.getY(), hostile.getZ() + 2);
        for (int i = 0; i < 3; i++) {
            setSeed(hostile, next -> next.nextInt(100) >= 40);
            hostile.invulnerableTime = 0;
            hostile.hurt(city.damageSources().playerAttack(attacker), 1);
        }
        setSeed(hostile, next -> {
            next.nextInt(3);
            return next.nextInt(100) < 35;
        });
        hostile.invulnerableTime = 0;
        hostile.hurt(city.damageSources().playerAttack(attacker), 1);
        expect(ResidentVoiceCue.COMBAT_ALERT, 1);
        expect(ResidentVoiceCue.HOSTILE, 0);
        var removed = resident(city, home.offset(21, 0, 4));
        removed.discard();
        expect(ResidentVoiceCue.DEATH, 1);
        System.out.println("CITADEL_VOICE_DAMAGE_PASS zero_absorption_cooldown_lethal_duplicate_remove_alert");
    }

    private void beginEscapes() throws Exception {
        escape = resident(city, home.offset(-6, 0, 17));
        phased = resident(city, home.offset(13, 0, 16));
        for (CitadelResident subject : List.of(escape, phased)) {
            field(subject, "canEscape").setBoolean(subject, true);
            field(subject, "phaseEscape").setBoolean(subject, subject == phased);
            subject.setHealth(subject.getMaxHealth() * .25F);
            subject.tick();
            require(subject.citadelPhased() == (subject == phased), "Wrong escape branch");
        }
        expect(ResidentVoiceCue.ESCAPE_ATTEMPT, 2);
        expect(ResidentVoiceCue.DEATH, 1);
        require(failedDoor.isRemoved(), "Failed departure was not cleaned up");
    }

    private void finish() {
        expect(ResidentVoiceCue.ENTRY, 1);
        expect(ResidentVoiceCue.EXIT_STUCK, 1);
        expect(ResidentVoiceCue.EXIT, 2);
        expect(ResidentVoiceCue.ESCAPE_ATTEMPT, 2);
        expect(ResidentVoiceCue.BROWSE_NO_BUY, 1);
        expect(ResidentVoiceCue.COMBAT_ALERT, 1);
        require(!events.get(ResidentVoiceCue.HOSTILE).isEmpty()
            && events.get(ResidentVoiceCue.HOSTILE).get(0) >= events.get(ResidentVoiceCue.COMBAT_ALERT).get(0) + 240, "Hostile timing");
        expect(ResidentVoiceCue.IDLE, 1);
        require(normal.isRemoved() && outside.isRemoved() && trapped.isRemoved() && escape.isRemoved() && phased.isRemoved(), "Retirement incomplete");
        require(arriving.isAlive() && silentArrival.isAlive() && idle.isAlive(), "Arrival and idle residents should remain alive");
        browsing.closeContainer();
        System.out.println("CITADEL_VOICE_PASS 13_pool_seams browse_35_70_100 entry_50_hit_and_miss observed_40_ticks normal_stuck_escape");
        done.complete(null);
    }

    private static void cityLocked(Runnable action) {
        try {
            Field open = CitadelResidents.class.getDeclaredField("open");
            open.setAccessible(true);
            Object previous = open.get(null);
            try {
                open.set(null, (Predicate<ServerLevel>) level -> false);
                action.run();
            } finally {
                open.set(null, previous);
            }
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private CitadelResident resident(ServerLevel level, BlockPos pos) throws Exception {
        var resident = CitadelResidents.RICK.get().create(level);
        resident.moveTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 0, 0);
        require(level.addFreshEntity(resident), "Failed to add resident at " + pos);
        residents.add(resident);
        field(resident, "canEscape").setBoolean(resident, false);
        field(resident, "idleRemaining").setInt(resident, Integer.MAX_VALUE);
        Object mind = field(resident, "mind").get(resident);
        field(mind, "nextWander").setLong(mind, Long.MAX_VALUE);
        return resident;
    }

    private void expect(ResidentVoiceCue cue, int count) {
        require(events.get(cue).size() == count, cue + " expected " + count + " heard " + events.get(cue));
    }

    private static void click(Listener player, int slot, int button, ClickType type) {
        var menu = player.containerMenu;
        player.connection.handleContainerClick(new ServerboundContainerClickPacket(
            menu.containerId, menu.getStateId(), slot, button, type, menu.getCarried(), new Int2ObjectOpenHashMap<>()));
    }

    private static Field field(Object owner, String name) throws Exception {
        var field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static void setSeed(CitadelResident resident, Predicate<RandomSource> suitable) throws Exception {
        Object voice = field(resident, "voice").get(resident);
        var random = (RandomSource)field(voice, "random").get(voice);
        for (long seed = 0; seed < 1000; seed++) {
            random.setSeed(seed);
            if (suitable.test(random)) {
                random.setSeed(seed);
                return;
            }
        }
        throw new AssertionError("No seed for the fixture");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static final class Listener extends ServerPlayer {
        final List<ClientboundSoundPacket> sounds = new ArrayList<>();

        Listener(ServerLevel level, double x, double y, double z) {
            super(level.getServer(), level, new GameProfile(UUID.randomUUID(), "VoiceProbe"));
            moveTo(x, y, z, 0, 0);
            connection = new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), this) {
                @Override public void send(Packet<?> packet) {
                    if (packet instanceof ClientboundSoundPacket sound && sound.getSound().value().getLocation().getPath().startsWith(PREFIX))
                        sounds.add(sound);
                }
                @Override public void send(Packet<?> packet, PacketSendListener listener) { send(packet); }
            };
        }
    }
}
