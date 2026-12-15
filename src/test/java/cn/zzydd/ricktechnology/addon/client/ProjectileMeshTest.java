package cn.zzydd.ricktechnology.addon.client;

import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Parses the actual authorized model resources and exercises real vertices/UVs without an OpenGL context. */
public final class ProjectileMeshTest {
    private static final class Sink implements VertexConsumer {
        int vertices;float red,green,blue;boolean finite=true;
        final org.joml.Vector3f min=new org.joml.Vector3f(Float.POSITIVE_INFINITY),max=new org.joml.Vector3f(Float.NEGATIVE_INFINITY);
        public VertexConsumer vertex(double x,double y,double z){finite&=Double.isFinite(x)&&Double.isFinite(y)&&Double.isFinite(z);
            var point=new org.joml.Vector3f((float)x,(float)y,(float)z);min.min(point);max.max(point);return this;}
        public VertexConsumer color(int r,int g,int b,int a){red=r;green=g;blue=b;return this;}
        public VertexConsumer uv(float u,float v){finite&=Float.isFinite(u)&&Float.isFinite(v);return this;}
        public VertexConsumer overlayCoords(int u,int v){return this;}
        public VertexConsumer uv2(int u,int v){return this;}
        public VertexConsumer normal(float x,float y,float z){finite&=Float.isFinite(x)&&Float.isFinite(y)&&Float.isFinite(z);return this;}
        public void endVertex(){vertices++;}
        public void defaultColor(int r,int g,int b,int a){}
        public void unsetDefaultColor(){}
    }
    public static void main(String[] args)throws Exception{
        coordinates();
        for(String name:new String[]{"m79","rhino_tracer"}){
            ProjectileMesh mesh;
            try(var in=ProjectileMeshTest.class.getResourceAsStream("/assets/rick_technology_addon/models/projectile/"+name+".json")){
                assert in!=null;mesh=ProjectileMesh.parse(JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8)).getAsJsonObject());
            }
            assert name.equals("rhino_tracer")?mesh.faceCount()==12:mesh.faceCount()>100;
            Sink sink=new Sink();mesh.render(new PoseStack(),sink,0xf000f0,false);
            assert sink.vertices==mesh.faceCount()*4&&sink.finite&&sink.green>sink.red;
            mesh.render(new PoseStack(),sink,0xf000f0,true);assert sink.red>sink.green;
            if(name.equals("rhino_tracer")){
                mesh.render(new PoseStack(),sink,0xf000f0,1,224/255F,158/255F);
                assert sink.red==255&&sink.green==224&&sink.blue==158;
            }
            System.out.println("PASS projectile asset "+name+": "+mesh.faceCount()+" textured faces, finite transformed vertices/normals and green/yellow tint. No GPU claim.");
        }
    }
    private static void coordinates(){
        // An asymmetric cube catches accidental centering, unmirrored X and wrong root rotation.
        var cube=JsonParser.parseString("""
            {"minecraft:geometry":[{"description":{"identifier":"geometry.gun_grenade","texture_width":16,"texture_height":16},
              "bones":[{"name":"root","rotation":[-90,0,0],"cubes":[{"origin":[1,2,3],"size":[2,3,4],
                "uv":{"north":{"uv":[0,0],"uv_size":[4,4]},"south":{"uv":[0,0],"uv_size":[4,4]}}}]}]}]}
            """).getAsJsonObject();
        Sink sink=new Sink();ProjectileMesh.parse(cube).render(new PoseStack(),sink,0xf000f0,true);
        assert sink.min.distance(new org.joml.Vector3f(-3,-7,2).mul(1F/16))<1e-6;
        assert sink.max.distance(new org.joml.Vector3f(-1,-3,5).mul(1F/16))<1e-6;
    }
}
