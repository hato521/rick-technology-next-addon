package cn.zzydd.ricktechnology.probe.citadel;

import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu;
import cn.zzydd.mcmod.rick_technology.network.ModNetworking;
import cn.zzydd.mcmod.rick_technology.network.SetPortalTargetPayload;
import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import cn.zzydd.ricktechnology.addon.citadel.CitadelAdmin;
import cn.zzydd.ricktechnology.addon.citadel.CitadelRespawns;
import cn.zzydd.ricktechnology.addon.citadel.map.CitadelMap;
import cn.zzydd.ricktechnology.addon.citadel.recovery.CitadelRecovery;
import cn.zzydd.ricktechnology.addon.citadel.recovery.RecoveryCycle;
import cn.zzydd.ricktechnology.addon.citadel.resident.CitadelResidents;
import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradeMenu;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

public final class CitadelRuntimeProbe {
    private CitadelRuntimeProbe() {}

    public static CompletableFuture<Void> run(MinecraftServer server) {
        return await(server, () -> CitadelAccess.open(server), 200, "Validated Citadel did not open").thenRunAsync(() -> {
            var city = server.getLevel(CitadelAccess.KEY);
            require(city != null && !city.equals(server.overworld()), "Missing independent Citadel dimension");
            require(city.dimensionType().fixedTime().orElse(-1) == 6000, "Citadel fixed noon");
            require(server.overworld().dimensionType().fixedTime().isEmpty(), "Native daylight not changed");
            require(CitadelAccess.open(server), "Clean city unavailable");
            var home = CitadelAccess.HOME;
            require(city.getBlockState(home.below()).is(Blocks.GLOWSTONE), "Accepted 1.0.2 central landing baseline");
            require(city.isEmptyBlock(home) && city.isEmptyBlock(home.above()), "Home body clearance");
            for (BlockPos pos : BlockPos.betweenClosed(13, 215, -6, 21, 223, 2))
                require(city.isEmptyBlock(pos) && CitadelMap.contains(pos), "Unexpected parliament passage blocker at " + pos);
            require(city.getBlockState(new BlockPos(16, 288, -2)).is(Blocks.BARRIER), "Missing true outer shell");
            System.out.println("CITADEL_LIVE_SHELL_PASS 729 legal air blocks, original report neighbor clear, exterior roof retained");
            require(city.isEmptyBlock(new BlockPos(350, -61, 350)), "No transferred superflat ground");
            var legal = new PortalGunData.Target(0,199,54,CitadelAccess.ID,false);
            var outside = new PortalGunData.Target(999,199,999,CitadelAccess.ID,true);
            require(CitadelAccess.redirect(legal) == legal && CitadelAccess.redirect(outside).equals(legal),
                "Outside coordinates redirect; inside unchanged");
            var diamond = Blocks.DIAMOND_BLOCK.defaultBlockState();
            require(Block.getDrops(diamond,city,home,null).isEmpty(), "No city block loot");
            require(!Block.getDrops(diamond,server.overworld(),server.overworld().getSharedSpawnPos(),null).isEmpty(),
                "Native block loot remains intact");
            Block.popResource(city,home,new ItemStack(Items.DIAMOND));
            require(city.getEntitiesOfClass(ItemEntity.class,new AABB(home).inflate(3)).isEmpty(),
                "Direct block resource drop suppressed");
            ItemEntity item = new ItemEntity(city,.5,199.25,54.5,new ItemStack(Items.IRON_INGOT));
            require(city.addFreshEntity(item) && !item.isRemoved(), "Ordinary ItemEntity spawn preserved");
            item.discard();
            System.out.println("CITADEL_MAP_ACCESS_LOOT_PASS independent dimension, midday, baseline, redirect, loot and item separation");
            verifyPanelAndBed(server, city, home, legal);
            var egg = ForgeRegistries.ITEMS.getValue(new ResourceLocation("rick_technology_addon", "citadel_rick_spawn_egg"));
            require(egg instanceof net.minecraft.world.item.SpawnEggItem spawner && spawner.getType(null) == CitadelResidents.RICK.get(),
                "Debug egg resolves the registered resident entity");
            var resident = CitadelResidents.RICK.get().create(city);
            require(resident != null, "Registered resident entity");
            resident.moveTo(home.getX()+.5, home.getY(), home.getZ()+.5, 0, 0);
            require(city.addFreshEntity(resident), "Resident joins and initializes on the dedicated server");
            try {
                int offers = resident.getOffers().size();
                require(resident.getMaxHealth() == 30 && offers >= 3 && offers <= 4, "Resident attributes and fixed stock");
                require(!resident.save(new net.minecraft.nbt.CompoundTag()), "Resident entity must not persist in world saves");
                System.out.println("CITADEL_RESIDENT_SPAWN_PASS attributes, stable native merchant stock, entity is not saved");
            } finally { resident.discard(); }
            verifyAdmin(server, city);
        }, server);
    }

