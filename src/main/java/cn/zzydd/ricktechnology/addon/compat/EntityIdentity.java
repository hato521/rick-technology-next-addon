/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code emergency/AftermathEffects.java}、{@code emergency/AftermathMilkProtection.java}、{@code compat/MaidCompatibility.java}
 * {@code portal/PortalHooks.java}、{@code server/ServerRuntime.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.compat;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.common.extensions.IForgeEntity;
import java.util.UUID;

/** Addon-owned entity metadata only; no portal-gun NBT or foreign UUID is modified. */
public final class EntityIdentity {
    public static final String KEY = "rick_technology_addon:binding_id";
    private EntityIdentity() {}
    public static CompoundTag data(Entity entity) { return ((IForgeEntity) entity).getPersistentData(); }
    public static UUID existing(Entity entity) {
        if (entity instanceof Player) return entity.getUUID();
        CompoundTag data = data(entity);
        return data.hasUUID(KEY) ? data.getUUID(KEY) : entity.getUUID();
    }
    public static UUID mark(Entity entity) {
        UUID id = existing(entity);
        if (!(entity instanceof Player)) data(entity).putUUID(KEY, id);
        return id;
    }
}
