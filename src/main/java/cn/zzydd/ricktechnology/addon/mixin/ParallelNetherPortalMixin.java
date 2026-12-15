package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.UniversePortals;
import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** 【主附属】保留原版门等待、冷却和乘客约束，仅替换平行宇宙目标解析。 */
@Mixin(value = Entity.class, remap = false)
public abstract class ParallelNetherPortalMixin {
    @Redirect(method = "m_20157_", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/MinecraftServer;m_129880_(Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/server/level/ServerLevel;"), remap = false)
    private ServerLevel rtaddon$localNether(MinecraftServer server, ResourceKey<Level> key) {
        return UniversePortals.netherLookup((Entity) (Object) this, server, key);
    }
    @WrapOperation(method = "m_20157_", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/Entity;m_5489_(Lnet/minecraft/server/level/ServerLevel;)Lnet/minecraft/world/entity/Entity;"), remap = false)
    private Entity rtaddon$prepareNether(Entity entity, ServerLevel target, Operation<Entity> original) {
        if (WorldMountAdapter.id(entity.level()) == null) return original.call(entity, target);
        UniversePortals.nether(entity);
        return entity;
    }
}