    public static CompletableFuture<Void> recover(MinecraftServer server) {
        return await(server, () -> CitadelAccess.open(server), 400, "Validated Citadel did not open")
            .thenComposeAsync(ignored -> {
                var witness = server.getWorldPath(LevelResource.ROOT).resolve("citadel-recovery-witness.txt");
                if (Files.exists(witness)) return verifyRestart(server, witness);
                var fixture = new RecoveryFixture(server);
                return fixture.run(witness).whenCompleteAsync((value, failure) -> fixture.close(), server);
            }, server);
    }

    public static CompletableFuture<Void> resumeManual(MinecraftServer server) {
        return verifySealedBatch(server, "MANUAL_RESUME", false);
    }

    public static CompletableFuture<Void> damagedState(MinecraftServer server) {
        return await(server, () -> CitadelRecovery.get(server).status().state() == RecoveryCycle.State.FAILED,
            200, "Malformed recovery record was not sealed").thenRunAsync(() -> {
                var recovery = CitadelRecovery.get(server);
                var status = recovery.status();
                require(!recovery.open() && status.failure().equals("state-data") && status.mayReset(),
                    "Failed state requires explicit admin reset");
                var file = server.getWorldPath(LevelResource.ROOT).resolve("data/rick_technology_addon_citadel_recovery.dat");
                server.overworld().getDataStorage().save();
                try {
                    var raw = net.minecraft.nbt.NbtIo.readCompressed(file.toFile()).getCompound("data");
                    if (Boolean.getBoolean("citadel.probe.legacyTimers")) {
                        require(raw.getInt("schema") == 1 && raw.getInt("remaining") == 21600,
                            "Unsupported schema 1 record was migrated or overwritten");
                        System.out.println("CITADEL_SCHEMA_1_REJECTED original remaining=21600 preserved");
                    } else require("probe-invalid-counter".equals(raw.getString("remaining")), "Failed placeholder overwrote saved evidence");
                } catch (IOException failure) { throw new UncheckedIOException(failure); }
                System.out.println("CITADEL_DAMAGED_STATE_PASS typed rejection, locked admission, original invalid counter retained on save");
            }, server);
    }

    public static CompletableFuture<Void> mapUpgrade(MinecraftServer server, boolean brokenRegion) {
        return verifySealedBatch(server, brokenRegion ? "RETRY_LOCK" : "MAP_UPGRADE", brokenRegion);
    }

    private static CompletableFuture<Void> verifySealedBatch(MinecraftServer server, String check, boolean brokenRegion) {
        var recovery = CitadelRecovery.get(server);
        boolean upgrade = !check.equals("MANUAL_RESUME");
        return await(server, () -> recovery.status().state() != RecoveryCycle.State.UNAVAILABLE && (!upgrade || recovery.allowsInspection()),
            400, "Saved recovery state did not load: " + check)
            .thenComposeAsync(ignored -> {
                var initial = recovery.status();
                require(initial.state() == RecoveryCycle.State.REPAIRING && initial.mayReset() == upgrade && !CitadelAccess.open(server),
                    "Saved batch is sealed; only the slow batch can be accelerated: " + check + " " + initial);
                var player = new ProbePlayer(server.overworld());
                java.util.List<ServerPlayer> online = ObfuscationReflectionHelper.getPrivateValue(PlayerList.class, server.getPlayerList(), "f_11196_");
                int started = server.getTickCount();
                online.add(player);
                return await(server, () -> CitadelAccess.open(server) || recovery.status().state() == RecoveryCycle.State.FAILED,
                    6500, "Saved batch did not reach a terminal state: " + check).thenRunAsync(() -> {
                    var status = recovery.status();
                    if (brokenRegion) {
                        require(!CitadelAccess.open(server) && status.state() == RecoveryCycle.State.FAILED && status.failures() == 3
                            && status.failure().equals("prepare"), "Nonempty truncated region consumes both retries and keeps the city closed: " + status);
                    } else {
                        require(CitadelAccess.open(server) && status.failures() == 0, "Successful batch reopened a clean city: " + check);
                        var city = server.getLevel(CitadelAccess.KEY);
                        require(city.getBlockState(CitadelAccess.HOME.below()).is(Blocks.GLOWSTONE), "Repair keeps the reference baseline: " + check);
                    }
                    System.out.println("CITADEL_" + check + "_PASS ticks=" + (server.getTickCount() - started));
                }, server).whenCompleteAsync((value, failure) -> online.remove(player), server);
            }, server);
    }

