/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 注入注册见 src/main/resources/rick_technology_addon.mixins.json；方法名、描述符与位置见本类注解。
 * 本类直接引用：
 * {@code phase/VoidPhase.java}、{@code phase/VoidState.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.phase.*;
import cn.zzydd.ricktechnology.addon.weapon.SpringRecoil;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=ServerGamePacketListenerImpl.class,remap=false)
public abstract class VoidConnectionMixin {
    @Shadow public ServerPlayer f_9743_;
    @Shadow private boolean f_9736_;
    @Shadow private int f_9737_;
    @Inject(method="m_9933_",at=@At("HEAD"),remap=false)
    private void rtaddon$phaseFlightWatch(CallbackInfo ci){
        if(VoidState.active(f_9743_)){f_9736_=false;f_9737_=0;}
    }
    @Inject(method="m_7185_",at=@At(value="INVOKE_ASSIGN",target="Lnet/minecraft/server/network/ServerGamePacketListenerImpl;m_143609_(D)D",ordinal=1),cancellable=true,remap=false)
    private void rtaddon$phaseMove(ServerboundMovePlayerPacket packet,CallbackInfo ci,
            @Local(ordinal=0) double x,@Local(ordinal=1) double y,@Local(ordinal=2) double z){
        // Reuse the actual 1.20.1 handleMovePlayer locals after X/Y/Z validation and clamping.
        // VoidPhase.allowMove must never query geometry from raw packet coordinates. No second
        // packet read, finite check or clamp; native speed/teleport/rotation checks still own movement.
        if(VoidState.active(f_9743_)&&!VoidPhase.allowMove(f_9743_,new net.minecraft.world.phys.Vec3(x,y,z)))ci.cancel();
    }
    @Inject(method="m_7502_",at=@At(value="INVOKE",target="Lnet/minecraft/network/protocol/PacketUtils;m_131359_(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V",shift=At.Shift.AFTER),cancellable=true,remap=false)
    private void rtaddon$phaseDrop(net.minecraft.network.protocol.game.ServerboundPlayerActionPacket packet,CallbackInfo ci){
        if(!VoidState.active(f_9743_))return;
        var action=packet.getAction();
        if(action==net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.DROP_ITEM
                ||action==net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS){
            f_9743_.containerMenu.sendAllDataToRemote();ci.cancel();
        }
    }
    @Inject(method="m_5914_",at=@At(value="INVOKE",target="Lnet/minecraft/network/protocol/PacketUtils;m_131359_(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V",shift=At.Shift.AFTER),cancellable=true,remap=false)
    private void rtaddon$phaseInventoryDrop(net.minecraft.network.protocol.game.ServerboundContainerClickPacket packet,CallbackInfo ci){
        if(VoidState.active(f_9743_)&&(packet.getClickType()==net.minecraft.world.inventory.ClickType.THROW||packet.getSlotNum()==-999)){
            f_9743_.containerMenu.sendAllDataToRemote();ci.cancel();
        }
    }
    @Redirect(method="m_7185_",at=@At(value="FIELD",target="Lnet/minecraft/server/level/ServerPlayer;f_19794_:Z"),remap=false)
    private boolean rtaddon$allowPhaseOverlap(ServerPlayer p){return p.noPhysics||VoidState.active(p);}
    @Inject(method="m_7185_",at=@At("RETURN"),remap=false)
    private void rtaddon$phaseFloating(ServerboundMovePlayerPacket packet,CallbackInfo ci){
        // SpringFallMixin confirms one measured rise per server-authorized airborne shot.
        // Keep the vanilla speed, collision, ground and position handling intact.
        boolean spring=f_9743_ instanceof SpringRecoil.Brake brake&&brake.rtaddon$consumeSpringLift();
        if(spring||VoidState.active(f_9743_)){f_9736_=false;f_9737_=0;}
    }
}
