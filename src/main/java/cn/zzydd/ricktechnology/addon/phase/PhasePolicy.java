package cn.zzydd.ricktechnology.addon.phase;

import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.server.ServerLifecycleHooks;

/** The config watcher can be off-thread. Visibility changes take effect on the current server. */
public final class PhasePolicy {
    private PhasePolicy(){}
    public static void send(ServerPlayer player){AddonNetwork.send(player,new AddonNetwork.PhaseOpacity(AddonConfig.settings().voidPhase().opacityPercent()));}
    public static void broadcast(){
        var server=ServerLifecycleHooks.getCurrentServer();
        if(server!=null)server.execute(()->{
            if(ServerLifecycleHooks.getCurrentServer()!=server)return;
            for(var player:server.getPlayerList().getPlayers()){
                PhaseTargeting.hideNow(player);
                send(player);
            }
        });
    }
}
