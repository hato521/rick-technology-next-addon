/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 注入注册见 src/main/resources/rick_technology_addon.mixins.json；方法名、描述符与位置见本类注解。
 * 本类直接引用：
 * {@code phase/VoidAccess.java}、{@code phase/VoidGeometry.java}、{@code phase/VoidPhase.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.phase.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(value=Player.class,remap=false)
public abstract class VoidPlayerMixin implements VoidAccess {
    @Unique private byte rtaddon$phase;
    @Unique private int rtaddon$depth=8;
    @Unique private boolean rtaddon$bound,rtaddon$breaking,rtaddon$wall,rtaddon$recover;
    @Unique private Vec3 rtaddon$origin;
    @Unique private PhaseSpeedSample rtaddon$speed;
    public void rtaddon$voidSpeed(PhaseSpeedSample sample){rtaddon$speed=sample;}
    public double rtaddon$voidReduction(){
        // Observers only receive the public phase state. Movement prediction is private to the owner.
        if(rtaddon$speed==null)return cn.zzydd.ricktechnology.addon.config.PhaseSpeed.DEFAULTS.reduction(Long.MAX_VALUE,rtaddon$wall);
        Player p=(Player)(Object)this;
        return rtaddon$speed.reduction(p.level().getGameTime(),rtaddon$wall);
    }
    public byte rtaddon$voidMode(){return rtaddon$phase;}
    public void rtaddon$voidMode(byte value){rtaddon$phase=value;if(value==0)rtaddon$speed=null;}
    public boolean rtaddon$voidBound(){return rtaddon$bound;}
    public void rtaddon$voidBound(boolean value){rtaddon$bound=value;}
    public int rtaddon$voidDepth(){return rtaddon$depth;}
    public void rtaddon$voidDepth(int value){rtaddon$depth=value;}
    public boolean rtaddon$voidBreaking(){return rtaddon$breaking;}
    public void rtaddon$voidBreaking(boolean value){rtaddon$breaking=value;}
    public Vec3 rtaddon$voidOrigin(){return rtaddon$origin;}
    public void rtaddon$voidOrigin(Vec3 value){rtaddon$origin=value;}
    public boolean rtaddon$voidWall(){return rtaddon$wall;}
    public void rtaddon$voidWall(boolean value){rtaddon$wall=value;}
    public boolean rtaddon$voidRecovery(){return rtaddon$recover;}
    public void rtaddon$voidRecovery(boolean value){rtaddon$recover=value;}
    @Inject(method="m_7023_",at=@At("HEAD"),remap=false)
    private void rtaddon$phaseTravel(Vec3 input,CallbackInfo ci){
        if(rtaddon$phase!=0)rtaddon$wall=new VoidGeometry(((Player)(Object)this).level()).inside((Player)(Object)this);
    }
    @Inject(method="m_142319_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$noVibrations(CallbackInfoReturnable<Entity.MovementEmission> ci){if(rtaddon$phase!=0)ci.setReturnValue(Entity.MovementEmission.NONE);}
    @Inject(method="m_36277_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$noTouch(Entity other,CallbackInfo ci){if(rtaddon$phase!=0)ci.cancel();}
    @Inject(method="m_7601_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$noWeb(BlockState state,Vec3 slow,CallbackInfo ci){if(rtaddon$phase!=0)ci.cancel();}
    @Inject(method="m_7380_",at=@At("RETURN"),remap=false)
    private void rtaddon$phaseSave(CompoundTag tag,CallbackInfo ci){
        // Forge already copied persistent data. A rescue receipt can outlive active phasing.
        if((Object)this instanceof net.minecraft.server.level.ServerPlayer player)
            VoidPhase.saveSnapshot(player,tag);
        if(rtaddon$phase!=0||rtaddon$recover)tag.putBoolean("rick_technology_addon:void_recovery",true);
        else tag.remove("rick_technology_addon:void_recovery");
    }
    @Inject(method="m_7378_",at=@At("RETURN"),remap=false)
    private void rtaddon$phaseLoad(CompoundTag tag,CallbackInfo ci){rtaddon$voidMode((byte)0);rtaddon$recover=tag.getBoolean("rick_technology_addon:void_recovery");}
}
