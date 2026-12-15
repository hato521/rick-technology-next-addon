/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code core/Availability.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code server/BindingStore.java}、{@code server/SelectionService.java}、{@code server/ServerRuntime.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.server;

import cn.zzydd.ricktechnology.addon.core.Availability;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import java.util.UUID;

/** Stable binding identity is separate from the current incarnation's entity UUID. */
public final class Binding {
    public final UUID id;
    public UUID entityId;
    public String name;
    public boolean translateName;
    public String dimension;
    public int chunkX, chunkZ;
    public boolean player, locatorKnown;
    public Availability availability;

    public Binding(UUID id, UUID entityId, String name, boolean player, String dimension,
                   int chunkX, int chunkZ, boolean locatorKnown, Availability availability) {
        this.id = id; this.entityId = entityId; this.name = name; this.player = player;
        this.dimension = dimension; this.chunkX = chunkX; this.chunkZ = chunkZ;
        this.locatorKnown = locatorKnown; this.availability = availability;
    }

    public Binding(UUID id, Entity entity) {
        this.id = id;
        update(entity);
    }

    public boolean update(Entity entity) {
        // TLM's model selector translates this key with the viewing client's installed model pack.
        // Preserve literal name tags, even when the player typed a valid model translation key.
        var modelName = !entity.hasCustomName()
            && "entity.touhou_little_maid.maid".equals(entity.getType().getDescriptionId()) ? entity.getName() : null;
        String modelKey = modelName != null && modelName.getSiblings().isEmpty()
            && modelName.getContents() instanceof TranslatableContents text && text.getArgs().length == 0
            ? text.getKey() : null;
        String nextName = modelKey == null ? entity.getDisplayName().getString() : modelKey;
        String nextDimension = entity.level().dimension().location().toString();
        int x = entity.blockPosition().getX() >> 4, z = entity.blockPosition().getZ() >> 4;
        boolean changed = !entity.getUUID().equals(entityId) || !nextName.equals(name) || translateName != (modelKey != null)
            || !nextDimension.equals(dimension) || chunkX != x || chunkZ != z
            || !locatorKnown || availability != Availability.LIVE;
        entityId = entity.getUUID(); name = nextName; translateName = modelKey != null; dimension = nextDimension;
        chunkX = x; chunkZ = z; locatorKnown = true; player = entity instanceof Player;
        availability = Availability.LIVE;
        return changed;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("id", id); tag.putUUID("entity", entityId); tag.putString("name", name);
        tag.putBoolean("translateName", translateName);
        tag.putBoolean("player", player); tag.putString("dimension", dimension);
        tag.putInt("chunkX", chunkX); tag.putInt("chunkZ", chunkZ);
        tag.putBoolean("locatorKnown", locatorKnown); tag.putString("state", availability.name());
        return tag;
    }

    public static Binding load(CompoundTag tag) {
        UUID id = tag.getUUID("id");
        Availability state;
        try { state = Availability.valueOf(tag.getString("state")); }
        catch (IllegalArgumentException e) { state = Availability.UNLOADED; }
        // LIVE is a session observation, not an enduring fact.
        if (state == Availability.LIVE) state = tag.getBoolean("player") ? Availability.OFFLINE : Availability.UNLOADED;
        Binding binding = new Binding(id, tag.hasUUID("entity") ? tag.getUUID("entity") : id,
            tag.getString("name"), tag.getBoolean("player"), tag.getString("dimension"),
            tag.getInt("chunkX"), tag.getInt("chunkZ"), tag.getBoolean("locatorKnown"), state);
        // Old snapshots lack the name kind. Refresh from the actual entity on its next observation.
        binding.translateName = tag.getBoolean("translateName");
        return binding;
    }
}
