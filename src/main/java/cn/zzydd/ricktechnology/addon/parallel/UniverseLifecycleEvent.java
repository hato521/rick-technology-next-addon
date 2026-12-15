package cn.zzydd.ricktechnology.addon.parallel;

import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/** Server-thread notifications. Cancel Collection to retain an instance while allowing sleep.
 * Explicit administrative deletion bypasses collection claims. Deleted follows successful disk removal. */
public abstract class UniverseLifecycleEvent extends Event {
    public final MinecraftServer server;
    public final UUID instance;
    private UniverseLifecycleEvent(MinecraftServer server, UUID instance) {
        this.server = server;
        this.instance = instance;
    }
    @Cancelable public static final class Collection extends UniverseLifecycleEvent {
        public Collection(MinecraftServer server, UUID instance) { super(server, instance); }
    }
    public static final class Deleted extends UniverseLifecycleEvent {
        public Deleted(MinecraftServer server, UUID instance) { super(server, instance); }
    }
    static boolean retained(MinecraftServer server, UUID instance) {
        return MinecraftForge.EVENT_BUS.post(new Collection(server, instance));
    }
}
