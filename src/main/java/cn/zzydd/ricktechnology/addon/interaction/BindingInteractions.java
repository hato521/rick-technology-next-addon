/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 外部入口：Forge 事件订阅；维护事件优先级和注册位置时一并核对以下服务调用。
 * 本类直接引用：
 * {@code network/AddonNetwork.java}、{@code Diagnostics.java}、{@code server/EntityResolver.java}
 * {@code RickTechnologyAddon.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.interaction;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.server.EntityResolver;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.UUID;

/** Consumes only sneak + supported gun + entity; ordinary item use stays with the base mod. */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,bus=Mod.EventBusSubscriber.Bus.FORGE)
public final class BindingInteractions {
    private static UUID lastRequested;
    private static long lastRequestNanos;
    private BindingInteractions() {}

    /** Client thread only; the two interaction event variants share deduplication. */
    private static void requestFromClient(UUID entity) {
        long now=System.nanoTime();
        if (entity.equals(lastRequested) && now-lastRequestNanos<300_000_000L) return;
        lastRequested=entity;lastRequestNanos=now;
        AddonNetwork.send(new AddonNetwork.Bind(entity));
        Diagnostics.debug("BIND_REQUESTED","entity",entity);
    }

    @SubscribeEvent(priority=EventPriority.HIGH)
    public static void interact(PlayerInteractEvent.EntityInteract event) {
        consumeBindingGesture(event,event.getTarget());
    }

    @SubscribeEvent(priority=EventPriority.HIGH)
    public static void interactSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        consumeBindingGesture(event,event.getTarget());
    }

    private static void consumeBindingGesture(PlayerInteractEvent event,Entity target) {
        if (!event.getEntity().isShiftKeyDown() || !EntityResolver.supportedGun(event.getItemStack())) return;
        boolean client=event.getLevel().isClientSide;
        // Cancellation defaults to PASS, which lets Minecraft fall through to Item.use (the panel).
        event.setCancellationResult(InteractionResult.sidedSuccess(client));
        event.setCanceled(true);
        // The vanilla entity packet was already sent before the client event. Consume it server-side
        // too, but bind exclusively through our existing validated request to avoid duplicate writes.
        if (client&&!cn.zzydd.ricktechnology.addon.upgrade.ModuleStore.targetingLocked(
                event.getEntity().getMainHandItem(),event.getEntity().getOffhandItem())) requestFromClient(target.getUUID());
        Diagnostics.info("BIND_INTERACTION_CONSUMED","side",event.getSide(),"entity",target.getUUID(),"hand",event.getHand());
    }
}
