package cn.zzydd.ricktechnology.addon.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** Endpoint-based geometry for MiningLaserRenderer: crossed strips stay visible from either side.
 * Each strip is bounded by its own server segment; even short segments are never extended to one block.
 */
final class MiningLaserGeometry {
    private MiningLaserGeometry(){}

    static void draw(VertexConsumer out,Matrix4f matrix,Vec3 start,Vec3 end,float width,
            float vStart,float vEnd,int red,int green,int blue,int alpha){
        Vec3 delta=end.subtract(start);
        if(delta.lengthSqr()<1e-12)return;
        // Vec3.normalize deliberately zeroes sub-0.0001 vectors; retain tiny valid portal legs.
        Vec3 axis=delta.scale(1/Math.sqrt(delta.lengthSqr())),side=axis.cross(new Vec3(0,1,0));
        if(side.lengthSqr()<.0001)side=axis.cross(new Vec3(1,0,0));
        side=side.normalize();Vec3 up=axis.cross(side).normalize();
        quad(out,matrix,start,end,side.scale(width),vStart,vEnd,red,green,blue,alpha);
        quad(out,matrix,start,end,up.scale(width),vStart,vEnd,red,green,blue,alpha);
    }
    private static void quad(VertexConsumer out,Matrix4f matrix,Vec3 start,Vec3 end,Vec3 side,
            float vStart,float vEnd,int r,int g,int b,int a){
        vertex(out,matrix,start.subtract(side),0,vStart,r,g,b,a);
        vertex(out,matrix,end.subtract(side),0,vEnd,r,g,b,a);
        vertex(out,matrix,end.add(side),1,vEnd,r,g,b,a);
        vertex(out,matrix,start.add(side),1,vStart,r,g,b,a);
    }
    private static void vertex(VertexConsumer out,Matrix4f matrix,Vec3 point,float u,float v,int r,int g,int b,int a){
        out.vertex(matrix,(float)point.x,(float)point.y,(float)point.z).color(r,g,b,a).uv(u,v).endVertex();
    }
}
