package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.HashSet;
import java.util.Set;

/** The native respawn packet already builds the world; retain its key for subsequent native drafts. */
@Mixin(value=ClientPacketListener.class,remap=false)
public abstract class ParallelClientDimensionMixin {
    @Shadow private Set<ResourceKey<Level>> f_104902_;
    @Inject(method="m_7992_",at=@At("RETURN"),remap=false)
    private void rtaddon$visited(ClientboundRespawnPacket packet,CallbackInfo ci) {
        if(WorldMountAdapter.id(packet.getDimension().location())==null||f_104902_.contains(packet.getDimension()))return;
        Set<ResourceKey<Level>> known=new HashSet<>(f_104902_);known.add(packet.getDimension());f_104902_=known;
    }
}
