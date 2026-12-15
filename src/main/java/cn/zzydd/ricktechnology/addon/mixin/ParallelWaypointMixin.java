/** 【本体】休眠宇宙收藏复用原生存储和菜单授权，不挂载世界。 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.mcmod.rick_technology.network.WaypointMutationPayload;
import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypointStore;
import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog;
import cn.zzydd.ricktechnology.addon.parallel.UniverseDimension;
import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import cn.zzydd.ricktechnology.addon.weapon.WeaponService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets="cn.zzydd.mcmod.rick_technology.network.ModNetworking",remap=false)
public abstract class ParallelWaypointMixin {
    @Shadow private static boolean validWaypointMenu(ServerPlayer player,InteractionHand hand){throw new AssertionError();}
    @Shadow private static void sendWaypoints(ServerPlayer player,InteractionHand hand){throw new AssertionError();}
    @Inject(method="mutateWaypoint",at=@At("HEAD"),cancellable=true,remap=false)
    private static void rtaddon$dormant(WaypointMutationPayload payload,ServerPlayer player,CallbackInfo ci) {
        if(player==null||payload.action()==WaypointMutationPayload.Action.DELETE)return;
        var id=WorldMountAdapter.id(payload.dimension());
        // 三个子维度独立挂载。保存本人脚下点需要走本体初拍，只有目标维度自身休眠时才在这里代存。
        if(id==null||player.server.getLevel(WorldMountAdapter.key(id,UniverseDimension.of(payload.dimension())))!=null)return;
        ci.cancel();
        if(!validWaypointMenu(player,payload.hand())||WeaponService.locked(player.getItemInHand(payload.hand())))return;
        var entry=UniverseCatalog.get(player.server).get(id);
        if(entry==null||!entry.exists()||!Level.isInSpawnableBounds(new BlockPos(payload.x(),payload.y(),payload.z())))return;
        switch(payload.action()) {
            case CREATE -> PortalWaypointStore.create(player,payload.name(),payload.x(),payload.y(),payload.z(),payload.dimension(),payload.horizontal(),payload.color());
            case UPDATE -> PortalWaypointStore.update(player,payload.id(),payload.name(),payload.x(),payload.y(),payload.z(),payload.dimension(),payload.horizontal(),payload.color());
            default -> { return; }
        }
        sendWaypoints(player,payload.hand());
    }
}
