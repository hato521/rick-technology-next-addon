package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.api.GunMounts;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.util.function.IntFunction;

/** FailureSmoke's actual submitted billboard geometry, isolated from the live client for checks.
 * The final native OBJ pose locates the emitting muzzle; the camera supplies world-up in view space.
 * Cloud dimensions are blocks, not raw OBJ units. Applying item scale a second time made beta4's
 * active yellow/green clouds five/four times too small to read as an ascending plume.
 */
public final class FailureSmokeGeometry {
    private FailureSmokeGeometry(){}
    public static void render(Matrix4f matrix,Vector3f up,GunMounts.Point muzzle,boolean yellow,double elapsed,IntFunction<VertexConsumer> buffers){
        // Use the emitter of the model in this draw call. Only the .12-unit clearance follows item scale.
        Vector3f origin=new Vector3f(muzzle.x()-.12f,muzzle.y(),muzzle.z());
        matrix.transformPosition(origin);
        float red=yellow?1:.48f,green=yellow?.79f:.93f,blue=yellow?.24f:.54f;
        for(int index=0;index<FailureSmokeShape.PUFFS;index++){
            var puff=FailureSmokeShape.puff(index,elapsed);if(puff==null)continue;
            var center=new Vector3f(up).mul(puff.y()).add(origin).add(puff.x(),0,puff.z());
            quad(buffers.apply(puff.frame()),center,puff.size(),puff.roll(),red,green,blue,puff.alpha());
        }
    }
    private static void quad(VertexConsumer vertices,Vector3f center,float size,float roll,float r,float g,float b,float alpha){
        float cos=(float)Math.cos(roll),sin=(float)Math.sin(roll);
        vertex(vertices,center,-size,-size,0,1,cos,sin,r,g,b,alpha);
        vertex(vertices,center,size,-size,1,1,cos,sin,r,g,b,alpha);
        vertex(vertices,center,size,size,1,0,cos,sin,r,g,b,alpha);
        vertex(vertices,center,-size,size,0,0,cos,sin,r,g,b,alpha);
    }
    private static void vertex(VertexConsumer vertices,Vector3f center,float x,float y,float u,float v,float cos,float sin,
            float r,float g,float b,float alpha){
        // Already transformed positions: no second pose multiplication, and positive-Z winding faces the camera.
        vertices.vertex(center.x+x*cos-y*sin,center.y+x*sin+y*cos,center.z)
            .color(r,g,b,alpha).uv(u,v).overlayCoords(OverlayTexture.NO_OVERLAY)
            .uv2(LightTexture.FULL_BRIGHT).normal(0,0,1).endVertex();
    }
}
