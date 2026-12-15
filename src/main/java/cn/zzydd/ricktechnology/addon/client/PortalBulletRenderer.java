package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.weapon.PortalBullet;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/** Authorized M79 static geometry tinted by gun color; TACZ's tracer keeps its original .357 color.
 * Linked: WeaponVisuals registration, PortalBullet full-speed sync and ProjectileMesh; no independent shot trail.
 * https://github.com/MCModderAnchor/TACZ/tree/b482eff8c94a733ac8d0910193fca3893954027c
 * https://github.com/Mercurows/SuperbWarfare/tree/44ec4ace8ec662818a7a9eb5d82513af43bb10db
 */
final class PortalBulletRenderer extends EntityRenderer<PortalBullet> {
    private static final ResourceLocation GRENADE_TEXTURE=asset("textures/projectile/m79.png");
    private static final ResourceLocation TRACER_TEXTURE=asset("textures/projectile/rhino_tracer.png");
    private final ProjectileMesh grenade;
    private static ProjectileMesh tracer;
    PortalBulletRenderer(EntityRendererProvider.Context context){
        super(context);shadowRadius=0;
        var resources=Minecraft.getInstance().getResourceManager();
        grenade=ProjectileMesh.load(resources,asset("models/projectile/m79.json"));
        tracer=ProjectileMesh.load(resources,asset("models/projectile/rhino_tracer.json"));
    }
    private static ResourceLocation asset(String path){return new ResourceLocation(RickTechnologyAddon.ID,path);}
    @Override public ResourceLocation getTextureLocation(PortalBullet bullet){return bullet.blast()?GRENADE_TEXTURE:TRACER_TEXTURE;}
    @Override public void render(PortalBullet bullet,float yaw,float partial,PoseStack pose,MultiBufferSource buffers,int light){
        Vec3 velocity=bullet.getDeltaMovement();if(velocity.lengthSqr()<1e-12)return;
        pose.pushPose();
        if(bullet.blast()){
            grenadePose(pose,velocity,bullet.getBbHeight());
            grenade.render(pose,buffers.getBuffer(RenderType.entityCutout(GRENADE_TEXTURE)),light,bullet.yellow());
        }else{
            Vec3 movement=lightSegment(bullet,partial);
            drawTracer(pose,buffers,movement.scale(-1),Vec3.ZERO,bullet.yellow(),movement.length());
        }
        pose.popPose();super.render(bullet,yaw,partial,pose,buffers,light);
    }
    static Vec3 lightSegment(PortalBullet bullet,float partial){
        Vec3 movement=bullet.position().subtract(new Vec3(bullet.xo,bullet.yo,bullet.zo));
        if(movement.lengthSqr()>32*32)return Vec3.ZERO;
        return movement.scale(Math.max(0,Math.min(1,partial))*.85);
    }
    static RenderType tracerType(){return RenderType.entityTranslucent(TRACER_TEXTURE);}
    static void drawTracer(PoseStack pose,MultiBufferSource buffers,Vec3 from,Vec3 to,boolean yellow,double distance){
        if(tracer==null)return;Vec3 delta=to.subtract(from);double length=delta.length();if(length<1e-7)return;
        pose.pushPose();Vec3 center=from.add(to).scale(.5);pose.translate(center.x,center.y,center.z);orient(pose,delta);
        float width=.005F*(float)Math.max(1,Math.min(32,distance/3.5));
        pose.scale(width,width,(float)length);
        // Rhino's .357 MAG display uses #ffe09e; only the M79 shell adopts the portal gun tint.
        // https://github.com/MCModderAnchor/TACZ/blob/b482eff8c94a733ac8d0910193fca3893954027c/src/main/resources/assets/tacz/custom/tacz_default_gun/assets/tacz/display/ammo/357mag_display.json
        tracer.render(pose,buffers.getBuffer(tracerType()),LightTexture.FULL_BRIGHT,1,224/255F,158/255F);pose.popPose();
    }
    private static void orient(PoseStack pose,Vec3 direction){
        pose.mulPose(Axis.YP.rotation((float)Math.atan2(direction.x,direction.z)));
        pose.mulPose(Axis.XP.rotation((float)-Math.atan2(direction.y,direction.horizontalDistance())));
    }
    static void grenadePose(PoseStack pose,Vec3 direction,float height){
        // BasicProjectileRenderer: half-height translation, yaw, -pitch+180 X, then 180 Z.
        // ProjectileMesh converts the Bedrock root -90 X to +90 X; its nose (-Y) then points -Z.
        // https://github.com/Mercurows/SuperbWarfare/blob/44ec4ace8ec662818a7a9eb5d82513af43bb10db/src/main/kotlin/com/atsuishio/superbwarfare/client/renderer/projectile/BasicProjectileRenderer.kt
        pose.translate(0,height*.5,0);orient(pose,direction);
        pose.mulPose(Axis.XP.rotationDegrees(180));pose.mulPose(Axis.ZP.rotationDegrees(180));
    }
}
