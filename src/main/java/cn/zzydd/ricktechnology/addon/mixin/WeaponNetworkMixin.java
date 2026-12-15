package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.mcmod.rick_technology.network.*;
import cn.zzydd.ricktechnology.addon.weapon.WeaponService;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 这里的代码对本体产生了修改：服务端拒绝杀伤枪面板写入及名单查询，防止伪造UI请求。
 * 与客户端 WeaponControls 和 ModNetworkingMixin 的开门限制联动；本体文件不改。
 */
@Mixin(targets="cn.zzydd.mcmod.rick_technology.network.ModNetworking",remap=false)
public abstract class WeaponNetworkMixin {
    private static boolean locked(ServerPlayer p,InteractionHand hand){return p!=null&&WeaponService.locked(p.getItemInHand(hand));}
    @Inject(method="requestWaypoints",at=@At("HEAD"),cancellable=true,remap=false)
    private static void list(WaypointListRequestPayload msg,ServerPlayer p,CallbackInfo ci){if(locked(p,msg.hand()))ci.cancel();}
    @Inject(method="mutateWaypoint",at=@At("HEAD"),cancellable=true,remap=false)
    private static void waypoint(WaypointMutationPayload msg,ServerPlayer p,CallbackInfo ci){if(locked(p,msg.hand()))ci.cancel();}
    @Inject(method="orderWaypoint",at=@At("HEAD"),cancellable=true,remap=false)
    private static void order(WaypointOrderPayload msg,ServerPlayer p,CallbackInfo ci){if(locked(p,msg.hand()))ci.cancel();}
    @Inject(method="requestPortalHistory",at=@At("HEAD"),cancellable=true,remap=false)
    private static void history(PortalHistoryListRequestPayload msg,ServerPlayer p,CallbackInfo ci){if(locked(p,msg.hand()))ci.cancel();}
    @Inject(method="mutatePortalHistory",at=@At("HEAD"),cancellable=true,remap=false)
    private static void historyEdit(PortalHistoryMutationPayload msg,ServerPlayer p,CallbackInfo ci){if(locked(p,msg.hand()))ci.cancel();}
    @Inject(method="requestRandomTarget",at=@At("HEAD"),cancellable=true,remap=false)
    private static void random(RandomPortalTargetRequestPayload msg,ServerPlayer p,CallbackInfo ci){if(locked(p,msg.hand()))ci.cancel();}
}
