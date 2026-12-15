/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code core/Availability.java}、{@code Diagnostics.java}、{@code compat/EntityIdentity.java}
 * {@code server/ServerRuntime.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code RickTechnologyAddon.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.compat;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.core.Availability;
import cn.zzydd.ricktechnology.addon.server.ServerRuntime;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.ModList;
import java.lang.reflect.Method;
import java.util.UUID;

/** Optional API adapter; no hard link to TLM classes and no name-based identity guessing. */
public final class MaidCompatibility {
    private static final String API = "com.github.tartaricacid.touhoulittlemaid.api.event.MaidAndItemTransformEvent";
    private MaidCompatibility() {}
    public static void register() {
        if (!ModList.get().isLoaded("touhou_little_maid")) return;
        try {
            Class<?> base = Class.forName(API);
            Method getMaid = base.getMethod("getMaid"), getData = base.getMethod("getData");
            listen(Class.forName(API + "$ToItem").asSubclass(Event.class), getMaid, getData, false);
            listen(Class.forName(API + "$ToMaid").asSubclass(Event.class), getMaid, getData, true);
            Diagnostics.info("MAID_ADAPTER_READY", "api", "MaidAndItemTransformEvent");
        } catch (ReflectiveOperationException | LinkageError e) {
            Diagnostics.warn("MAID_ADAPTER_UNAVAILABLE",e,"fallback","UUID-and-ForgeData-only");
        }
    }
    private static <E extends Event> void listen(Class<E> type, Method maid, Method data, boolean restoring) {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST,false,type,event -> {
            try {
                Entity entity = (Entity) maid.invoke(event);
                if (!(entity.level() instanceof ServerLevel level)) return;
                CompoundTag tag = (CompoundTag) data.invoke(event);
                if (restoring) {
                    CompoundTag forgeData = tag.getCompound("ForgeData");
                    UUID id = tag.hasUUID(EntityIdentity.KEY) ? tag.getUUID(EntityIdentity.KEY)
                        : forgeData.hasUUID(EntityIdentity.KEY) ? forgeData.getUUID(EntityIdentity.KEY)
                        : tag.hasUUID("UUID") ? tag.getUUID("UUID") : null;
                    if (id == null) return;
                    // Film uses readAdditionalSaveData; photo uses load. Cover both, before either call.
                    EntityIdentity.data(entity).putUUID(EntityIdentity.KEY,id);
                    forgeData.putUUID(EntityIdentity.KEY,id); tag.put("ForgeData",forgeData);
                    Diagnostics.info("MAID_RESTORE_IDENTITY","binding",id,"provisionalEntity",entity.getUUID());
                } else {
                    UUID id = EntityIdentity.existing(entity);
                    ServerRuntime runtime = ServerRuntime.get(level.getServer());
                    if (!runtime.store().tracks(id)) return;
                    tag.putUUID(EntityIdentity.KEY,id);
                    runtime.markState(entity,Availability.STORED,"maid_to_item");
                    Diagnostics.info("MAID_STORE_IDENTITY","binding",id,"entity",entity.getUUID());
                }
            } catch (ReflectiveOperationException | RuntimeException e) {
                Diagnostics.warn("MAID_ADAPTER_ERROR",e,"restoring",restoring);
            }
        });
    }
}
