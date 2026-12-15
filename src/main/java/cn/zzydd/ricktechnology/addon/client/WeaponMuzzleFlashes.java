package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** ClientWeaponFeedback -> third-person muzzle flash at the server's physical muzzle.
 * WeaponPresentation renders the local first-person flash with the held gun's recoil transform.
 * Shared ShotTrailCache gives a bounded first-frame opportunity and clears on world changes.
 * Authorized texture: https://github.com/MCModderAnchor/TACZ/tree/b482eff8c94a733ac8d0910193fca3893954027c
 */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,value=Dist.CLIENT)
public final class WeaponMuzzleFlashes {
    private static final ShotTrailCache<AddonNetwork.WeaponFired> CACHE=new ShotTrailCache<>();
    private static final RenderType TYPE=RenderType.entityTranslucentEmissive(new ResourceLocation(
        RickTechnologyAddon.ID,"textures/weapon/rhino_muzzle_flash.png"));
    private static boolean overflowReported;
    private WeaponMuzzleFlashes(){}
    private static void sync(){if(CACHE.world(Minecraft.getInstance().level))overflowReported=false;}
    static void receive(AddonNetwork.WeaponFired shot){
        sync();if(!CACHE.add(shot,System.nanoTime())&&!overflowReported){
            overflowReported=true;Diagnostics.warn("WEAPON_FLASH_CACHE_FULL","capacity",ShotTrailCache.CAPACITY);
        }
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event){if(event.phase==TickEvent.Phase.END)sync();}
    @SubscribeEvent public static void render(RenderLevelStageEvent event){
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_PARTICLES)return;
        sync();var mc=Minecraft.getInstance();if(mc.level==null)return;
        var frame=CACHE.frame(System.nanoTime());if(frame.isEmpty())return;
        var pose=event.getPoseStack();var buffers=mc.renderBuffers().bufferSource();
        for(var entry:frame){
            var shot=entry.value();
            if(mc.player!=null&&mc.player.getUUID().equals(shot.owner())&&mc.getCameraEntity()==mc.player
                    &&mc.options.getCameraType().isFirstPerson())continue;
            var point=shot.muzzle().subtract(event.getCamera().getPosition());
            pose.pushPose();
            try{
                pose.translate(point.x,point.y,point.z);pose.mulPose(event.getCamera().rotation());
                var vertices=buffers.getBuffer(TYPE);var p=pose.last();
                float red=1,green=1,blue=1;
                vertex(vertices,p,-.175f,-.175f,0,1,red,green,blue);
                vertex(vertices,p,.175f,-.175f,1,1,red,green,blue);
                vertex(vertices,p,.175f,.175f,1,0,red,green,blue);
                vertex(vertices,p,-.175f,.175f,0,0,red,green,blue);
            }finally{pose.popPose();}
        }
        buffers.endBatch(TYPE);CACHE.rendered(frame,System.nanoTime());
    }
    private static void vertex(VertexConsumer vertices,com.mojang.blaze3d.vertex.PoseStack.Pose pose,
            float x,float y,float u,float v,float r,float g,float b){
        vertices.vertex(pose.pose(),x,y,0).color(r,g,b,1).uv(u,v).overlayCoords(OverlayTexture.NO_OVERLAY)
            .uv2(LightTexture.FULL_BRIGHT).normal(pose.normal(),0,0,1).endVertex();
    }
}
