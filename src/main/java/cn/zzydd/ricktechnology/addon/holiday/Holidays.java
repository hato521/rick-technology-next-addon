package cn.zzydd.ricktechnology.addon.holiday;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.holiday.decoy.DecoyService;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.weapon.WeaponService;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.time.Clock;
import java.time.LocalDate;
import java.util.concurrent.ThreadLocalRandom;

/** Only the server samples the host clock. A remote client learns the current window from message 44. */
@Mod.EventBusSubscriber(modid = RickTechnologyAddon.ID)
public final class Holidays {
    private Holidays() {}
    public record Window(Holiday holiday, long token) {}
    private static final Window CLOSED = new Window(Holiday.NONE, 0);
    private static volatile Window remote = CLOSED;
    private static volatile Window local = CLOSED;
    private static volatile MinecraftServer owner;
    private static Clock clock;
    private static LocalDate lastDay;

    public static boolean active(MinecraftServer server, Holiday holiday) {
        return server != null && server == owner && local.holiday == holiday;
    }

    // The same Halloween keeps its first visit across relogs, restarts and clock rewinds.
    // Session effects, in contrast, must stop when the calendar window token changes.
    public static int activeYear(MinecraftServer server, Holiday holiday) {
        return holiday != Holiday.NONE && active(server,holiday) && lastDay != null ? lastDay.getYear() : 0;
    }

    public static long token(MinecraftServer server, Holiday holiday) {
        return active(server,holiday) ? local.token : 0L;
    }

    public static long clientToken(Holiday holiday) {
        Window window = remote;
        return window.holiday == holiday ? window.token : 0L;
    }

    public static boolean active(Holiday holiday) { return remote.holiday == holiday; }
    public static Holiday client() { return remote.holiday; }
    public static boolean receive(Window value) {
        Window old = remote;
        remote = value;
        return !old.equals(value);
    }
    public static void disconnected() { remote = CLOSED; }

    // Gun stacks are read by both logical sides, even inside one JVM. The packet mirror never authorizes a shot.
    public static long aprilToken() {
        MinecraftServer server = owner;
        Window window = server != null && server.isSameThread() ? local : remote;
        return window.holiday == Holiday.APRIL ? window.token : 0L;
    }

    @SubscribeEvent public static void start(ServerStartingEvent event) {
        owner = event.getServer();
        clock = Clock.systemDefaultZone();
        lastDay = null;
        poll(owner);
    }

    private static void poll(MinecraftServer server) {
        LocalDate day = LocalDate.now(clock);
        if (day.equals(lastDay)) return;
        Holiday next = Holiday.on(day);
        LocalDate previousDay = lastDay;
        lastDay = day;
        Window before = local;
        if (next == before.holiday && (next == Holiday.NONE || previousDay != null && previousDay.getYear() == day.getYear())) return;
        // A selector chosen in an earlier April window must never reactivate in a chest or on a borrowed gun.
        local = next == Holiday.NONE ? CLOSED : new Window(next, ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE));
        // Holding the trigger through midnight cannot accidentally fire a different mode.
        if (previousDay != null) WeaponService.stop(server);
        if (before.holiday == Holiday.APRIL) DecoyService.stop(server);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            AddonNetwork.send(p,local);
            if(p.containerMenu instanceof cn.zzydd.ricktechnology.addon.upgrade.UpgradeMenu menu)menu.syncGun(p);
        }
        Diagnostics.debug("HOLIDAY_WINDOW", "day",day,"from",before.holiday,"to",next);
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.START || event.getServer() != owner) return;
        poll(event.getServer());
        if (local.holiday == Holiday.APRIL) DecoyService.tick(event.getServer());
    }

    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent e) {
        if(e.getEntity() instanceof ServerPlayer p && p.server == owner) AddonNetwork.send(p,local);
    }
    private static void leave(Object entity) {
        if(entity instanceof ServerPlayer p && active(p.server,Holiday.APRIL)) DecoyService.leave(p);
    }
    @SubscribeEvent public static void quit(PlayerEvent.PlayerLoggedOutEvent e) { leave(e.getEntity()); }
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent e) { leave(e.getEntity()); }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void death(LivingDeathEvent e) { leave(e.getEntity()); }
    @SubscribeEvent public static void stop(ServerStoppingEvent event) {
        if(event.getServer() != owner) return;
        DecoyService.stop(owner);
        owner = null;
        lastDay = null;
        local = CLOSED;
        lastDay = null;
        clock = null;
    }
}
