package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.server.EmergencyService;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradePower;
import cn.zzydd.ricktechnology.addon.weapon.PortalWeaponService;
import cn.zzydd.ricktechnology.addon.portal.PortalHooks;
import cn.zzydd.mcmod.rick_technology.api.PortalFire;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle;
import cn.zzydd.ricktechnology.addon.server.SelectionService;
import cn.zzydd.ricktechnology.addon.Diagnostics;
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
    // 仅活跃准备保留这个对象。按对象而非坐标比较，上一发迟到的回调不能移除同址新请求。
    private static final class Shot {
        private final ServerPlayer player;
        private final long epoch;
        private final PortalGunData.Target target;
        private PortalLifecycle.Requested request;
        Shot(ServerPlayer player, long epoch, PortalGunData.Target target) {
            this.player=player; this.epoch=epoch; this.target=target;
        }
        ServerPlayer player() { return player; }
        long epoch() { return epoch; }
        PortalGunData.Target target() { return target; }
        void release() {
            if (request != null) UniverseCatalog.get(player.server).releaseOpening(WorldMountAdapter.id(target.dimension()), request.id);
        }
        boolean canReport(PortalFire.Route route) {
            if (!route.current() || route.hasFeedback() || EPOCHS.getOrDefault(player.getUUID(),0L)!=epoch
                    || route.source instanceof SelectionService.Shot selected && selected.hasPingFailure()) return false;
            var result=request==null?null:request.finished();
            // Never turn a native resource loss, interference or stale departure into a universe failure.
            return result==null || result.reason==PortalFire.Reason.DENIED || result.reason==PortalFire.Reason.FAILED
                || result.reason==PortalFire.Reason.PREPARATION_FAILED;
        }
    }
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
        EPOCHS.remove(player.getUUID());
        PENDING.values().removeIf(shot -> {
            if (shot.player() != player) return false;
            shot.release();
            return true;
        });
    }
    public static void clear() { EPOCHS.clear(); PENDING.clear(); }

    /** 不论目标来自纸条、收藏、查号还是旧枪，最终只看真实 UUID 的结算状态。 */
    private static boolean affordable(ServerPlayer player, ItemStack gun, int uses, boolean emergency) {
        if (uses == 1) return true;
        if (emergency || PortalWeaponService.mode(gun)) {
            UniverseRuntime.get(player.server).reject(player, gun, "OPENING_ORDINARY");
            return false;
        }
        if (UpgradePower.canPayForShot(gun, uses)) return true;
        UniverseRuntime.get(player.server).rejectPrice(player, gun, uses);
        return false;
    }

    /** Requested 是原生入口的唯一代次。先到的冷请求独占首门，其余发射待成功或撤销后重报。 */
    public static boolean reserveOpening(PortalLifecycle.Requested request, PortalHooks.Scope scope) {
        var dimension = request.target.dimension();
        if (isDiscovery(dimension)) return false; // 发现令牌不能直接交给本体挂载。
        if (!isParallel(dimension)) return true;
        var catalog = UniverseCatalog.get(request.player.server);
        var entry = catalog.forDimension(dimension).orElse(null);
        if (entry == null || !entry.exists() || entry.blocked() || entry.state()==UniverseCatalog.State.DRAINING
                || !request.selected.dimension().equals(dimension)) return false;
        // Associate ordinary revisits too. A late callback for the same gun and address must not
        // revalidate against a newer attempt or release that attempt's first-opening reservation.
        var shot = PENDING.get(request.stack);
        if (shot != null && shot.request == null && shot.player() == request.player && shot.target().equals(request.selected))
            shot.request = request;
        int uses = catalog.openingUses(entry.id());
        if (accessError(request.player, request.stack, dimension, catalog) != null) return false;
        if (uses == 1) return true;
        if (!affordable(request.player, request.stack, uses, request.emergency)) {
            request.feedbackHandled();
            return false;
        }
        if (!catalog.reserveOpening(entry.id(), request.id)) {
            UniverseRuntime.get(request.player.server).reject(request.player, request.stack, "OPENING_BUSY");
            request.feedbackHandled();
            return false;
        }
        scope.openingUniverse = entry.id();
        scope.openingUses = uses;
        Diagnostics.info("UNIVERSE_OPENING_RESERVED", "pair", request.id, "universe", entry.id(), "uses", uses);
        return true;
    }

    /** 本体在出口已加入世界后同步复核。此时不能切换身份、撤锚定或把普通首门改成陷阱。 */
    public static boolean canCommit(PortalLifecycle.Requested request, PortalHooks.Scope scope) {
        var dimension = request.target.dimension();
        if (!isParallel(dimension)) return scope.openingUniverse == null && !isParallel(request.selected.dimension());
        if (!dimension.equals(request.selected.dimension())) return false;
        var catalog = UniverseCatalog.get(request.player.server);
        var entry = catalog.forDimension(dimension).orElse(null);
        if (entry == null || !entry.exists() || entry.blocked() || entry.state()==UniverseCatalog.State.DRAINING
                || entry.state()==UniverseCatalog.State.FAILED) return false;
        if (accessError(request.player, request.stack, dimension, catalog) != null) return false;
        if (scope.openingUniverse == null) return catalog.openingUses(entry.id()) == 1;
        return scope.openingUniverse.equals(entry.id()) && catalog.holdsOpening(entry.id(), request.id)
            && !request.emergency && !PortalWeaponService.trap(scope)
            && scope.openingUses == catalog.openingUses(entry.id());
    }

    public static void finished(PortalLifecycle.Requested request) {
        var id = WorldMountAdapter.id(request.selected.dimension());
        if (id != null) UniverseCatalog.get(request.player.server).releaseOpening(id, request.id);
    }

    /** 只接纳本次账户的真实回执。Prepared、Ready、探头及模拟穿越都不能清除开拓费。 */
    public static boolean settleOpening(PortalHooks.Scope scope, PortalLifecycle.Receipt receipt, int reserve) {
        int uses = scope.openingUses;
        long liquid = (long)receipt.fluid() + reserve;
        long energy = (long)((PortalGunItem)scope.gun.getItem()).tier().defaultOpenEnergyCost() * uses;
        boolean exact = scope.fuelCost > 0 ? liquid == scope.fuelCost && receipt.energy() == 0
                : liquid == uses && receipt.energy() == energy;
        if (!exact || receipt != scope.debit || !UniverseCatalog.get(scope.player.server)
                .settleOpening(scope.openingUniverse, scope.pair)) {
            Diagnostics.error("UNIVERSE_OPENING_RECEIPT_MISMATCH", null, "pair", scope.pair,
                "universe", scope.openingUniverse, "receipt", receipt);
            return false;
        }
        Diagnostics.info("UNIVERSE_OPENING_PAID", "pair", scope.pair, "universe", scope.openingUniverse,
            "uses", uses, "energy", receipt.energy(), "fluid", receipt.fluid(), "reserve", reserve);
        cn.zzydd.ricktechnology.addon.network.UniverseNetwork.catalogChanged(scope.player.server);
        return true;
    }

    /** Phase changes only; no tick polling or messages from an obsolete target selection. */
    public static void preparation(UUID id, String phase) {
        for (Shot shot : PENDING.values()) {
            if (!id.equals(WorldMountAdapter.id(shot.target().dimension()))) continue;
            if (EPOCHS.getOrDefault(shot.player().getUUID(), 0L) != shot.epoch()) continue;
            shot.player().displayClientMessage(net.minecraft.network.chat.Component.translatable(
                "message.rick_technology_addon.universe.progress." + phase), true);
        }
    }

    /** Direct panel callers share the same validation and persistence rules. */
    public static PortalPairService.OpenResult open(ServerPlayer player, ItemStack stack, PortalGunData.Target requested,
            InteractionHand hand, Consumer<Boolean> callback,
            BiFunction<PortalGunData.Target, Consumer<Boolean>, PortalPairService.OpenResult> nativeOpen) {
        return open(new PortalFire.Route(player,stack,hand),requested,callback,nativeOpen::apply);
    }

    private static PortalPairService.OpenResult handled(PortalFire.Route route) {
        route.feedbackHandled();
        return PortalPairService.OpenResult.FAILED;
    }

    /** NativePortalEvents passes only the winner. Resolving a logical address is not a new selection. */
    public static PortalPairService.OpenResult open(PortalFire.Route route, PortalGunData.Target requested,
            Consumer<Boolean> callback, PortalFire.Opener nativeOpen) {
        if (!route.current()) return PortalPairService.OpenResult.FAILED;
        if ((!isDiscovery(requested.dimension()) && !isParallel(requested.dimension()))
                || EmergencyService.selected(route,requested)) return nativeOpen.open(requested,callback);
        ServerPlayer player=route.player;
        ItemStack stack=route.stack;
        long epoch=EPOCHS.getOrDefault(player.getUUID(),0L);
        UniverseRuntime runtime = UniverseRuntime.get(player.server);
        String error=accessError(player,stack,requested.dimension(),runtime.catalog());
        if (error!=null) {
            runtime.reject(player, stack, error);
            return handled(route);
        }
        boolean yellowRoute = UniverseBorders.yellow(stack)
            && !(route.source instanceof SelectionService.Shot selection
                && selection.matches(player,stack,requested) && selection.isEntity());
        PortalGunData.Target target = requested;
        Shot active=null;
        try {
            if (isDiscovery(requested.dimension())) {
                if (!validDiscovery(requested.dimension())) throw new IllegalArgumentException("INVALID_ADDRESS");
                boolean different = requested.dimension().getPath().startsWith("discover/different/");
                if (!(stack.getItem() instanceof PortalGunItem gun) || different && gun.tier() != PortalGunTier.EVIL_MORTY)
                    throw new IllegalArgumentException("YELLOW_ONLY");
                var options = AddonConfig.universe();
                var random = runtime.catalog().discoveryRandom(requested.dimension());
                UniverseCatalog.Kind kind = different ? UniverseCatalog.Kind.DIFFERENT_SEED :
                    random.nextDouble() < options.mirrorChance() ? UniverseCatalog.Kind.MIRROR : UniverseCatalog.Kind.SAME_SEED_FRESH;
                long seed = different ? requestedSeed(requested.dimension()).orElseGet(random::nextLong) : player.server.overworld().getSeed();
                // 同一意图优先于种子。已开拓种子即使只剩普通票也可重访；新宇宙先核价再占名额。
                var prior = runtime.catalog().discovered(requested.dimension());
                if (prior == null && different) prior = runtime.catalog().bySeed(seed).orElse(null);
                int uses = prior == null ? UniverseCatalog.openingUses(kind) : runtime.catalog().openingUses(prior.id());
                if (!affordable(player, stack, uses, false)) return handled(route);
                var themes = UniverseCatalog.Theme.values();
                var entry = runtime.create(player, requested.dimension(), kind, seed, themes[random.nextInt(themes.length)],
                    requested.x(), requested.z(), yellowRoute);
                target = new PortalGunData.Target(requested.x(), requested.y(), requested.z(), entry.dimension(), requested.horizontal());
                // Only a panel discovery persists the resolved identity for retries. A temporary
                // provider, or a same-address re-selection during create(), must never overwrite it.
                if (!route.current() || EPOCHS.getOrDefault(player.getUUID(),0L)!=epoch)
                    return PortalPairService.OpenResult.FAILED;
                if (route.panel && requested.equals(PlayerPortalTarget.saved(player,stack)))
                    PlayerPortalTarget.save(player,target,PlayerPortalTarget.distance(player));
            }
            UUID id = WorldMountAdapter.id(target.dimension());
            runtime.validate(player, id, UniverseDimension.of(target.dimension()), target.x(), target.z(), yellowRoute);
            if (!isDiscovery(requested.dimension()) && !affordable(player, stack, runtime.catalog().openingUses(id), false))
                return handled(route);
            if (!route.current() || EPOCHS.getOrDefault(player.getUUID(),0L)!=epoch)
                return PortalPairService.OpenResult.FAILED;
            runtime.entryPoint(id, new ChunkPos(target.x() >> 4, target.z() >> 4));
            Shot shot = new Shot(player,epoch,target);
            active=shot;
            PENDING.put(stack, shot);
            PortalPairService.OpenResult result = nativeOpen.open(target, success -> {
                try {
                    // A delayed old callback owns neither the new preparation nor its messages.
                    // Native completion still runs once, even when this entry was already removed.
                    if (!PENDING.remove(stack,shot) || success || cn.zzydd.mcmod.rick_technology.network.GunScreenPacket.replyCancelled()
                            || !shot.canReport(route)) return;
                    int uses=runtime.catalog().openingUses(id);
                    if (uses>1 && !UpgradePower.canPayForShot(stack,uses)) runtime.rejectPrice(player,stack,uses);
                    else runtime.reject(player,stack,"PREPARATION_FAILED");
                    route.feedbackHandled();
                } finally {
                    callback.accept(success);
                }
            });
            if (result != PortalPairService.OpenResult.PREPARING) PENDING.remove(stack, shot);
            active=null;
            return result;
        } catch (IllegalArgumentException | IllegalStateException rejected) {
            String reason=rejected.getMessage();
            if(reason==null||!REJECTIONS.contains(reason)) {
                cn.zzydd.ricktechnology.addon.Diagnostics.error("UNIVERSE_OPEN_FAILED",rejected,
                    "owner",player.getUUID(),"dimension",target.dimension());
                reason="PREPARATION_FAILED";
            }
            runtime.reject(player,stack,reason);
            return handled(route);
        } catch(RuntimeException failure) {
            var id=WorldMountAdapter.id(target.dimension());
            var child=UniverseDimension.of(target.dimension());
            var level=id==null||child==null?null:runtime.level(id,child);
            var typed=ParallelChunkUnavailable.find(failure,level);
            if(typed!=null) {
                if(!typed.expected())cn.zzydd.ricktechnology.addon.Diagnostics.error("UNIVERSE_OPEN_CHUNK_FAILED",
                    failure,"owner",player.getUUID(),"dimension",target.dimension());
                runtime.reject(player,stack,"PREPARATION_FAILED");
                return handled(route);
            }
            cn.zzydd.ricktechnology.addon.Diagnostics.error("UNIVERSE_OPEN_UNEXPECTED",failure,
                "owner",player.getUUID(),"dimension",target.dimension());
            throw failure;
        } finally {
            // 下游事件异常可能早于本体 Finished。只撤销本发，正常异步仍由回调接管。
            if (active != null) {
                PENDING.remove(stack,active);
                active.release();
            }
        }
    }
    /** NativePortalEvents passes a null veto through every subsequent temporary-target check. */
    public static PortalGunData.Target asyncTarget(PortalLifecycle.Requested request,PortalGunData.Target current) {
        if (current==null || PENDING.isEmpty()) return current;
        ItemStack stack=request.stack;
        Shot shot=PENDING.get(stack);
        if (shot==null || !isParallel(request.selected.dimension())) return current;
        if (shot.request!=request || shot.player()!=request.player || !shot.target().equals(request.selected)) return null;
        var catalog=UniverseCatalog.get(shot.player().server);
        var entry=catalog.forDimension(shot.target().dimension()).orElse(null);
        var mounted = shot.player().server.getLevel(net.minecraft.resources.ResourceKey.create(
            net.minecraft.core.registries.Registries.DIMENSION,shot.target().dimension()));
        if (EPOCHS.getOrDefault(shot.player().getUUID(), 0L) != shot.epoch() || entry == null || !entry.exists() || entry.blocked()
                || mounted!=null&&ParallelRecovery.recovering(mounted)
                || entry.state() == UniverseCatalog.State.DRAINING || entry.state() == UniverseCatalog.State.FAILED
                || accessError(shot.player(),stack,shot.target().dimension(),catalog)!=null)
            return null;
        return current;
    }
    private static boolean validDiscovery(ResourceLocation dimension) {
        String[] parts = dimension.getPath().split("/", -1);
        if (parts.length != 3 && parts.length != 4 || (!parts[1].equals("same") && !parts[1].equals("different"))) return false;
        if (parts.length == 4 && !parts[1].equals("different")) return false;
        try { UUID.fromString(parts[2]); requestedSeed(dimension); return true; } catch (IllegalArgumentException ignored) { return false; }
    }
}
