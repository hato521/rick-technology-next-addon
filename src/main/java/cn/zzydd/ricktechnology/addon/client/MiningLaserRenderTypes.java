package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.resources.ResourceLocation;
import java.util.List;

/** Texture passes used only by MiningLaserRenderer. Adapted from MiningGadgets, MIT:
 * https://github.com/Direwolf20-MC/MiningGadgets/blob/5c601ead60fd2d68a6b8e4fbe66fee1c972b54fa/src/main/java/com/direwolf20/mininggadgets/client/renderer/MyRenderType.java
 * Copyright 2019 Direwolf20; full notice: META-INF/licenses/MiningGadgets.txt.
 */
final class MiningLaserRenderTypes extends RenderType {
    static final RenderType GLOW=beam("glow","laser_glow.png");
    static final RenderType SHELL=beam("shell","laser2.png");
    static final RenderType CORE=beam("core","laser.png");

    private MiningLaserRenderTypes(String name,VertexFormat format,VertexFormat.Mode mode,int size,
            boolean crumbling,boolean sorted,Runnable setup,Runnable clear){
        super(name,format,mode,size,crumbling,sorted,setup,clear);
    }
    private static RenderType beam(String layer,String texture){
        // Use the public RenderType constructor, avoiding an extra accessor for the private
        // vanilla composite factory. Each setup shard is paired with its own reset shard.
        List<RenderStateShard> states=List.of(new TextureStateShard(new ResourceLocation(RickTechnologyAddon.ID,
            "textures/weapon/mining_laser/"+texture),false,false),POSITION_COLOR_TEX_SHADER,
            TRANSLUCENT_TRANSPARENCY,LEQUAL_DEPTH_TEST,NO_CULL,NO_LIGHTMAP,NO_OVERLAY,
            COLOR_WRITE,DEFAULT_TEXTURING,MAIN_TARGET);
        // Unlike the original gadget overlay, combat beams must remain hidden by walls.
        return new MiningLaserRenderTypes("rtaddon_mining_laser_"+layer,DefaultVertexFormat.POSITION_COLOR_TEX,
            VertexFormat.Mode.QUADS,256,false,false,
            ()->states.forEach(RenderStateShard::setupRenderState),
            ()->states.forEach(RenderStateShard::clearRenderState));
    }
}