    private static CompletableFuture<Void> verifyRestart(MinecraftServer server, Path witness) {
        UUID pet;
        UUID owner;
        try {
            var identities = Files.readAllLines(witness);
            pet = UUID.fromString(identities.get(0));
            owner = UUID.fromString(identities.get(1));
        } catch (IOException error) { throw new UncheckedIOException(error); }
        var city = server.getLevel(CitadelAccess.KEY);
        city.getChunk(0, 3);
        city.getChunk(1, 3);
        long start = city.getGameTime();
        return await(server, () -> city.getGameTime() >= start + 40 && server.overworld().getEntity(pet) != null,
            400, "Destination pet did not load from saved chunks").thenRunAsync(() -> {
            RecoveryFixture.verifyRestoredBlocks(city);
            require(server.overworld().getEntity(pet) instanceof Wolf wolf && owner.equals(wolf.getOwnerUUID())
                && wolf.hasCustomName() && city.getEntity(pet) == null, "Named pet only persists at destination");
            System.out.println("CITADEL_RECOVERY_RESTART_PASS persisted blocks, stable neighboring fluids and exactly one transferred pet");
        }, server);
    }

    private static final class RecoveryFixture {
        private final MinecraftServer server;
        private final ServerLevel city;
        private final CitadelRecovery recovery;
        private final ProbePlayer present;
        private final java.util.List<ServerPlayer> online;
        private static final BlockPos CHEST = new BlockPos(12, 257, 52);
        private static final BlockPos GRAVE = CHEST.east();
        private static final BlockPos SOURCE = new BlockPos(15, 257, 52);
        private static final BlockPos SPREAD = SOURCE.east();
        private final ItemEntity kept;
        private final Wolf pet;
        private final UUID owner = UUID.randomUUID();

