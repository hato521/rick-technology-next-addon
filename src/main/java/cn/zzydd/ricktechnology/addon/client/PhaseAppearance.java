package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.phase.*;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.*;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;
import java.io.IOException;
import java.lang.Math;
import java.util.Map;
import java.util.WeakHashMap;

/** Shared right-hand reference animation. A single reusable target captures the actual posed skin,
 * equipment, held item and vanilla passes; only the visible screen rectangle is cleared and composed.
 * Call sync from a validated client state packet when an actor has a server-timed transition.
 * Render-thread state only. Damage, phase membership and physics never use this envelope.
 */
@Mod.EventBusSubscriber(modid="rick_technology_addon",bus=Mod.EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
public final class PhaseAppearance {
    private static final Map<LivingEntity,PhaseBlend> STATES=new WeakHashMap<>();
    private static final MultiBufferSource.BufferSource BATCH=MultiBufferSource.immediate(new BufferBuilder(131072));
    private static TextureTarget target;
    private static ShaderInstance shader;
    private static boolean drawing;
    private static int percent=50;
    private PhaseAppearance(){}
    public static void opacity(int value){percent=Math.max(0,Math.min(50,value));}
    public static int opacity(){return percent;}
    public static void sync(LivingEntity entity,PhaseBlend edge){STATES.put(entity,edge);}
    public static void residentChanged(LivingEntity entity,boolean value){
        var edge=entity.tickCount<=1?PhaseBlend.stable(value):
                STATES.getOrDefault(entity,PhaseBlend.stable(!value)).change(entity.level().getGameTime(),value);
        sync(entity,edge);
    }
    public static void clear(){STATES.clear();percent=50;release();}
    private static void release(){if(target!=null){target.destroyBuffers();target=null;}}
    public static boolean supported(Entity entity){return entity instanceof Player || entity instanceof VoidState.PhasedMob;}
    /** Keep the pre-existing view of ordinary out-of-phase entities. A captured actor is composited once. */
    public static boolean vanillaDifference(LivingEntity entity){
        return !drawing && (!supported(entity)||!VoidState.active(entity)) && VoidState.differs(Minecraft.getInstance().getCameraEntity(),entity);
    }
    public static float amount(LivingEntity entity,float partial){
        if(!supported(entity))return 0;
        boolean active=VoidState.active(entity);
        var edge=STATES.get(entity);
        if(edge==null){
            if(!active)return 0;
            edge=PhaseBlend.stable(true);STATES.put(entity,edge);
        }else if(edge.active()!=active){
            edge=edge.change(entity.level().getGameTime(),active);STATES.put(entity,edge);
        }
        float amount=edge.at(entity.level().getGameTime()+partial);
        if(!active&&amount==0)STATES.remove(entity);
        return amount;
    }
    @SubscribeEvent public static void load(RegisterShadersEvent event){
        try{
            event.registerShader(new ShaderInstance(event.getResourceProvider(),"rick_technology_addon:phase_actor",DefaultVertexFormat.POSITION_TEX),
                    ready->{release();shader=ready;Diagnostics.debug("PHASE_ACTOR_SHADER_READY");});
        }catch(IOException ex){shader=null;Diagnostics.error("PHASE_ACTOR_SHADER_FAILED",ex);}
    }
    /** Called by PhaseDispatchMixin before the ordinary dispatcher adds its entity translation. */
    public static boolean render(EntityRenderDispatcher dispatcher,Entity entity,double x,double y,double z,
                                 float yaw,float partial,PoseStack pose,int light){
        if(drawing || !(entity instanceof LivingEntity living) || !supported(entity))return false;
        float amount=amount(living,partial);
        if(amount<=0)return false;
        var viewer=Minecraft.getInstance().getCameraEntity();
        // Two different phased players share a plane: use the original native skin, armor, held item
        // and glint directly. A fully opaque blue scanline silhouette would still look like a ghost.
        if(entity instanceof Player && viewer instanceof Player && viewer!=entity && VoidState.active(viewer)
                && VoidState.active(entity))return false;
        if(amount>=1 && percent==0)return true;
        if(shader==null)return false;
        var mc=Minecraft.getInstance();int w=mc.getMainRenderTarget().width,h=mc.getMainRenderTarget().height;
        Matrix4f mvp=new Matrix4f(RenderSystem.getProjectionMatrix()).mul(RenderSystem.getModelViewMatrix()).mul(pose.last().pose());
        var rect=rectangle(mvp,entity,x,y,z,w,h);
        if(rect==null)return true;
        return capture(entity,partial,amount,percent/100f,rect,w,h,()->dispatcher.render(entity,x,y,z,yaw,partial,pose,BATCH,light));
    }
    /** Holiday snapshots use the real phase material, independently of the server's player visibility.
     * Capture a solid pose and its props together so the compositor applies 50% exactly once. */
    public static boolean glimpse(Player owner,PoseStack pose,net.minecraft.world.phys.Vec3 offset,
                                  float partial,java.util.function.Consumer<MultiBufferSource> draw){
        if(drawing||shader==null)return false;
        var surface=Minecraft.getInstance().getMainRenderTarget();
        int w=surface.width,h=surface.height;
        Matrix4f mvp=new Matrix4f(RenderSystem.getProjectionMatrix()).mul(RenderSystem.getModelViewMatrix()).mul(pose.last().pose());
        int[] rect=rectangle(mvp,owner,offset.x,offset.y,offset.z,w,h);
        return rect==null || capture(owner,partial,1f,.5f,rect,w,h,()->draw.accept(BATCH));
    }

    public static boolean hands(ItemInHandRenderer renderer,float partial,PoseStack pose,LocalPlayer player,int light){
        if(drawing)return false;
        float amount=amount(player,partial);
        if(amount<=0)return false;
        if(amount>=1&&percent==0)return true;
        if(shader==null)return false;
        var surface=Minecraft.getInstance().getMainRenderTarget();int w=surface.width,h=surface.height;
        return capture(player,partial,amount,percent/100f,new int[]{0,0,w,h},w,h,()->renderer.renderHandsWithItems(partial,pose,BATCH,player,light));
    }
    private static boolean capture(Entity entity,float partial,float amount,float visible,int[] rect,int w,int h,Runnable draw){
        int source=GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int read=GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int[] previousBox=new int[4],viewport=new int[4];
        GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX,previousBox);GL11.glGetIntegerv(GL11.GL_VIEWPORT,viewport);
        if(viewport[2]!=w || viewport[3]!=h)return false;
        int l=rect[0],b=rect[1],r=rect[2],t=rect[3];
        boolean clip=GL11.glIsEnabled(GL11.GL_SCISSOR_TEST),blend=GL11.glIsEnabled(GL11.GL_BLEND);
        boolean depth=GL11.glIsEnabled(GL11.GL_DEPTH_TEST),write=GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        int cmp=GL11.glGetInteger(GL11.GL_DEPTH_FUNC),src=GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB),dst=GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int srcA=GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),dstA=GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        int tex0=RenderSystem.getShaderTexture(0),tex1=RenderSystem.getShaderTexture(1);
        var beforeShader=RenderSystem.getShader();
        drawing=true;
        try{
            if(target==null || target.width!=w || target.height!=h){
                release();target=new TextureTarget(w,h,true,Minecraft.ON_OSX);
                target.setFilterMode(GL11.GL_NEAREST);
            }
            if(clip){l=Math.max(l,previousBox[0]);b=Math.max(b,previousBox[1]);r=Math.min(r,previousBox[0]+previousBox[2]);t=Math.min(t,previousBox[1]+previousBox[3]);}
            if(r<=l||t<=b)return true;
            RenderSystem.enableScissor(l,b,r-l,t-b);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER,source);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER,target.frameBufferId);
            GL30.glClearBufferfv(GL11.GL_COLOR,0,new float[]{0,0,0,0});
            GL30.glBlitFramebuffer(l,b,r,t,l,b,r,t,GL11.GL_DEPTH_BUFFER_BIT,GL11.GL_NEAREST);
            draw.run();
            BATCH.endBatch();
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER,source);
            RenderSystem.enableScissor(l,b,r-l,t-b);
            RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();RenderSystem.depthMask(false);
            RenderSystem.enableDepthTest();RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.setShaderTexture(0,target.getColorTextureId());RenderSystem.setShaderTexture(1,target.getDepthTextureId());
            shader.safeGetUniform("Region").set((float)rect[0]/w,(float)rect[1]/h,(float)(rect[2]-rect[0])/w,(float)(rect[3]-rect[1])/h);
            shader.safeGetUniform("Texel").set(1f/w,1f/h);
            long ticks=entity.level().getGameTime();
            shader.safeGetUniform("Effect").set(amount,visible,((ticks%4096)+partial)/20f,(entity.getUUID().hashCode()&1023)/17f);
            RenderSystem.setShader(()->shader);
            var v=Tesselator.getInstance().getBuilder();v.begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_TEX);
            v.vertex(-1,-1,0).uv(0,0).endVertex();v.vertex(1,-1,0).uv(1,0).endVertex();
            v.vertex(1,1,0).uv(1,1).endVertex();v.vertex(-1,1,0).uv(0,1).endVertex();
            BufferUploader.drawWithShader(v.end());
        }finally{
            drawing=false;GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER,source);GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER,read);
            RenderSystem.viewport(viewport[0],viewport[1],viewport[2],viewport[3]);
            if(clip)RenderSystem.enableScissor(previousBox[0],previousBox[1],previousBox[2],previousBox[3]);else RenderSystem.disableScissor();
            RenderSystem.setShaderTexture(0,tex0);RenderSystem.setShaderTexture(1,tex1);RenderSystem.setShader(()->beforeShader);
            RenderSystem.depthMask(write);RenderSystem.depthFunc(cmp);if(depth)RenderSystem.enableDepthTest();else RenderSystem.disableDepthTest();
            RenderSystem.blendFuncSeparate(src,dst,srcA,dstA);if(blend)RenderSystem.enableBlend();else RenderSystem.disableBlend();
        }
        return true;
    }
    private static int[] rectangle(Matrix4f m,Entity e,double x,double y,double z,int w,int h){
        float loX=1,loY=1,hiX=-1,hiY=-1;
        float extent=Math.max(.95f,e.getBbWidth()*1.1f);
        for(int i=0;i<8;i++){
            var p=new Vector4f((float)x+((i&1)==0?-extent:extent),(float)y+((i&2)==0?-.42f:e.getBbHeight()+.48f),
                    (float)z+((i&4)==0?-extent:extent),1).mul(m);
            if(p.w<=.001f)return new int[]{0,0,w,h};
            loX=Math.min(loX,p.x/p.w);loY=Math.min(loY,p.y/p.w);hiX=Math.max(hiX,p.x/p.w);hiY=Math.max(hiY,p.y/p.w);
        }
        int l=Math.max(0,(int)((.5f+.5f*loX)*w)-6),b=Math.max(0,(int)((.5f+.5f*loY)*h)-6);
        int r=Math.min(w,(int)((.5f+.5f*hiX)*w)+7),t=Math.min(h,(int)((.5f+.5f*hiY)*h)+7);
        return r>l&&t>b?new int[]{l,b,r,t}:null;
    }
}
