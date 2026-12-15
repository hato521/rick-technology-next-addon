package cn.zzydd.ricktechnology.addon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** Type A workshop reactor, in model pixels. Emit opaque contents and the glass on separate native
 * entity materials so an active shader pack can light and occlude both reservoirs normally. */
public final class EnergyCoreMesh {
    public static final int STANDALONE = 0x65d9dc, GREEN = 0x8deb36, GOLD = 0xffc43e;
    private static final int STEEL = 0, GRAPHITE = 1, COPPER = 2, BRASS = 3;
    private static final int LIQUID = 4, GLASS = 5, GEM = 6;
    private static final int SIDES = 8;
    private static final float TALL = 4.9f, SHORT = 11.45f;
    private static final List<Quad> housing = new ArrayList<>(), fluid = new ArrayList<>(),
            crystal = new ArrayList<>(), glass = new ArrayList<>();

    private record Point(float x, float y, float z) {}
    private record Quad(Point a, Point b, Point c, Point d, float nx, float ny, float nz, int tile) {}
    private EnergyCoreMesh() {}

    static {
        box(housing, .6f,.2f,3.8f, 15.4f,1.1f,12.2f, GRAPHITE);
        box(housing, .5f,1.1f,3.65f, 15.5f,2.35f,12.35f, STEEL);
        bottle(TALL, 3.28f, 13.3f);
        bottle(SHORT, 2.81f, 9.95f);
        // The strap steps down between the tall feed reservoir and the short crystal vial.
        ring(housing,TALL,8,5.65f,3.48f,7.15f,3.48f,COPPER,SIDES);
        ring(housing,SHORT,8,4.85f,3.02f,6.22f,3.02f,COPPER,SIDES);
        box(housing,4.9f,5.68f,10.47f, 8.3f,7.14f,11.22f,COPPER);
        box(housing,7.78f,4.95f,10.37f, 9.16f,7.05f,11.16f,COPPER);
        box(housing,8.75f,4.88f,10.20f, 11.52f,6.22f,10.91f,COPPER);
        box(housing,4.45f,6.03f,11.18f, 5.42f,6.86f,11.62f,BRASS);
        box(housing,10.97f,5.15f,10.83f, 11.85f,5.97f,11.26f,BRASS);

        // The liquid's bottom is local y=0: a small scale change moves only the meniscus.
        closedCylinder(fluid,TALL,8,0,8.8f,2.78f,LIQUID);
        ring(crystal,SHORT,8,5.1f,.10f,6.65f,1.88f,GEM,5);
        ring(crystal,SHORT,8,6.65f,1.88f,7.78f,1.48f,GEM,5);
        ring(crystal,SHORT,8,7.78f,1.48f,9.12f,.05f,GEM,5);
    }

    private static void bottle(float x, float r, float shoulder) {
        closedCylinder(housing,x,8,2.34f,2.94f,r,GRAPHITE);
        ring(glass,x,8,2.84f,r,shoulder-.65f,r,GLASS,SIDES);
        ring(glass,x,8,shoulder-.65f,r,shoulder,r-.42f,GLASS,SIDES);
        closedCylinder(housing,x,8,shoulder,shoulder+.48f,r-.34f,STEEL);
        closedCylinder(housing,x,8,shoulder+.48f,shoulder+1.76f,r+.01f,GRAPHITE);
        closedCylinder(housing,x,8,shoulder+1.76f,shoulder+2.12f,r-.62f,STEEL);
    }