        RecoveryFixture(MinecraftServer server) {
            this.server = server;
            city = server.getLevel(CitadelAccess.KEY);
            recovery = CitadelRecovery.get(server);
            present = new ProbePlayer(server.overworld());
            online = ObfuscationReflectionHelper.getPrivateValue(PlayerList.class, server.getPlayerList(), "f_11196_");
            for (BlockPos floor : BlockPos.betweenClosed(14, 256, 51, 18, 256, 53)) {
                require(CitadelMap.baseline(floor).isAir(), "Cross-chunk fixture is outside the built map: " + floor);
                city.setBlock(floor, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
                if (floor.getX() == 14 || floor.getZ() != SOURCE.getZ())
                    city.setBlock(floor.above(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            }
            require(CitadelMap.baseline(CHEST).isAir() && CitadelMap.baseline(GRAVE).isAir(), "Recovery fixture baseline clearance");
            city.setBlock(CHEST, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
            ((ChestBlockEntity) city.getBlockEntity(CHEST)).setItem(0, new ItemStack(Items.DIAMOND, 23));
            var graveBlock = ForgeRegistries.BLOCKS.getValue(new ResourceLocation("gravestone", "gravestone"));
            require(graveBlock != null && graveBlock != Blocks.AIR, "Exact GraveStone mod available");
            city.setBlock(GRAVE, graveBlock.defaultBlockState(), Block.UPDATE_CLIENTS);
            city.setChunkForced(SOURCE.getX() >> 4, SOURCE.getZ() >> 4, true);
            city.setChunkForced(SPREAD.getX() >> 4, SPREAD.getZ() >> 4, true);
            city.setBlock(SOURCE, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
            city.scheduleTick(SOURCE, Fluids.WATER, 5);
            var home = CitadelAccess.HOME;
            kept = new ItemEntity(city, home.getX()+.5, home.getY()+.2, home.getZ()+.5, new ItemStack(Items.IRON_INGOT));
            kept.setUnlimitedLifetime();
            require(city.addFreshEntity(kept), "Ground drop registered");
            pet = EntityType.WOLF.create(city);
            pet.setTame(true);
            pet.setOwnerUUID(owner);
            pet.setCustomName(Component.literal("Citadel fixture owner-priority"));
            pet.moveTo(home.getX()+.5, home.getY(), home.getZ()+.5, 0, 0);
            pet.setNoAi(true);
            require(city.addFreshEntity(pet), "Owned creature registered");
        }

        CompletableFuture<Void> run(Path witness) {
            return await(server, () -> phase(RecoveryCycle.State.GRACE), 250, "Dirty city did not enter grace while empty")
                .thenComposeAsync(ignored -> {
                    require(CitadelAccess.open(server) && !kept.isRemoved(), "Empty server waits and does not delete drops");
                    online.add(present);
                    require(city.getFluidState(SOURCE).isSource(), "Water source is present");
                    city.getFluidState(SOURCE).tick(city, SOURCE);
                    require(!city.getFluidState(SPREAD).isEmpty(), "Vanilla fluid tick reaches across a loaded chunk boundary");
                    System.out.println("CITADEL_RECOVERY_FIXTURE_READY native fluid tick crossed chunk boundary; clock resumed");
                    return CompletableFuture.completedFuture(null);
                }, server).thenComposeAsync(ignored -> await(server, () -> phase(RecoveryCycle.State.PROTECTION), 6200,
                    "180 active seconds did not reach GraveStone/item protection"), server)
                .thenComposeAsync(ignored -> {
                    require(!kept.isRemoved() && city.getBlockEntity(CHEST) instanceof ChestBlockEntity, "Protection preserves ground and block inventory");
                    System.out.println("CITADEL_PROTECTION_ENTRY_PASS persisted GraveStone and unlimited items delayed automatic recovery");
                    kept.discard();
                    long start = city.getGameTime();
                    return await(server, () -> city.getGameTime() >= start + 10, 100, "Grave-only fixture did not tick");
                }, server).thenComposeAsync(ignored -> {
                    require(phase(RecoveryCycle.State.PROTECTION), "Exact GraveStone protects without ground items");
                    city.setBlock(GRAVE, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    return await(server, () -> phase(RecoveryCycle.State.REPAIRING) && !CitadelAccess.open(server), 400,
                        "Removing protected items should start repair immediately");
                }, server).thenComposeAsync(ignored -> {
                    require(!CitadelAccess.admits(present, CitadelAccess.KEY), "Repair vetoes non-administrator entry");
                    require(!panel(present, "green_portal_gun", 0, 199, 54).dimension().equals(CitadelAccess.ID), "Repair rejects saved normal panel target");
                    return await(server, () -> phase(RecoveryCycle.State.OPEN) || phase(RecoveryCycle.State.FAILED), 6600,
                        "Repair did not reach a terminal phase");
                }, server).thenComposeAsync(ignored -> {
                    require(phase(RecoveryCycle.State.OPEN), "Recovery failed: " + recovery.status());
                    long start = city.getGameTime();
                    return await(server, () -> city.getGameTime() >= start + 40, 160, "Restored world did not tick");
                }, server).thenRunAsync(() -> {
                    verifyRestoredBlocks(city);
                    require(city.getEntitiesOfClass(ItemEntity.class, new AABB(CHEST).inflate(8)).isEmpty(), "No inventory spilled");
                    Wolf returned = server.overworld().getEntity(pet.getUUID()) instanceof Wolf wolf ? wolf : null;
                    require(returned != null && owner.equals(returned.getOwnerUUID()) && returned.hasCustomName() && pet.isRemoved(), "Named pet takes owner fallback rather than deletion");
                    try { Files.writeString(witness, pet.getUUID() + "\n" + owner + "\n"); }
                    catch (IOException error) { throw new UncheckedIOException(error); }
                    System.out.println("CITADEL_RECOVERY_WORLD_PASS sparse cleanup, cross-chunk water, no spill, named owned fallback, portal lockdown");
                }, server);
        }

        private static void verifyRestoredBlocks(ServerLevel city) {
            require(city.isEmptyBlock(CHEST) && city.getBlockEntity(CHEST) == null && city.isEmptyBlock(GRAVE), "Container and grave baseline restored");
            require(city.getFluidState(SOURCE).isEmpty() && city.getFluidState(SPREAD).isEmpty(), "Source and adjacent flowing water removed");
        }

        private boolean phase(RecoveryCycle.State state) { return recovery.status().state() == state; }

        private void close() {
            online.remove(present);
            city.setChunkForced(SOURCE.getX() >> 4, SOURCE.getZ() >> 4, false);
            city.setChunkForced(SPREAD.getX() >> 4, SPREAD.getZ() >> 4, false);
        }
    }

    private static void verifyPanelAndBed(MinecraftServer server, ServerLevel city, BlockPos home, PortalGunData.Target legal) {
        var player = new ProbePlayer(server.overworld());
        for (String gun : new String[]{"green_portal_gun", "yellow_portal_gun"}) {
            require(panel(player, gun, 10_000, 50_000, -10_000).equals(legal), gun + " native panel accepts city and bounds outside input");
        }
        var cityPlayer = new ProbePlayer(city);
        var head = home;
        var foot = head.north();
        var bed = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.PART, BedPart.FOOT).setValue(BedBlock.FACING, Direction.SOUTH);
        var originalFoot = city.getBlockState(foot);
        var originalHead = city.getBlockState(head);
        var originalClearance = city.getBlockState(foot.above());
        city.setBlock(foot.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        city.setBlock(foot, bed, Block.UPDATE_CLIENTS);
        city.setBlock(head, bed.setValue(BedBlock.PART, BedPart.HEAD), Block.UPDATE_CLIENTS);
        Map<UUID, ServerPlayer> byUuid = ObfuscationReflectionHelper.getPrivateValue(PlayerList.class, server.getPlayerList(), "f_11197_");
        byUuid.put(cityPlayer.getUUID(), cityPlayer);
        try {
            cityPlayer.setPos(head.getX()+0.5,head.getY(),head.getZ()+0.5);
            var result = cityPlayer.startSleepInBed(head);
            var saved = CitadelRespawns.bed(EntityIdentity.data(cityPlayer));
            require(saved != null && !cityPlayer.isSleeping(), "City fixed-noon bed binds without sleep/time skip: " + result
                + ", live spawn=" + cityPlayer.getRespawnPosition() + ", state=" + city.getBlockState(head));
        } finally {
            byUuid.remove(cityPlayer.getUUID(), cityPlayer);
            city.setBlock(head, originalHead, Block.UPDATE_CLIENTS);
            city.setBlock(foot, originalFoot, Block.UPDATE_CLIENTS);
            city.setBlock(foot.above(), originalClearance, Block.UPDATE_CLIENTS);
        }
        System.out.println("CITADEL_NATIVE_PANEL_BED_PASS yellow/green with no upgrade module, native panel redirected, daytime bed bound");
    }

    private static PortalGunData.Target panel(ServerPlayer player, String gun, int x, int y, int z) {
        var item = ForgeRegistries.ITEMS.getValue(new ResourceLocation("rick_technology", gun));
        require(item != null, "Missing registered gun " + gun);
        var stack = new ItemStack(item);
        player.setItemInHand(InteractionHand.MAIN_HAND,stack);
        var previous = PlayerPortalTarget.target(player, player.level().dimension().location());
        player.containerMenu = new PortalGunMenu(1, player.getInventory(), InteractionHand.MAIN_HAND, previous, 3);
        ModNetworking.setTarget(new SetPortalTargetPayload(InteractionHand.MAIN_HAND,x,y,z,CitadelAccess.ID,false,3,player.containerMenu.containerId,false),player);
        return PlayerPortalTarget.target(player, player.level().dimension().location());
    }

    private static void verifyAdmin(MinecraftServer server, ServerLevel city) {
        var administrator = new ProbePlayer(server.overworld(), true);
        var gun = ForgeRegistries.ITEMS.getValue(new ResourceLocation("rick_technology", "green_portal_gun"));
        require(gun != null, "Admin holds a registered green gun");
        administrator.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(gun));
        var menu = new PortalGunMenu(46, administrator.getInventory(), InteractionHand.MAIN_HAND,
            PlayerPortalTarget.target(administrator, administrator.level().dimension().location()), 3);
        administrator.containerMenu = menu;
        Map<UUID, ServerPlayer> byUuid = ObfuscationReflectionHelper.getPrivateValue(PlayerList.class, server.getPlayerList(), "f_11197_");
        byUuid.put(administrator.getUUID(), administrator);
        var session = CitadelAdmin.session(menu);
        var recovery = CitadelRecovery.get(server);
        try {
            session.synchronize(administrator, menu);
            CitadelAdmin.Status initial = ObfuscationReflectionHelper.getPrivateValue(CitadelAdmin.Session.class, session, "sent");
            require(initial != null && initial.resettable(), "An empty open city exposes the administrator action");
            var arm = new CitadelAdmin.Reset(menu.containerId, initial.session(), initial.revision(), false);
            var confirm = new CitadelAdmin.Reset(menu.containerId, initial.session(), initial.revision(), true);
            long unchanged = recovery.status().revision();
            administrator.administrator = false;
            try {
                CitadelAdmin.request(arm, administrator);
                CitadelAdmin.request(confirm, administrator);
                require(recovery.open() && recovery.status().revision() == unchanged, "Ordinary player cannot arm or confirm a valid admin session");
            } finally { administrator.administrator = true; }
            CitadelAdmin.request(confirm, administrator);
            require(recovery.open(), "Confirm without first click has no effect");
            CitadelAdmin.request(arm, administrator);
            var occupant = new ProbePlayer(city);
            var home = CitadelAccess.HOME;
            occupant.moveTo(home.getX()+.5, home.getY(), home.getZ()+.5, 0, 0);
            city.addNewPlayer(occupant);
            try {
                session.synchronize(administrator, menu);
                require(!recovery.status().mayReset(), "Occupancy disables manual reset on server");
            } finally {
                city.removePlayerImmediately(occupant, Entity.RemovalReason.DISCARDED);
            }
            CitadelAdmin.request(confirm, administrator);
            require(recovery.open(), "Stale confirmation after an occupancy change has no effect");
            long revision = recovery.status().revision();
            CitadelAdmin.request(new CitadelAdmin.Reset(menu.containerId, initial.session(), revision, false), administrator);
            CitadelAdmin.request(new CitadelAdmin.Reset(menu.containerId, initial.session(), revision, true), administrator);
            require(!recovery.open() && !recovery.allowsInspection(), "Fresh two-step confirmation starts sealed full reset");
            System.out.println("CITADEL_ADMIN_CONFIRM_PASS registered administrator, occupancy, stale revision, fresh double confirmation");
        } finally { byUuid.remove(administrator.getUUID(), administrator); }
    }

    public static CompletableFuture<Void> await(MinecraftServer server, BooleanSupplier ready, int attempts, String error) {
        if (ready.getAsBoolean()) return CompletableFuture.completedFuture(null);
        if (attempts == 0) return CompletableFuture.failedFuture(new AssertionError(error));
        return CompletableFuture.completedFuture(null).thenComposeAsync(ignored -> await(server, ready, attempts - 1, error),
            CompletableFuture.delayedExecutor(50, TimeUnit.MILLISECONDS, server));
    }

    static final class ProbePlayer extends ServerPlayer {
        private boolean administrator;
        ProbePlayer(ServerLevel level) { this(level, false); }
        ProbePlayer(ServerLevel level, boolean administrator) {
            super(level.getServer(),level,new GameProfile(UUID.randomUUID(),"CitadelProbe"));
            this.administrator = administrator;
            var transport = new Connection(PacketFlow.SERVERBOUND) {
                @Override public void send(Packet<?> packet) {}
                @Override public void send(Packet<?> packet, PacketSendListener listener) {}
            };
            connection = new ServerGamePacketListenerImpl(level.getServer(), transport, this) {
                @Override public void send(Packet<?> packet) {}
                @Override public void send(Packet<?> packet, PacketSendListener listener) {}
            };
        }
        @Override public int getPermissionLevel() { return administrator ? 4 : 0; }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
