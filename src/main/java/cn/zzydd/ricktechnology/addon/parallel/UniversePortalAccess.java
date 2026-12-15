package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/** Existing portals must observe current destination policy, including a lock changed after opening. */
public final class UniversePortalAccess {
    private UniversePortalAccess() {}
    public static boolean allowed(Entity entity,PortalEntity source) {
        var id=WorldMountAdapter.id(source.partnerDimension());
        if(id==null||!(source.level() instanceof ServerLevel level))return true;
        var runtime=UniverseRuntime.get(level.getServer());
        var entry=runtime.catalog().get(id);
        String reason=entry==null||!entry.exists()?"MISSING":
            entry.blocked()||entry.state()==UniverseCatalog.State.DRAINING?"BLOCKED":
            entry.state()==UniverseCatalog.State.FAILED?"PREPARATION_FAILED":null;
        if(reason==null)return true;
        if(entity instanceof ServerPlayer player) {
            var gun=UniverseTravel.capable(player,player.getMainHandItem())?player.getMainHandItem():player.getOffhandItem();
            runtime.reject(player,gun,reason);
        }
        return false;
    }
}
