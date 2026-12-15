/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 外部入口：Forge 事件订阅；维护事件优先级和注册位置时一并核对以下服务调用。
 * 本类直接引用：
 * {@code RickTechnologyAddon.java}、{@code phase/VoidState.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.phase.VoidState;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** One precomputed translucent texture. No per-frame image generation, scans or vertex grid. */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,bus=Mod.EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
public final class VoidOverlay {
    private static final ResourceLocation TEXTURE=new ResourceLocation(RickTechnologyAddon.ID,"textures/gui/void_vignette.png");
    @SubscribeEvent public static void overlays(RegisterGuiOverlaysEvent event){
        event.registerBelowAll("void_phase",(gui,g,partial,width,height)->{
            var player=Minecraft.getInstance().player;if(player==null)return;
            float amount=PhaseAppearance.amount(player,partial);if(amount<=0)return;
            float[] old=RenderSystem.getShaderColor().clone();
            RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();
            try{
                g.setColor(old[0],old[1],old[2],old[3]*amount);
                g.blit(TEXTURE,0,0,width,height,0,0,512,512,512,512);
            }finally{g.setColor(old[0],old[1],old[2],old[3]);RenderSystem.disableBlend();}
        });
    }
}
