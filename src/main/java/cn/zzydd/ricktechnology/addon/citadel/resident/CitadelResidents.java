package cn.zzydd.ricktechnology.addon.citadel.resident;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.config.CitadelOptions;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.function.ToIntBiFunction;

public final class CitadelResidents {
    private static final String ID = RickTechnologyAddon.ID;
    private static final int[] FLOOR_OFFSETS = {0, 1, -1, 2, -2};
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, ID);
    private static final DeferredRegister<Item> DEBUG_ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, ID);
    public static final RegistryObject<EntityType<CitadelResident>> RICK = TYPES.register("citadel_rick", () ->
        EntityType.Builder.of(CitadelResident::new, MobCategory.MISC).sized(.6F, 1.8F).noSave().clientTrackingRange(8)
            .updateInterval(1).build(ID + ":citadel_rick"));
    static final RegistryObject<EntityType<ResidentDoor>> DOOR = TYPES.register("citadel_resident_door", () ->
        EntityType.Builder.of(ResidentDoor::new, MobCategory.MISC).sized(2.5F, 2.5F).noSave().noSummon().clientTrackingRange(8)
            .updateInterval(20).build(ID + ":citadel_resident_door"));
    static final RegistryObject<EntityType<ResidentShot>> SHOT = TYPES.register("citadel_resident_shot", () ->
        EntityType.Builder.of(ResidentShot::new, MobCategory.MISC).sized(.125F, .125F).noSave().noSummon().clientTrackingRange(8)
            .updateInterval(1).build(ID + ":citadel_resident_shot"));
    private static final RegistryObject<ForgeSpawnEggItem> DEBUG_EGG = DEBUG_ITEMS.register("citadel_rick_spawn_egg", () ->
        new ForgeSpawnEggItem(RICK, 0xDFE7F0, 0xA6CBD9, new Item.Properties()));

    private static ResourceKey<Level> city;
    private static ToIntBiFunction<ServerLevel, BlockPos> districtAt = (level, position) -> -1;
    private static Predicate<ServerLevel> open = level -> false;
    private static BiFunction<CitadelResident, ServerPlayer, InteractionResult> trade = (rick, player) -> InteractionResult.PASS;
    private static final Map<ServerLevel, Set<CitadelResident>> POPULATION = new HashMap<>();
    private static final Map<ServerLevel, Set<Entity>> EFFECTS = new HashMap<>();
    private static final Map<ServerLevel, Integer> CURSORS = new HashMap<>();

    private CitadelResidents() {}

    public static void register(IEventBus modBus) {
        TYPES.register(modBus);
        DEBUG_ITEMS.register(modBus);
        modBus.addListener(CitadelResidents::attributes);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, CitadelResidents::join);
        MinecraftForge.EVENT_BUS.addListener(CitadelResidents::leave);
        MinecraftForge.EVENT_BUS.addListener(CitadelResidents::unload);
        MinecraftForge.EVENT_BUS.addListener(CitadelResidents::unloadChunk);
        MinecraftForge.EVENT_BUS.addListener(CitadelResidents::tick);
        MinecraftForge.EVENT_BUS.addListener(FieldResidents::tick);
        MinecraftForge.EVENT_BUS.addListener(FieldResidents::changedDimension);
        MinecraftForge.EVENT_BUS.addListener(FieldPassage::tick);
        MinecraftForge.EVENT_BUS.addListener(FieldPassage::stop);
    }

    public static void bind(ResourceKey<Level> dimension, ToIntBiFunction<ServerLevel, BlockPos> districts,
                            Predicate<ServerLevel> isOpen, BiFunction<CitadelResident, ServerPlayer, InteractionResult> interaction) {
        city = dimension;
        districtAt = districts;
        open = isOpen;
        trade = interaction;
    }

    private static void attributes(EntityAttributeCreationEvent event) {
        event.put(RICK.get(), CitadelResident.createMobAttributes().add(Attributes.MAX_HEALTH, 30)
            .add(Attributes.MOVEMENT_SPEED, .28).add(Attributes.ATTACK_DAMAGE, 2).add(Attributes.FOLLOW_RANGE, 32).build());
    }

    static boolean inCity(ServerLevel level) { return level.dimension().equals(city); }
    static boolean open(ServerLevel level) { return inCity(level) && open.test(level); }
    static int district(ServerLevel level, BlockPos position) { return inCity(level) ? districtAt.applyAsInt(level, position) : -1; }
    static InteractionResult trade(CitadelResident rick, ServerPlayer player) { return trade.apply(rick, player); }

    public static void clear(ServerLevel level) {
        for (CitadelResident resident : Set.copyOf(POPULATION.getOrDefault(level, Set.of()))) resident.discard();
        for (Entity effect : Set.copyOf(EFFECTS.getOrDefault(level, Set.of()))) effect.discard();
    }

    static void refreshThreats(ServerLevel level, UUID player, long now) {
        for (var entry : POPULATION.entrySet()) {
            if (entry.getKey().getServer() != level.getServer()) continue;
            for (CitadelResident resident : entry.getValue()) resident.security.refresh(player, now);
        }
    }

    private static void join(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Entity entity = event.getEntity();
        if (entity instanceof cn.zzydd.mcmod.rick_technology.portal.PortalEntity portal && portal.isPersonalPassage()) {
            FieldPassage.track(level,portal);
            return;
        }
        if (!(entity instanceof CitadelResident || entity instanceof ResidentDoor || entity instanceof ResidentShot)) return;
        if (event.loadedFromDisk()) {
            event.setCanceled(true);
            return;
        }
        if (entity instanceof CitadelResident rick) {
            rick.born(level);
            if (rick.fieldGroup != null) rick.fieldGroup.resident = rick;
            POPULATION.computeIfAbsent(level, key -> new LinkedHashSet<>()).add(rick);
        } else EFFECTS.computeIfAbsent(level, key -> new LinkedHashSet<>()).add(entity);
    }

    private static void leave(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (event.getEntity() instanceof CitadelResident rick) {
            var residents = POPULATION.get(level);
            if (residents != null) residents.remove(rick);
            rick.closeTrade();
            if (rick.getRemovalReason() != Entity.RemovalReason.CHANGED_DIMENSION) FieldResidents.removed(rick);
        } else if (event.getEntity() instanceof ResidentDoor || event.getEntity() instanceof ResidentShot) {
            var effects = EFFECTS.get(level);
            if (effects != null) effects.remove(event.getEntity());
        }
    }

    private static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            var residents = POPULATION.remove(level);
            if (residents != null) residents.forEach(FieldResidents::removed);
            EFFECTS.remove(level);
            CURSORS.remove(level);
        }
    }

    private static void unloadChunk(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        ChunkPos chunk = event.getChunk().getPos();
        for (CitadelResident resident : Set.copyOf(POPULATION.getOrDefault(level, Set.of()))) {
            if (resident.chunkPosition().equals(chunk)) resident.discard();
        }
        for (Entity effect : Set.copyOf(EFFECTS.getOrDefault(level, Set.of()))) {
            if (effect.chunkPosition().equals(chunk)) effect.discard();
        }
    }

    private static void tick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)
            || level.getGameTime() % 20 != 0) return;
        var tracked = POPULATION.get(level);
        if (tracked != null) for (CitadelResident resident : Set.copyOf(tracked)) {
            if (level.getChunkSource().getChunkNow(resident.chunkPosition().x, resident.chunkPosition().z) == null) resident.discard();
            else resident.security.expire(ResidentSecurity.now(level));
        }
        if (!inCity(level) || level.getGameTime() % 100 != 0 || level.players().isEmpty() || !open(level)) return;
        var players = level.players();
        int start = CURSORS.getOrDefault(level, 0) % players.size();
        var residents = POPULATION.computeIfAbsent(level, key -> new LinkedHashSet<>());
        residents.removeIf(CitadelResident::isRemoved);
        int[] counts = new int[4];
        int cityPopulation = 0;
        for (CitadelResident rick : residents) {
            if (rick.isFieldResident()) continue;
            cityPopulation++;
            int district = rick.populationDistrict(level);
            if (district >= 0 && district < counts.length) counts[district]++;
        }
        int cap = AddonConfig.citadel().capPerDome();
        int checked = Math.min(8, players.size());
        for (int offset = 0; offset < checked && cityPopulation < cap * 4; offset++) {
            int index = (start + offset) % players.size();
            ServerPlayer player = players.get(index);
            if (!player.isAlive() || player.isSpectator()) continue;
            int district = district(level, player.blockPosition());
            if (district < 0 || district >= counts.length || counts[district] >= cap) continue;
            if (counts[district] >= CitadelOptions.MINIMUM_RESIDENTS
                && (level.getGameTime() % 400 != 0 || level.getRandom().nextInt(switch (district) {
                    case 0 -> 2; case 2 -> 4; default -> 3;
                }) != 0)) continue;
            CURSORS.put(level, (index + 1) % players.size());
            spawnNear(level, player, district, null);
            return;
        }
        CURSORS.put(level, (start + checked) % players.size());
    }

    static CitadelResident spawnNear(ServerLevel level, ServerPlayer player, int district, UUID fieldOrigin) {
        var random = level.getRandom();
        BlockPos origin = player.blockPosition();
        CitadelResident rick = null;
        int searches = 0;
        for (int attempt = 0; attempt < 12; attempt++) {
            int dx = random.nextInt(21) - 10, dz = random.nextInt(21) - 10;
            if (dx * dx + dz * dz < 20 || dx * dx + dz * dz > 110) continue;
            for (int dy : FLOOR_OFFSETS) {
                BlockPos feet = origin.offset(dx, dy, dz);
                double distance = Vec3.atBottomCenterOf(feet).distanceToSqr(player.position());
                if (distance < 25 || distance > 100 || district(level, feet) != district || !ResidentFooting.standable(level, feet)) continue;
                if (rick == null) rick = RICK.get().create(level);
                if (rick == null) return null;
                rick.fieldOrigin = fieldOrigin;
                rick.moveTo(feet.getX() + .5, feet.getY(), feet.getZ() + .5, random.nextFloat() * 360, 0);
                rick.setOnGround(true);
                Path path = ResidentFooting.path(level, rick, origin, 1);
                if (!ResidentFooting.legalPath(level, path, district) || path.getNodeCount() < 3) {
                    if (++searches >= 4) return null;
                    continue;
                }
                BlockPos exit = path.getNodePos(2);
                if (!level.addFreshEntity(rick)) {
                    var tracked = POPULATION.get(level);
                    if (tracked != null) tracked.remove(rick);
                    return null;
                }
                if (!rick.arrive(level, feet, exit)) {
                    rick.discard();
                    return null;
                }
                Diagnostics.debug("CITADEL_RESIDENT_SPAWN", "resident", rick.getUUID(), "district", district, "at", feet);
                return rick;
            }
        }
        return null;
    }
}
