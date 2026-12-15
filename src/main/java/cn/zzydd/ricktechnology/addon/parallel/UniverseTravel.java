package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.server.EmergencyService;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import java.util.*;
import java.util.function.*;

/** Target selection remains the native draft/setTarget/fire flow. A discovery address is only an intent.
 * Linked: ModNetworkingMixin, NativePortalEvents, SelectionService.newIntent, UniverseRuntime,
 * UniverseNetwork.SEARCH and UniverseScreen target selection;
 * ModuleStore.interdimensionalAnchor owns the per-gun physical module authorization.
 * 【主附属】只在本体实际开门已通过资源检查后解析发现意图，原生门对负责收费。 */
public final class UniverseTravel {
    private static final String NS = "rick_technology_addon";
    private static final Map<UUID, Long> EPOCHS = new HashMap<>();
    private static final Map<ItemStack, Shot> PENDING = new IdentityHashMap<>();
    private record Shot(ServerPlayer player, long epoch, PortalGunData.Target target) {}
    private static final Set<String> REJECTIONS=Set.of("INVALID_ADDRESS","YELLOW_ONLY","MISSING","BORDER",
        "BLOCKED","STOPPING","WAITING_STORAGE","DISK_LIMIT","DISK_READ_FAILED","UNIVERSE_LIMIT",
        "PREPARATION_FAILED","MODULE_REQUIRED","UNVISITED","UNIVERSE_NOT_AVAILABLE","UNIVERSE_STOPPING");
    private UniverseTravel() {}

    /** Physical module gate for discovery and targeting. Retention and deletion never call it. */
    public static boolean capable(ItemStack gun) { return ModuleStore.interdimensionalAnchor(gun); }
    /** While residing in a registered parallel universe, removal takes effect on returning home.
     * Current location is the authority; no remembered grants, tick scan or migration is needed. */
    public static boolean capable(Player player,ItemStack gun) {
        return ModuleStore.supported(gun)&&(capable(gun)||resident(player));
    }
    private static boolean resident(Player player) {
        if(player==null)return false;
        if(!(player.level() instanceof ServerLevel level))
            return player.level().isClientSide&&isParallel(player.level().dimension().location());
        UUID id=WorldMountAdapter.id(level);
        if(id==null||!WorldMountAdapter.owns(level))return false;
        var entry=UniverseCatalog.get(level.getServer()).get(id);
        return entry!=null&&entry.exists();
    }
    public static boolean tierAllows(ItemStack stack,UniverseCatalog.Kind kind) {
        return stack.getItem() instanceof PortalGunItem gun&&gun.tier()!=PortalGunTier.PROTOTYPE
            &&(kind!=UniverseCatalog.Kind.DIFFERENT_SEED||gun.tier()==PortalGunTier.EVIL_MORTY);
    }
    /** One policy for panel/history, address search, dynamic targets and asynchronous resume.
     * Catalog metadata is sufficient; checking an address never mounts its world. */
    public static String accessError(ItemStack stack,ResourceLocation dimension,UniverseCatalog catalog) {
        String error = accessError(stack,dimension,catalog,capable(stack));
        if (error != null) return error;
        return childNeedsVisit(dimension) ? "UNVISITED" : null;
    }
    public static String accessError(Player player,ItemStack stack,ResourceLocation dimension,UniverseCatalog catalog) {
        String error = accessError(stack,dimension,catalog,capable(player,stack));
        if (error != null) return error;
        return childNeedsVisit(dimension) && (player == null
            || !catalog.hasVisited(player.getUUID(), WorldMountAdapter.id(dimension), UniverseDimension.of(dimension)))
            ? "UNVISITED" : null;
    }
    /** Discovery/known addresses bootstrap overworld entry; neither reveals or prepares an unvisited child. */
    private static boolean childNeedsVisit(ResourceLocation dimension) {
        return isParallel(dimension) && UniverseDimension.of(dimension) != UniverseDimension.OVERWORLD;
    }
    private static String accessError(ItemStack stack,ResourceLocation dimension,UniverseCatalog catalog,boolean ability) {
        if(!isDiscovery(dimension)&&!isParallel(dimension))return null;
        if(!ability)return "MODULE_REQUIRED";
        var kind=isDiscovery(dimension)?(dimension.getPath().startsWith("discover/different/")
            ?UniverseCatalog.Kind.DIFFERENT_SEED:UniverseCatalog.Kind.SAME_SEED_FRESH)
            :catalog.forDimension(dimension).map(UniverseCatalog.Entry::kind).orElse(null);
        if(kind==null)return "MISSING";
        return tierAllows(stack,kind)?null:"YELLOW_ONLY";
    }
    /** Selection only: a denied draft must not mutate native target data or play firing effects. */
    public static boolean select(ServerPlayer player,ItemStack stack,ResourceLocation dimension) {
        if(!isDiscovery(dimension)&&!isParallel(dimension))return true;
        String error=accessError(player,stack,dimension,UniverseCatalog.get(player.server));
        if(error==null)return true;
        cn.zzydd.ricktechnology.addon.Diagnostics.debug("UNIVERSE_TARGET_REJECTED","owner",player.getUUID(),"reason",error,"dimension",dimension);
        UniverseRuntime.notify(player,net.minecraft.network.chat.Component.translatable(
            "message.rick_technology_addon.universe."+error.toLowerCase(Locale.ROOT)),false);
        return false;
    }
    public static ResourceLocation discovery(boolean different) {
        return new ResourceLocation(NS, "discover/" + (different ? "different/" : "same/") + UUID.randomUUID());
    }
    /** The editor stores a normalized seed on an intention token; only open() allocates a world. */
    public static ResourceLocation discovery(String input) {
        var seed = net.minecraft.world.level.levelgen.WorldOptions.parseSeed(input);
        ResourceLocation token = discovery(true);
        return seed.isEmpty() ? token : new ResourceLocation(NS, token.getPath() + "/" + seed.getAsLong());
    }
    private static java.util.OptionalLong requestedSeed(ResourceLocation dimension) {
        String[] parts = dimension.getPath().split("/", -1);
        return parts.length == 4 ? java.util.OptionalLong.of(Long.parseLong(parts[3])) : java.util.OptionalLong.empty();
    }
    public static boolean isDiscovery(ResourceLocation dimension) {
        return dimension.getNamespace().equals(NS) && dimension.getPath().startsWith("discover/");
    }
    public static boolean isParallel(ResourceLocation dimension) { return WorldMountAdapter.id(dimension) != null; }
    public static void newIntent(ServerPlayer player) {
        EPOCHS.merge(player.getUUID(), 1L, Long::sum);
    }
    public static void forget(ServerPlayer player) {
        EPOCHS.remove(player.getUUID()); PENDING.entrySet().removeIf(e -> e.getValue().player() == player);
    }
    public static void clear() { EPOCHS.clear(); PENDING.clear(); }

