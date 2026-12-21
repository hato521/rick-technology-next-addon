package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.ChunkPos;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.random.RandomGenerator;

/** Host-owned directory. WorldMountAdapter owns live worlds; this store never loads one.
 * UniverseRuntime alone changes lifecycle state. Known addresses are not retention references. */
public final class UniverseCatalog extends SavedData {
    public enum Kind { MIRROR, SAME_SEED_FRESH, DIFFERENT_SEED }
    public enum Theme { PRISTINE, DERELICT, WAR }
    public enum State { PREPARING, READY, SLEEPING, DRAINING, DELETED, MISSING, FAILED }
    public record Entry(UUID id, String address, UUID creator, Kind kind, long seed, Theme theme,
                        State state, boolean locked, boolean blocked, long revision, UniverseTraits traits) {
        /** Historical/test entries have no new traits; loading never retrofits old universes. */
        public Entry(UUID id, String address, UUID creator, Kind kind, long seed, Theme theme,
                     State state, boolean locked, boolean blocked, long revision) {
            this(id, address, creator, kind, seed, theme, state, locked, blocked, revision, UniverseTraits.legacy());
        }
        public ResourceLocation dimension() {
            return dimension(UniverseDimension.OVERWORLD);
        }
        public ResourceLocation dimension(UniverseDimension child) {
            return new ResourceLocation(RickTechnologyAddon.ID, "universe/" + id + "/" + child.suffix());
        }
        public boolean exists() { return state != State.DELETED && state != State.MISSING; }
        /** Blocking denies access, not storage. Explicit deletion still uses the lock check below. */
        public boolean protectedFromCollection() { return locked || blocked; }
    }
    public record View(UUID id, String address, Kind kind, Theme theme, State state,
                       boolean locked, boolean blocked, long revision) {}
    private final Map<UUID, Entry> entries = new LinkedHashMap<>();
    // NBT list order is creation order. A failed, missing or draining instance keeps its address.
    private final Map<Long, UUID> seedOwners = new HashMap<>();
    public Optional<Entry> bySeed(long seed) { return Optional.ofNullable(entries.get(seedOwners.get(seed))); }
    private void indexSeed(Entry entry) {
        if (entry.kind() != Kind.DIFFERENT_SEED || entry.state() == State.DELETED) return;
        UUID first = seedOwners.putIfAbsent(entry.seed(), entry.id());
        if (first != null && !first.equals(entry.id()))
            cn.zzydd.ricktechnology.addon.Diagnostics.warn("UNIVERSE_SEED_DUPLICATE", "seed", entry.seed(), "first", first, "additional", entry.id());
    }
    private final Map<String, UUID> addresses = new HashMap<>();
    private final Map<UUID, Set<UUID>> known = new HashMap<>();
    // Directory visibility and personal bookmarks never participate in GC or chunk loading.
    private final Set<UUID> shared = new HashSet<>();
    // 只记新探索尚欠的首门。旧行、剧情世界和已经公开的宇宙一律沿用普通票。
    private final Set<UUID> unopened = new HashSet<>();
    // 当前存档的游戏线程独占。准备中的请求只存临时代次，重载后仍欠费但可以重新发射。
    private final Map<UUID, UUID> openingRequests = new HashMap<>();
    private UUID discoverySalt;
    private final Map<UUID, Set<UUID>> favorites = new HashMap<>();
    private static final java.util.regex.Pattern ADDRESS = java.util.regex.Pattern.compile(
        "([A-Za-z])[-_‐‑‒–—―−﹘﹣－＿一]([0-9]+)");
    private final Map<UUID, Set<UUID>> visited = new HashMap<>();
    private final Map<UUID, Set<ResourceLocation>> visitedDimensions = new HashMap<>();
    private final Map<UUID, EnumSet<UniverseDimension>> preparedDimensions = new HashMap<>();
    private final Set<UUID> managers = new HashSet<>();
    private final Map<UUID,Map<UUID,String>> aliases = new HashMap<>();
    private final Map<ResourceLocation, UUID> discoveries = new HashMap<>();
    // 同一宇宙只能有一处镜像收藏柜奖励。按位置认领使未完成区块的同一提交可以重试。
    private final Map<UUID,Long> cabinetSites=new HashMap<>();
    boolean claimCabinet(UUID id,long site){
        var entry=entries.get(id);
        if(entry==null || !entry.exists() || entry.kind()!=Kind.MIRROR)return false;
        var old=cabinetSites.putIfAbsent(id,site);
        if(old==null)setDirty();
        return old==null || old.longValue()==site;
    }
    private final Map<UUID, ChunkPos> centers = new HashMap<>();
    // A snapshot chunk cannot recover the exact first portal, especially for negative coordinates.
    private final Map<UUID, UniverseBorders.Center> borderCenters = new HashMap<>();
    private final Supplier<String> addressGenerator;

