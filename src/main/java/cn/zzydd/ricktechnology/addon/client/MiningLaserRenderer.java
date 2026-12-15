package cn.zzydd.ricktechnology.addon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import java.util.Collection;

/** Three textured layers adapted from MiningGadgets (MIT), retaining the addon's pressure colors:
 * https://github.com/Direwolf20-MC/MiningGadgets/blob/5c601ead60fd2d68a6b8e4fbe66fee1c972b54fa/src/main/java/com/direwolf20/mininggadgets/client/renderer/RenderMiningLaser.java
 * Textures: same commit, src/main/resources/assets/mininggadgets/textures/misc/laser{,2,_glow}.png.
 * Copyright 2019 Direwolf20; full notice is shipped at META-INF/licenses/MiningGadgets.txt.
 * Linked callers: WeaponVisuals -> BeamVisualCache; geometry never changes LaserPath or damage.
 */
final class MiningLaserRenderer {
    private MiningLaserRenderer(){}

    static void render(PoseStack pose,Vec3 camera,Collection<BeamVisualCache.Beam> beams,
            long gameTime,float partialTick,MultiBufferSource.BufferSource buffers){
        double time=gameTime+partialTick;
        // Reduce UV phase before converting to float so long-running worlds keep smooth scrolling.
        float scroll=(float)((time*-.02)%1.0);
        float flicker=(float)(.9+.1*Math.sin(time*.99)*Math.sin(time*.3)*Math.sin(time*.1));
        for(int layer=0;layer<3;layer++){
            RenderType type=switch(layer){case 0->MiningLaserRenderTypes.GLOW;
                case 1->MiningLaserRenderTypes.SHELL;default->MiningLaserRenderTypes.CORE;};
            var out=buffers.getBuffer(type);
            for(var beam:beams)for(var segment:beam.segments()){
                Vec3 from=beam.visualStart(segment).subtract(camera),to=segment.end().subtract(camera);
                float width=.018F+beam.stage()*.006F;
                if(layer==0)width*=3.5F*flicker;
                else if(layer==2)width*=.5F;
                float vStart=layer==0?.5F:scroll;
                float vEnd=layer==0?1F:scroll+(float)(from.distanceTo(to)*1.5);
                MiningLaserGeometry.draw(out,pose.last().pose(),from,to,width,vStart,vEnd,
                    255,Math.max(24,255-beam.stage()*38),0,layer==0?178:255);
            }
            // Flush only our current layer: no unrelated world/particle render types are flushed.
            buffers.endBatch(type);
        }
    }
}
