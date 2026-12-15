/** 与本体联动：只读取支持枪型、维度及已加载实体；不会复制本体发射或自行挂载世界。
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code interaction/BindingInteractions.java}、{@code client/ClientEvents.java}
 * {@code emergency/EmergencyHeat.java}、{@code server/EmergencyService.java}、{@code server/PingService.java}
 * {@code portal/PortalHooks.java}、{@code server/SelectionService.java}、{@code server/ServerRuntime.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.server;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

public final class EntityResolver {
    private EntityResolver() {}
    public static boolean supportedGun(ItemStack stack) {
        return stack.getItem() instanceof PortalGunItem gun
            && (gun.tier() == PortalGunTier.RICK || gun.tier() == PortalGunTier.EVIL_MORTY);
    }
    /** Event-time presence only: at most 37 ordinary slots, no NBT/container recursion or resource queries. */
    public static boolean hasSupportedGun(Inventory inventory) {
        if(supportedGun(inventory.getSelected())||supportedGun(inventory.getItem(40)))return true;
        for(int slot=0;slot<36;slot++)
            if(slot!=inventory.selected&&supportedGun(inventory.getItem(slot)))return true;
        return false;
    }
    public static Entity loaded(MinecraftServer server, java.util.UUID uuid) {
        Entity player = server.getPlayerList().getPlayer(uuid);
        if (player != null) return player;
        for (ServerLevel level : server.getAllLevels()) {
            Entity entity = level.getEntity(uuid);
            if (entity != null) return entity;
        }
        return null;
    }
    public static boolean live(Entity entity) { return entity != null && entity.isAlive() && !entity.isRemoved(); }
    public static ServerLevel level(MinecraftServer server, String dimension) {
        ResourceLocation id = ResourceLocation.tryParse(dimension);
        return id == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION,id));
    }
}
