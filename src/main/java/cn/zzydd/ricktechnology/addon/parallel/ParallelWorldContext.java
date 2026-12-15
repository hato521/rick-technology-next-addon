package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.WorldData;
import java.util.function.Supplier;

/** Only a ServerLevel constructor observes this scope; BTC's own constructor redirect remains intact. */
public final class ParallelWorldContext {
    private record Construction(MinecraftServer server,WorldData data) {}
    private static final ThreadLocal<Construction> CURRENT=new ThreadLocal<>();
    private ParallelWorldContext(){}
    public static WorldData current(MinecraftServer server) {
        Construction value=CURRENT.get();
        return value!=null&&value.server()==server?value.data():null;
    }
    static <T> T constructing(MinecraftServer server,WorldData data,Supplier<T> action) {
        Construction previous=CURRENT.get();
        CURRENT.set(new Construction(server,data));
        try{return action.get();}
        finally{if(previous==null)CURRENT.remove();else CURRENT.set(previous);}
    }
}
