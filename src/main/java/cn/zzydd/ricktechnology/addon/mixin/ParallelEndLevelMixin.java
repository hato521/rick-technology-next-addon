package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndAccess;
import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndService;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.storage.WorldData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 【主附属】仅平行末地隔离运行中龙战保存；不替换主WorldData，不改变原生经验流程。 */
@Mixin(value = ServerLevel.class, remap = false)
public abstract class ParallelEndLevelMixin implements ParallelEndAccess.Level {
    @Shadow(remap = false) @Final private PersistentEntitySectionManager<Entity> f_143244_;
    public PersistentEntitySectionManager<Entity> rtaddon$endEntities() { return f_143244_; }

    @Redirect(method = "m_8806_", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/storage/WorldData;m_5915_(Lnet/minecraft/world/level/dimension/end/EndDragonFight$Data;)V",
        remap = false), remap = false, require = 1)
    private void rtaddon$localDragonSave(WorldData host, EndDragonFight.Data data) {
        if (!ParallelEndService.interceptVanillaSave((ServerLevel)(Object)this)) host.setEndDragonFightData(data);
    }
    @Inject(method = "m_8793_", at = @At("TAIL"), remap = false, require = 1)
    private void rtaddon$endMaterializeTick(CallbackInfo ci) {
        ParallelEndService.tick((ServerLevel)(Object)this);
    }
}