    private static Point at(float x,float z,float y,float r,int i,int sides) {
        double angle=(i+.5)*Math.PI*2/sides;
        return new Point(x+r*(float)Math.cos(angle),y,z+r*(float)Math.sin(angle));
    }
    private static void closedCylinder(List<Quad> faces,float x,float z,float y,float top,float r,int tile) {
        ring(faces,x,z,y,r,top,r,tile,SIDES);
        Point center=new Point(x,top,z), bottom=new Point(x,y,z);
        for(int i=0;i<SIDES;i++){
            add(faces,center,at(x,z,top,r,i+1,SIDES),at(x,z,top,r,i,SIDES),center,tile);
            add(faces,bottom,at(x,z,y,r,i,SIDES),at(x,z,y,r,i+1,SIDES),bottom,tile);
        }
    }
    private static void ring(List<Quad> faces,float x,float z,float y,float r,float top,float upper,int tile,int sides) {
        for(int i=0;i<sides;i++)add(faces,at(x,z,y,r,i,sides),at(x,z,top,upper,i,sides),
                at(x,z,top,upper,i+1,sides),at(x,z,y,r,i+1,sides),tile);
    }
    private static void box(List<Quad> faces,float x,float y,float z,float X,float Y,float Z,int tile) {
        var a=new Point(x,y,z); var b=new Point(X,y,z); var c=new Point(X,y,Z); var d=new Point(x,y,Z);
        var e=new Point(x,Y,z); var f=new Point(X,Y,z); var g=new Point(X,Y,Z); var h=new Point(x,Y,Z);
        add(faces,a,e,f,b,tile); add(faces,b,f,g,c,tile); add(faces,c,g,h,d,tile);
        add(faces,d,h,e,a,tile); add(faces,e,h,g,f,tile); add(faces,a,b,c,d,tile);
    }
    private static void add(List<Quad> faces,Point a,Point b,Point c,Point d,int tile) {
        Vector3f normal=new Vector3f(b.x-a.x,b.y-a.y,b.z-a.z)
                .cross(c.x-a.x,c.y-a.y,c.z-a.z).normalize();
        faces.add(new Quad(a,b,c,d,normal.x,normal.y,normal.z,tile));
    }

    public static void opaque(PoseStack pose,VertexConsumer out,int light,int feed,double seconds) {
        draw(housing,pose.last(),out,0xffffff,255,light);
        float cycle=EnergyCoreShape.phase(seconds)*(float)(2*Math.PI/24);
        pose.pushPose();
        try{
            pose.translate(0,2.83,0);
            pose.scale(1,1+.023f*(float)Math.sin(cycle*5),1);
            draw(fluid,pose.last(),out,feed,255,LightTexture.FULL_BRIGHT);
        }finally{pose.popPose();}
        pose.pushPose();
        try{
            pose.translate(0,.33f*Math.sin(cycle*4),0);
            draw(crystal,pose.last(),out,0xbfa5ff,255,LightTexture.FULL_BRIGHT);
        }finally{pose.popPose();}
    }

    public static void glass(PoseStack pose,VertexConsumer out,int light) {
        draw(glass,pose.last(),out,0xe5fbff,255,light);
    }

    private static void draw(List<Quad> faces,PoseStack.Pose pose,VertexConsumer out,int rgb,int alpha,int light) {
        for(Quad face:faces){
            float u=(face.tile%4)*.25f, v=(face.tile/4)*.25f;
            // Half-texel insets avoid neighboring tile colors under shader-pack texture filtering.
            float lo=.5f/64, hi=15.5f/64;
            vertex(out,pose,face,face.a,u+lo,v+hi,rgb,alpha,light);
            vertex(out,pose,face,face.b,u+lo,v+lo,rgb,alpha,light);
            vertex(out,pose,face,face.c,u+hi,v+lo,rgb,alpha,light);
            vertex(out,pose,face,face.d,u+hi,v+hi,rgb,alpha,light);
        }
    }
    private static void vertex(VertexConsumer out,PoseStack.Pose pose,Quad f,Point p,float u,float v,int rgb,int alpha,int light) {
        out.vertex(pose.pose(),p.x,p.y,p.z).color(rgb>>16,rgb>>8&255,rgb&255,alpha).uv(u,v)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(pose.normal(),f.nx,f.ny,f.nz).endVertex();
    }
}
