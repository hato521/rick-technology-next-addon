package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.io.IOException;

/** SuperbWarfare's no-alpha-cutoff particle pass, called by GrenadeVisualParticle.Flare:
 * https://github.com/Mercurows/SuperbWarfare/blob/44ec4ace8ec662818a7a9eb5d82513af43bb10db/src/main/kotlin/com/atsuishio/superbwarfare/client/renderer/ModParticleRenderTypes.kt
 * Copyright SuperbWarfare contributors, LGPL-3.0; bundled notices in META-INF/licenses.
 * This standalone port does not require the donor mod or its optional shader-mod integrations.
 */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,bus=Mod.EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
public final class GrenadeSoftParticles {
    private static ShaderInstance shader;
    private GrenadeSoftParticles(){}
    @SubscribeEvent public static void shaders(RegisterShadersEvent event)throws IOException{
        // Forge 47.4.0's existing String constructor delegates to its namespaced ResourceLocation
        // constructor. Keep that backwards-compatible entry point to avoid adding any ABI shim.
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
            RickTechnologyAddon.ID+":rendertype_particle_soft",DefaultVertexFormat.PARTICLE),value->shader=value);
    }
    static final ParticleRenderType TYPE=new ParticleRenderType(){
        @Override public void begin(BufferBuilder builder,TextureManager textures){
            RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();RenderSystem.depthMask(false);
            RenderSystem.setShaderTexture(0,TextureAtlas.LOCATION_PARTICLES);
            RenderSystem.setShader(()->shader!=null?shader:GameRenderer.getParticleShader());
            builder.begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.PARTICLE);
        }
        @Override public void end(Tesselator tesselator){tesselator.end();}
        @Override public String toString(){return "RTADDON_GRENADE_SOFT_TRANSLUCENT";}
    };
}