    public UniverseCatalog() { this(() -> randomAddress(ThreadLocalRandom.current())); }
    UniverseCatalog(LongSupplier numbers) { this(() -> "C-" + numbers.getAsLong()); }
    private UniverseCatalog(Supplier<String> generator) { this.addressGenerator = generator; }
    public static String randomAddress(RandomGenerator random) {
        char letter = (char) ('A' + random.nextInt(26));
        int digits = random.nextInt(1, 6), minimum = 1;
        for (int i = 1; i < digits; i++) minimum *= 10;
        return letter + "-" + random.nextInt(minimum, minimum * 10);
    }

    public static UniverseCatalog get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(UniverseCatalog::load,
            UniverseCatalog::new, "rick_technology_addon_universes");
    }
    public Entry create(UUID owner, Kind kind, long seed, Theme theme, int limit) {
        checkLimit(limit);
        String address;
        do { address = addressGenerator.get(); } while (addresses.containsKey(address));
        return create(owner, kind, seed, theme, address);
    }
    private void checkLimit(int limit) {
        if (entries.values().stream().filter(Entry::exists).count() >= limit)
            throw new IllegalStateException("UNIVERSE_LIMIT");
    }
    private Entry create(UUID owner, Kind kind, long seed, Theme theme, String address) {
        UUID id = UUID.randomUUID();
        while (entries.containsKey(id)) id = UUID.randomUUID();
        Entry entry = new Entry(id, address, owner, kind, seed, theme, State.PREPARING, false, false, 0,
            UniverseTraits.create(id, kind, theme, seed));
        entries.put(id, entry);
        addresses.put(address, id);
        indexSeed(entry);
        known.computeIfAbsent(owner, ignored -> new HashSet<>()).add(id);
        setDirty();
        return entry;
    }
    /** A resolved gun intent remains bound even when its universe has since disappeared. */
    public Entry discover(UUID owner, ResourceLocation intent, Kind kind, long seed, Theme theme, ChunkPos center, int limit) {
        return discover(owner, intent, kind, seed, theme, center, limit, UniverseBorders.Center.ORIGIN);
    }
    Entry discover(UUID owner, ResourceLocation intent, Kind kind, long seed, Theme theme, ChunkPos center,
                   int limit, UniverseBorders.Center borderCenter) {
        UUID previous = discoveries.get(intent);
        if (previous != null) return Objects.requireNonNull(entries.get(previous));
        Entry entry = kind == Kind.DIFFERENT_SEED ? bySeed(seed).orElse(null) : null;
        if (entry == null) {
            entry = create(owner, kind, seed, theme, limit);
            centers.put(entry.id(), center);
            borderCenters.put(entry.id(), borderCenter);
        }
        discoveries.put(intent, entry.id());
        setDirty();
        return entry;
    }
    Entry discoverExact(UUID owner, ResourceLocation intent, long seed, Theme theme, ChunkPos center,
                        int limit, String address) {
        Entry previous = discovered(intent);
        if (previous != null) return previous;
        if (addresses.containsKey(address)) throw new IllegalArgumentException("ADDRESS_IN_USE");
        checkLimit(limit);
        Entry entry = create(owner, Kind.SAME_SEED_FRESH, seed, theme, address);
        centers.put(entry.id(), center);
        discoveries.put(intent, entry.id());
        setDirty();
        return entry;
    }
    public Entry discovered(ResourceLocation intent) { return entries.get(discoveries.get(intent)); }

    /** 余额或磁盘不足时也不换签。只持久化一份存档随机盐，不给每个空枪意图分配目录行。 */
    RandomGenerator discoveryRandom(ResourceLocation intent) {
        if (discoverySalt == null) { discoverySalt = UUID.randomUUID(); setDirty(); }
        var key = UUID.nameUUIDFromBytes((discoverySalt + "/" + intent).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return new SplittableRandom(key.getLeastSignificantBits() ^ key.getMostSignificantBits());
    }
    public static int openingUses(Kind kind) { return kind == Kind.DIFFERENT_SEED ? 16 : 8; }
    public int openingUses(UUID id) { return unopened.contains(id) ? openingUses(entries.get(id).kind()) : 1; }
    void requireOpening(UUID id) {
        if (unopened.add(id)) setDirty();
    }
    boolean reserveOpening(UUID id, UUID request) {
        return unopened.contains(id) && openingRequests.putIfAbsent(id, request) == null;
    }
    boolean holdsOpening(UUID id, UUID request) {
        return request.equals(openingRequests.get(id));
    }
    void releaseOpening(UUID id, UUID request) { openingRequests.remove(id, request); }
    boolean settleOpening(UUID id, UUID request) {
        Entry entry = entries.get(id);
        if (!holdsOpening(id, request) || !unopened.remove(id)) return false;
        releaseOpening(id, request);
        // 结算使分享按钮可用。旧修订的管理确认仍必须失效。
        replace(new Entry(id, entry.address(), entry.creator(), entry.kind(), entry.seed(), entry.theme(),
            entry.state(), entry.locked(), entry.blocked(), entry.revision()+1, entry.traits()));
        return true;
    }
    public ChunkPos initialCenter(UUID id) { return centers.getOrDefault(id, new ChunkPos(0, 0)); }
    // Existing saves and structure-only addresses keep their original origin-based border.
    UniverseBorders.Center borderCenter(UUID id) {
        return borderCenters.getOrDefault(id, UniverseBorders.Center.ORIGIN);
    }
    public Optional<Entry> resolve(String address) {
        var match = ADDRESS.matcher(address.strip());
        if (!match.matches()) return Optional.empty();
        String canonical = match.group(1).toUpperCase(Locale.ROOT) + "-" + match.group(2);
        return Optional.ofNullable(entries.get(addresses.get(canonical)));
    }
    public boolean visible(UUID player, UUID id) {
        return shared.contains(id) || known.getOrDefault(player, Set.of()).contains(id);
    }
    public boolean favorite(UUID player, UUID id) {
        return favorites.getOrDefault(player, Set.of()).contains(id);
    }
    public boolean setFavorite(UUID player, UUID id, long revision, boolean wanted) {
        Entry entry = entries.get(id);
        if (!visible(player, id) || !editable(entry, revision)) return false;
        Set<UUID> personal = favorites.get(player);
        if (wanted) {
            if (favorites.computeIfAbsent(player, ignored -> new HashSet<>()).add(id)) setDirty();
        } else if (personal != null && personal.remove(id)) {
            if (personal.isEmpty()) favorites.remove(player);
            setDirty();
        }
        return true;
    }
    private static boolean editable(Entry entry, long revision) {
        return entry != null && entry.exists() && entry.state() != State.DRAINING && entry.revision() == revision;
    }
    public boolean canShare(UUID id) {
        Entry entry = entries.get(id);
        return entry != null && entry.exists() && entry.state() != State.DRAINING
            && entry.state() != State.FAILED && !entry.blocked() && !shared.contains(id) && !unopened.contains(id);
    }
    public boolean alreadyShared(UUID id) { return shared.contains(id); }
    public boolean share(UUID player, boolean manager, UUID id, long revision) {
        Entry entry = entries.get(id);
        if ((!manager && !visible(player, id)) || !editable(entry, revision) || !canShare(id)) return false;
        shared.add(id);
        replace(new Entry(id, entry.address(), entry.creator(), entry.kind(), entry.seed(), entry.theme(),
            entry.state(), entry.locked(), entry.blocked(), entry.revision() + 1, entry.traits()));
        return true;
    }
    public Entry get(UUID id) { return entries.get(id); }
    public boolean isPrepared(UUID id, UniverseDimension child) {
        return preparedDimensions.getOrDefault(id, EnumSet.noneOf(UniverseDimension.class)).contains(child);
    }
    public void prepared(UUID id, UniverseDimension child) {
        if (preparedDimensions.computeIfAbsent(id, ignored -> EnumSet.noneOf(UniverseDimension.class)).add(child)) setDirty();
    }
    public Collection<Entry> all() { return List.copyOf(entries.values()); }
    public Optional<Entry> forDimension(ResourceLocation dimension) {
        if (!dimension.getNamespace().equals(RickTechnologyAddon.ID)) return Optional.empty();
        String[] parts = dimension.getPath().split("/");
        if (parts.length != 3 || !parts[0].equals("universe") || UniverseDimension.fromSuffix(parts[2]) == null) return Optional.empty();
        try { return Optional.ofNullable(entries.get(UUID.fromString(parts[1]))); }
        catch (IllegalArgumentException ignored) { return Optional.empty(); }
    }
    public boolean learn(UUID player, String address) {
        var entry = resolve(address);
        if (entry.isEmpty() || !entry.get().exists()) return false;
        if (known.computeIfAbsent(player, ignored -> new HashSet<>()).add(entry.get().id())) setDirty();
        return true;
    }
    public void visited(UUID player, UUID id) {
        visited(player, id, UniverseDimension.OVERWORLD);
    }
    public void visited(UUID player, UUID id, UniverseDimension child) {
        Entry entry = Objects.requireNonNull(entries.get(id));
        learn(player, entry.address());
        if (visited.computeIfAbsent(player, ignored -> new HashSet<>()).add(id)) setDirty();
        if (visitedDimensions.computeIfAbsent(player, ignored -> new HashSet<>()).add(entry.dimension(child))) setDirty();
    }
    public boolean hasVisited(UUID player, UUID id, UniverseDimension child) {
        Entry entry = entries.get(id);
        return entry != null && visitedDimensions.getOrDefault(player, Set.of()).contains(entry.dimension(child));
    }
    public List<View> list(UUID player, boolean manage) {
        Set<UUID> explored = visited.getOrDefault(player, Set.of());
        return entries.values().stream().filter(e -> e.state() != State.DELETED)
            .filter(e -> manage || visible(player, e.id()))
            .sorted(Comparator.comparing(e -> !manage && !e.locked()))
            .map(e -> new View(e.id(), e.address(), e.kind(), explored.contains(e.id()) ? e.theme() : null,
                e.state(), e.locked(), e.blocked(), e.revision())).toList();
    }
    public boolean manager(UUID player) { return managers.contains(player); }
    public Set<UUID> delegates() { return Set.copyOf(managers); }
    public String alias(UUID player,UUID universe) { return aliases.getOrDefault(player,Map.of()).getOrDefault(universe,""); }
    /** Personal display metadata; it never changes identity, access or retention references. */
    public boolean alias(UUID player,UUID universe,String value) {
        if(!visible(player,universe)||!validAlias(value))return false;
        value=value.strip();
        Map<UUID,String> personal=aliases.computeIfAbsent(player,ignored->new HashMap<>());
        String previous=value.isEmpty()?personal.remove(universe):personal.put(universe,value);
        if(personal.isEmpty())aliases.remove(player);
        if(!Objects.equals(previous,value.isEmpty()?null:value))setDirty();
        return true;
    }
    private static boolean validAlias(String value) {
        return value!=null&&value.length()<=32&&value.codePoints().noneMatch(c->Character.isISOControl(c)||c==0x00A7);
    }
    public void delegate(UUID player, boolean allowed) {
        if (allowed ? managers.add(player) : managers.remove(player)) setDirty();
    }
    public void state(UUID id, State state) {
        Entry e = Objects.requireNonNull(entries.get(id));
        if ((e.state() == State.DELETED || e.state() == State.MISSING) && state != e.state())
            throw new IllegalStateException("Universe identity is permanently unavailable");
        replace(new Entry(e.id(), e.address(), e.creator(), e.kind(), e.seed(), e.theme(), state,
            e.locked(), e.blocked(), e.revision() + 1, e.traits()));
        if (state == State.DELETED) {
            addresses.remove(e.address(), id);
            borderCenters.remove(id);
            cabinetSites.remove(id);
            unopened.remove(id);
            openingRequests.remove(id);
            if (seedOwners.remove(e.seed(), id)) {
                entries.values().stream().filter(other -> other.kind() == Kind.DIFFERENT_SEED
                    && other.seed() == e.seed() && other.state() != State.DELETED).findFirst().ifPresent(this::indexSeed);
            }
            known.values().forEach(ids -> ids.remove(id));
            boolean wasShared = shared.remove(id);
            int removedFavorites = 0;
            for (Set<UUID> ids : favorites.values()) if (ids.remove(id)) removedFavorites++;
            if (removedFavorites != 0) favorites.values().removeIf(Set::isEmpty);
            if (wasShared || removedFavorites != 0) cn.zzydd.ricktechnology.addon.Diagnostics.debug(
                "UNIVERSE_DIRECTORY_REMOVED", "universe", id, "shared", wasShared, "favorites", removedFavorites);
            visited.values().forEach(ids -> ids.remove(id));
            visitedDimensions.values().forEach(dims -> dims.removeIf(dim -> forDimension(dim).filter(row -> row.id().equals(id)).isPresent()));
            aliases.values().forEach(names -> names.remove(id));
        }
    }
    /** Caller authenticates each request; revision makes stale delete confirmations fail. */
    public boolean manage(UUID id, long expectedRevision, String action) {
        Entry e = entries.get(id);
        if (e == null || e.revision() != expectedRevision || !e.exists() || e.state() == State.DRAINING) return false;
        boolean locked = e.locked(), blocked = e.blocked();
        State state = e.state();
        switch (action) {
            case "LOCK" -> locked = true;
            case "UNLOCK" -> locked = false;
            case "BLOCK" -> blocked = true;
            case "OPEN" -> blocked = false;
            case "DELETE" -> { if (locked) return false; state = State.DRAINING; }
            default -> { return false; }
        }
        replace(new Entry(e.id(), e.address(), e.creator(), e.kind(), e.seed(), e.theme(), state,
            locked, blocked, e.revision() + 1, e.traits()));
        return true;
    }
    private void replace(Entry entry) { entries.put(entry.id(), entry); setDirty(); }

    @Override public CompoundTag save(CompoundTag root) {
        root.putInt("schema", 4);
        if (discoverySalt != null) root.putUUID("discoverySalt", discoverySalt);
        ListTag rows = new ListTag();
        for (Entry e : entries.values()) {
            CompoundTag row = new CompoundTag();
            if(cabinetSites.containsKey(e.id()))row.putLong("cabinetSite",cabinetSites.get(e.id()));
            row.putUUID("id", e.id()); row.putUUID("creator", e.creator()); row.putString("address", e.address());
            row.putString("kind", e.kind().name()); row.putLong("seed", e.seed()); row.putString("theme", e.theme().name());
            row.putString("state", e.state().name()); row.putBoolean("locked", e.locked()); row.putBoolean("blocked", e.blocked());
            row.putLong("revision", e.revision()); rows.add(row);
            if (shared.contains(e.id())) row.putBoolean("shared", true);
            if (unopened.contains(e.id())) row.putBoolean("unopened", true);
            row.put("traits", e.traits().save());
            var center = borderCenters.get(e.id());
            if (center != null) {
                row.putInt("borderX", center.x());
                row.putInt("borderZ", center.z());
            }
            ListTag prepared = new ListTag();
            for (UniverseDimension child : preparedDimensions.getOrDefault(e.id(), EnumSet.noneOf(UniverseDimension.class)))
                prepared.add(net.minecraft.nbt.StringTag.valueOf(child.suffix()));
            row.put("preparedDimensions", prepared);
        }
        root.put("universes", rows);
        root.put("known", writeSets(known)); root.put("visited", writeSets(visited));
        root.put("favorites", writeSets(favorites));
        ListTag childVisits = new ListTag();
        visitedDimensions.forEach((player, dimensions) -> {
            CompoundTag row = new CompoundTag(); row.putUUID("player", player);
            ListTag values = new ListTag();
            dimensions.stream().sorted().forEach(value -> values.add(net.minecraft.nbt.StringTag.valueOf(value.toString())));
            row.put("dimensions", values); childVisits.add(row);
        });
        root.put("visitedDimensions", childVisits);
        ListTag delegates = new ListTag();
        for (UUID manager : managers) { CompoundTag row = new CompoundTag(); row.putUUID("id", manager); delegates.add(row); }
        root.put("managers", delegates);
        ListTag names=new ListTag();
        aliases.forEach((player,personal)->personal.forEach((universe,name)->{
            CompoundTag row=new CompoundTag();row.putUUID("player",player);row.putUUID("universe",universe);row.putString("name",name);names.add(row);
        }));
        root.put("aliases",names);
        ListTag intents = new ListTag();
        discoveries.forEach((intent, id) -> {
            CompoundTag row = new CompoundTag(); row.putString("intent", intent.toString()); row.putUUID("id", id);
            row.putLong("center", initialCenter(id).toLong()); intents.add(row);
        });
        root.put("discoveries", intents);
        return root;
    }
    public static UniverseCatalog load(CompoundTag root) {
        UniverseCatalog store = new UniverseCatalog();
        if (root.hasUUID("discoverySalt")) store.discoverySalt = root.getUUID("discoverySalt");
        for (Tag tag : root.getList("universes", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) tag;
            Entry entry = new Entry(row.getUUID("id"), row.getString("address"), row.getUUID("creator"),
                Kind.valueOf(row.getString("kind")), row.getLong("seed"), Theme.valueOf(row.getString("theme")),
                State.valueOf(row.getString("state")), row.getBoolean("locked"), row.getBoolean("blocked"), row.getLong("revision"),
                row.contains("traits", Tag.TAG_COMPOUND) ? UniverseTraits.load(row.getCompound("traits")) : UniverseTraits.legacy());
            if (store.entries.putIfAbsent(entry.id(), entry) != null || entry.state() != State.DELETED && store.addresses.putIfAbsent(entry.address(), entry.id()) != null)
                throw new IllegalStateException("Duplicate persistent universe identity");
            store.indexSeed(entry);
            if(entry.kind()==Kind.MIRROR && entry.state()!=State.DELETED && row.contains("cabinetSite",Tag.TAG_LONG))
                store.cabinetSites.put(entry.id(),row.getLong("cabinetSite"));
            if (entry.state() != State.DELETED && row.contains("borderX", Tag.TAG_INT) && row.contains("borderZ", Tag.TAG_INT))
                store.borderCenters.put(entry.id(), new UniverseBorders.Center(row.getInt("borderX"), row.getInt("borderZ")));
            if (entry.state() != State.DELETED && row.getBoolean("shared")) store.shared.add(entry.id());
            else if (entry.state() != State.DELETED && row.getBoolean("unopened")) store.unopened.add(entry.id());
            for (Tag value : row.getList("preparedDimensions", Tag.TAG_STRING)) {
                UniverseDimension child = UniverseDimension.fromSuffix(value.getAsString());
                if (child == null) throw new IllegalArgumentException("Unknown prepared universe dimension");
                store.preparedDimensions.computeIfAbsent(entry.id(), ignored -> EnumSet.noneOf(UniverseDimension.class)).add(child);
            }
        }
        readSets(root.getList("known", Tag.TAG_COMPOUND), store.known);
        readSets(root.getList("favorites", Tag.TAG_COMPOUND), store.favorites);
        readSets(root.getList("visited", Tag.TAG_COMPOUND), store.visited);
        for (Tag tag : root.getList("visitedDimensions", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) tag;
            Set<ResourceLocation> dimensions = new HashSet<>();
            for (Tag value : row.getList("dimensions", Tag.TAG_STRING)) {
                ResourceLocation dimension = ResourceLocation.tryParse(value.getAsString());
                if (dimension != null && store.forDimension(dimension).isPresent()) dimensions.add(dimension);
            }
            store.visitedDimensions.put(row.getUUID("player"), dimensions);
        }
        for (Tag tag : root.getList("managers", Tag.TAG_COMPOUND)) store.managers.add(((CompoundTag)tag).getUUID("id"));
        for(Tag tag:root.getList("aliases",Tag.TAG_COMPOUND)) {
            CompoundTag row=(CompoundTag)tag;UUID player=row.getUUID("player"),universe=row.getUUID("universe");String name=row.getString("name");
            if(store.visible(player,universe)&&validAlias(name)&&!name.isBlank())
                store.aliases.computeIfAbsent(player,ignored->new HashMap<>()).put(universe,name.strip());
        }
        for (Tag tag : root.getList("discoveries", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag)tag;
            UUID id = row.getUUID("id");
            if (!store.entries.containsKey(id)) throw new IllegalStateException("Unknown saved discovery identity");
            store.discoveries.put(new ResourceLocation(row.getString("intent")), id);
            store.centers.put(id, new ChunkPos(row.getLong("center")));
        }
        return store;
    }
    private static ListTag writeSets(Map<UUID, Set<UUID>> source) {
        ListTag rows = new ListTag();
        source.forEach((owner, ids) -> {
            CompoundTag row = new CompoundTag(); row.putUUID("owner", owner);
            ListTag list = new ListTag();
            for (UUID id : ids) { CompoundTag value = new CompoundTag(); value.putUUID("id", id); list.add(value); }
            row.put("ids", list); rows.add(row);
        });
        return rows;
    }
    private static void readSets(ListTag rows, Map<UUID, Set<UUID>> target) {
        for (Tag tag : rows) {
            CompoundTag row = (CompoundTag)tag;
            Set<UUID> ids = new HashSet<>();
            for (Tag value : row.getList("ids", Tag.TAG_COMPOUND)) ids.add(((CompoundTag)value).getUUID("id"));
            target.put(row.getUUID("owner"), ids);
        }
    }
}