    /** Phase changes only; no tick polling or messages from an obsolete target selection. */
    public static void preparation(UUID id, String phase) {
        for (Shot shot : PENDING.values()) {
            if (!id.equals(WorldMountAdapter.id(shot.target().dimension()))) continue;
            if (EPOCHS.getOrDefault(shot.player().getUUID(), 0L) != shot.epoch()) continue;
            shot.player().displayClientMessage(net.minecraft.network.chat.Component.translatable(
                "message.rick_technology_addon.universe.progress." + phase), true);
        }
    }

    public static PortalPairService.OpenResult open(ServerPlayer player, ItemStack stack, PortalGunData.Target requested,
            InteractionHand hand, Consumer<Boolean> callback,
            BiFunction<PortalGunData.Target, Consumer<Boolean>, PortalPairService.OpenResult> nativeOpen) {
        if (!isDiscovery(requested.dimension()) && !isParallel(requested.dimension())) return nativeOpen.apply(requested, callback);
        if (EmergencyService.isActive(stack)) return nativeOpen.apply(requested, callback);
        UniverseRuntime runtime = UniverseRuntime.get(player.server);
        String error=accessError(player,stack,requested.dimension(),runtime.catalog());
        if (error!=null) {
            runtime.reject(player, stack, error);
            return PortalPairService.OpenResult.FAILED;
        }
        boolean yellowRoute = UniverseBorders.yellow(stack)
            && !cn.zzydd.ricktechnology.addon.server.SelectionService.isEntityShot(stack);
        PortalGunData.Target target = requested;
        Shot active=null;
        try {
            if (isDiscovery(requested.dimension())) {
                if (!validDiscovery(requested.dimension())) throw new IllegalArgumentException("INVALID_ADDRESS");
                boolean different = requested.dimension().getPath().startsWith("discover/different/");
                if (!(stack.getItem() instanceof PortalGunItem gun) || different && gun.tier() != PortalGunTier.EVIL_MORTY)
                    throw new IllegalArgumentException("YELLOW_ONLY");
                var options = AddonConfig.universe();
                var random = player.getRandom();
                UniverseCatalog.Kind kind = different ? UniverseCatalog.Kind.DIFFERENT_SEED :
                    random.nextDouble() < options.mirrorChance() ? UniverseCatalog.Kind.MIRROR : UniverseCatalog.Kind.SAME_SEED_FRESH;
                long seed = different ? requestedSeed(requested.dimension()).orElseGet(random::nextLong) : player.server.overworld().getSeed();
                var themes = UniverseCatalog.Theme.values();
                var entry = runtime.create(player, requested.dimension(), kind, seed, themes[random.nextInt(themes.length)],
                    requested.x(), requested.z(), yellowRoute);
                target = new PortalGunData.Target(requested.x(), requested.y(), requested.z(), entry.dimension(), requested.horizontal());
                // Persist the resolved identity before asynchronous preparation; retries never re-roll.
                PlayerPortalTarget.save(player, target, PlayerPortalTarget.distance(player));
            }
            UUID id = WorldMountAdapter.id(target.dimension());
            runtime.validate(player, id, UniverseDimension.of(target.dimension()), target.x(), target.z(), yellowRoute);
            runtime.entryPoint(id, new ChunkPos(target.x() >> 4, target.z() >> 4));
            Shot shot = new Shot(player, EPOCHS.getOrDefault(player.getUUID(), 0L), target);
            active=shot;
            PENDING.put(stack, shot);
            PortalPairService.OpenResult result = nativeOpen.apply(target, success -> {
                if (PENDING.remove(stack, shot)) {
                    if (!success && EPOCHS.getOrDefault(player.getUUID(), 0L) == shot.epoch()) runtime.reject(player, stack, "PREPARATION_FAILED");
                    callback.accept(success);
                }
            });
            if (result != PortalPairService.OpenResult.PREPARING) PENDING.remove(stack, shot);
            return result;
        } catch (IllegalArgumentException | IllegalStateException rejected) {
            if(active!=null)PENDING.remove(stack,active);
            String reason=rejected.getMessage();
            if(reason==null||!REJECTIONS.contains(reason)) {
                cn.zzydd.ricktechnology.addon.Diagnostics.error("UNIVERSE_OPEN_FAILED",rejected,
                    "owner",player.getUUID(),"dimension",target.dimension());
                reason="PREPARATION_FAILED";
            }
            runtime.reject(player,stack,reason);
            return PortalPairService.OpenResult.FAILED;
        } catch(RuntimeException failure) {
            if(active!=null)PENDING.remove(stack,active);
            var id=WorldMountAdapter.id(target.dimension());
            var child=UniverseDimension.of(target.dimension());
            var level=id==null||child==null?null:runtime.level(id,child);
            var typed=ParallelChunkUnavailable.find(failure,level);
            if(typed!=null) {
                if(!typed.expected())cn.zzydd.ricktechnology.addon.Diagnostics.error("UNIVERSE_OPEN_CHUNK_FAILED",
                    failure,"owner",player.getUUID(),"dimension",target.dimension());
                runtime.reject(player,stack,"PREPARATION_FAILED");
                return PortalPairService.OpenResult.FAILED;
            }
            cn.zzydd.ricktechnology.addon.Diagnostics.error("UNIVERSE_OPEN_UNEXPECTED",failure,
                "owner",player.getUUID(),"dimension",target.dimension());
            throw failure;
        }
    }
    public static PortalGunData.Target asyncTarget(ItemStack stack, PortalGunData.Target original) {
        Shot shot = PENDING.get(stack);
        if (shot == null) return original;
        var entry = UniverseCatalog.get(shot.player().server).forDimension(shot.target().dimension()).orElse(null);
        var mounted = shot.player().server.getLevel(net.minecraft.resources.ResourceKey.create(
            net.minecraft.core.registries.Registries.DIMENSION,shot.target().dimension()));
        if (EPOCHS.getOrDefault(shot.player().getUUID(), 0L) != shot.epoch() || entry == null || !entry.exists() || entry.blocked()
                || mounted!=null&&ParallelRecovery.recovering(mounted)
                || entry.state() == UniverseCatalog.State.DRAINING || entry.state() == UniverseCatalog.State.FAILED
                || accessError(shot.player(),stack,shot.target().dimension(),UniverseCatalog.get(shot.player().server))!=null)
            return new PortalGunData.Target(0, 0, 0, new ResourceLocation(NS, "canceled"), false);
        return original;
    }
    private static boolean validDiscovery(ResourceLocation dimension) {
        String[] parts = dimension.getPath().split("/", -1);
        if (parts.length != 3 && parts.length != 4 || (!parts[1].equals("same") && !parts[1].equals("different"))) return false;
        if (parts.length == 4 && !parts[1].equals("different")) return false;
        try { UUID.fromString(parts[2]); requestedSeed(dimension); return true; } catch (IllegalArgumentException ignored) { return false; }
    }
}
