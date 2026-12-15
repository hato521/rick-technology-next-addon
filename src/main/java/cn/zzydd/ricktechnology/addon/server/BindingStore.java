/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/AddonConfig.java}、{@code config/AddonConfigFile.java}、{@code server/Binding.java}
 * {@code Diagnostics.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code server/ServerRuntime.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.server;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.config.AddonConfigFile;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;
import java.util.function.IntSupplier;

/** World-scoped, server-authoritative records. Runtime indexes never force chunks. */
public final class BindingStore extends SavedData {
    public static final String DATA_NAME="rick_technology_addon_bindings";
    private final IntSupplier limit;
    private final Map<UUID, LinkedHashMap<UUID, Binding>> byOwner = new HashMap<>();
    private final Map<UUID, Set<UUID>> ownersById = new HashMap<>();

    public BindingStore() { this(AddonConfig::maxBindingsPerPlayer); }
    BindingStore(IntSupplier limit) { this.limit=limit; }

    public static BindingStore get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(BindingStore::load,
            BindingStore::new, DATA_NAME);
    }
    public Collection<Binding> bindings(UUID owner) {
        Map<UUID, Binding> records = byOwner.get(owner);
        return records == null ? List.of() : records.values();
    }
    public Binding get(UUID owner, UUID id) {
        Map<UUID, Binding> records = byOwner.get(owner);
        return records == null ? null : records.get(id);
    }
    public boolean tracks(UUID id) { return ownersById.containsKey(id); }
    public Set<UUID> owners(UUID id) { return Set.copyOf(ownersById.getOrDefault(id, Set.of())); }
    public Collection<Binding> incarnations(UUID id) {
        return owners(id).stream().map(owner -> get(owner, id)).filter(Objects::nonNull).toList();
    }
    public boolean put(UUID owner, Binding binding) {
        return putWithinLimit(owner,binding,limit.getAsInt());
    }
    private boolean putWithinLimit(UUID owner,Binding binding,int maximum) {
        var records = byOwner.computeIfAbsent(owner, ignored -> new LinkedHashMap<>());
        if (records.size() >= maximum && !records.containsKey(binding.id)) return false;
        records.put(binding.id, binding);
        ownersById.computeIfAbsent(binding.id, ignored -> new HashSet<>()).add(owner);
        setDirty(); return true;
    }
    public boolean remove(UUID owner, UUID id) {
        var records = byOwner.get(owner);
        if (records == null || records.remove(id) == null) return false;
        var owners = ownersById.get(id);
        if (owners != null && owners.remove(owner) && owners.isEmpty()) ownersById.remove(id);
        setDirty(); return true;
    }

    @Override public CompoundTag save(CompoundTag root) {
        root.putInt("schema", 1);
        ListTag owners = new ListTag();
        for (UUID owner : byOwner.keySet()) {
            CompoundTag tag = new CompoundTag(); tag.putUUID("owner", owner);
            ListTag records = new ListTag(); bindings(owner).forEach(binding -> records.add(binding.save()));
            tag.put("bindings", records); owners.add(tag);
        }
        root.put("owners", owners); return root;
    }
    public static BindingStore load(CompoundTag root) {
        return load(root,AddonConfig::maxBindingsPerPlayer);
    }
    static BindingStore load(CompoundTag root,IntSupplier limit) {
        BindingStore store = new BindingStore(limit);
        for (Tag value : root.getList("owners", Tag.TAG_COMPOUND)) {
            CompoundTag ownerTag = (CompoundTag) value;
            if (!ownerTag.hasUUID("owner")) continue;
            UUID owner = ownerTag.getUUID("owner");
            for (Tag row : ownerTag.getList("bindings", Tag.TAG_COMPOUND)) {
                // A smaller configured limit restricts new additions, never truncates saved records.
                try { store.putWithinLimit(owner,Binding.load((CompoundTag) row),AddonConfigFile.MAX_BINDINGS); }
                catch (RuntimeException e) { Diagnostics.error("BINDING_LOAD_INVALID", e, "owner", owner); }
            }
        }
        store.setDirty(false); return store;
    }
}
