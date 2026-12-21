package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.mcmod.rick_technology.api.RickDiagnostics;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 【主附属】局部观察 MinecraftServer.runServer 的原生异常日志调用，
 * 不捕获 tick、不取消崩溃或停服流程、不改变原生日志；由本体识别已登记来源并统一去重。
 * 联动入口：RickDiagnostics.observeServerError、本体 GameLogBridge 的原因链归属判定。
 * 注册由 rick_technology_addon.mixins.json 接入。
 */
@Mixin(value=MinecraftServer.class,remap=false)
public abstract class ServerErrorLogMixin {
    @WrapOperation(method="m_130011_",at=@At(value="INVOKE",
        target="Lorg/slf4j/Logger;error(Ljava/lang/String;Ljava/lang/Throwable;)V",remap=false),require=1,remap=false)
    private void rtaddon$retainServerError(Logger logger,String message,Throwable error,Operation<Void> original) {
        RickDiagnostics.observeServerError(message,error,()->original.call(logger,message,error));
    }
}
