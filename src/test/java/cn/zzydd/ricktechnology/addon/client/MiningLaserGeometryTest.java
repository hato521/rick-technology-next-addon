package cn.zzydd.ricktechnology.addon.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import java.util.ArrayList;
import java.util.List;

/** Verifies actual emitted vertices without claiming a GPU or gameplay rendering test. */
public final class MiningLaserGeometryTest {
    public static void main(String[] args){
        Vec3[] directions={new Vec3(1,0,0),new Vec3(0,1,0),new Vec3(0,-1,0),
            new Vec3(0,0,1),new Vec3(.3,.8,-.6).normalize()};
        for(Vec3 axis:directions)for(double length:new double[]{.0001,.05,10,20,30}){
            Vec3 start=new Vec3(.25,.5,.75),end=start.add(axis.scale(length));
            Captured out=new Captured();
            MiningLaserGeometry.draw(out,new Matrix4f(),start,end,.025F,-.125F,2.5F,255,103,0,178);
            assert out.vertices.size()==8:"Two crossed, uncullable quads per layer";
            for(int i=0;i<8;i++){
                Vertex v=out.vertices.get(i);boolean first=i%4==0||i%4==3;
                double along=v.point.subtract(start).dot(axis);
                assert Math.abs(along-(first?0:length))<2e-6:"No short-segment extension or portal-gap vertices";
                Vec3 center=first?start:end;
                assert Math.abs(v.point.distanceTo(center)-.025)<2e-6:"Constant width including vertical beams";
                assert v.red==255&&v.green==103&&v.blue==0&&v.alpha==178:"Pressure color survives texture vertices";
                assert v.v==(first?-.125F:2.5F):"Scrolling UV endpoints follow segment endpoints";
                assert v.u==(i%4<2?0F:1F);
            }
        }
        Captured empty=new Captured();
        MiningLaserGeometry.draw(empty,new Matrix4f(),Vec3.ZERO,Vec3.ZERO,.025F,0,1,255,255,0,255);
        assert empty.vertices.isEmpty():"Degenerate path emits no NaN vertices";
        System.out.println("PASS mining laser geometry: horizontal/vertical/diagonal axes, tiny/10/20/30-block endpoint bounds, crossed strips, pressure colors and scrolling UV; GPU not exercised");
    }
    private record Vertex(Vec3 point,int red,int green,int blue,int alpha,float u,float v){}
    private static final class Captured implements VertexConsumer {
        final List<Vertex> vertices=new ArrayList<>();
        Vec3 point;int r,g,b,a;float u,v;
        public VertexConsumer vertex(double x,double y,double z){point=new Vec3(x,y,z);return this;}
        public VertexConsumer color(int red,int green,int blue,int alpha){r=red;g=green;b=blue;a=alpha;return this;}
        public VertexConsumer uv(float x,float y){u=x;v=y;return this;}
        public VertexConsumer overlayCoords(int x,int y){throw new AssertionError("No overlay in POSITION_COLOR_TEX");}
        public VertexConsumer uv2(int x,int y){throw new AssertionError("No lightmap in emissive laser");}
        public VertexConsumer normal(float x,float y,float z){throw new AssertionError("No normals in POSITION_COLOR_TEX");}
        public void endVertex(){vertices.add(new Vertex(point,r,g,b,a,u,v));}
        public void defaultColor(int r,int g,int b,int a){throw new AssertionError();}
        public void unsetDefaultColor(){throw new AssertionError();}
    }
}
