package cn.zzydd.ricktechnology.addon.client;

import com.mojang.blaze3d.vertex.*;


import java.util.*;

/** Tests emitted model vertices and material values.
 * Does not claim a running Forge client, GPU rendering, resource-pack or shader compatibility.
 */
public final class EnergyCoreMeshTest {
    private static final class Sink implements VertexConsumer {
        final List<float[]> vertices=new ArrayList<>();float[] vertex=new float[12];
        public VertexConsumer vertex(double x,double y,double z){vertex[0]=(float)x;vertex[1]=(float)y;vertex[2]=(float)z;return this;}
        public VertexConsumer color(int r,int g,int b,int a){vertex[3]=r/255F;vertex[4]=g/255F;vertex[5]=b/255F;vertex[6]=a/255F;return this;}
        public VertexConsumer uv(float u,float v){vertex[7]=u;vertex[8]=v;return this;}
        public VertexConsumer overlayCoords(int u,int v){return this;}
        public VertexConsumer uv2(int u,int v){return this;}
        public VertexConsumer normal(float x,float y,float z){vertex[9]=x;vertex[10]=y;vertex[11]=z;return this;}
        public void endVertex(){for(float value:vertex)assert Float.isFinite(value):"All actual vertices must be finite";vertices.add(vertex);vertex=new float[12];}
        public void defaultColor(int r,int g,int b,int a){}
        public void unsetDefaultColor(){}
    }
    public static void main(String[] args)throws Exception{
        Sink loose=sample(EnergyCoreMesh.STANDALONE,0), green=sample(EnergyCoreMesh.GREEN,0);
        Sink gold=sample(EnergyCoreMesh.GOLD,0), later=sample(EnergyCoreMesh.GREEN,2);
        assert !same(loose,green)&&!same(green,gold):"Only installed feed liquid takes host color";
        assert !same(green,later):"Meniscus and suspended crystal must move";
        assert same(green,sample(EnergyCoreMesh.GREEN,24)):"Periodic motion must loop";
        assert green.vertices.size()==gold.vertices.size()&&green.vertices.size()<2000:"Bounded mesh";
        boolean tallFeed=false,shortCrystal=false;
        for(int i=0;i<green.vertices.size();i++){
            float[] v=green.vertices.get(i),other=gold.vertices.get(i);
            assert v[0]>=0&&v[0]<=16&&v[1]>=0&&v[1]<=16&&v[2]>=0&&v[2]<=16:"Item bounds";
            for(int j=0;j<3;j++)assert v[j]==other[j]:"A single physical model fits both hosts";
            float length=v[9]*v[9]+v[10]*v[10]+v[11]*v[11];
            assert Math.abs(length-1)<1e-5:"Normals must be unit length";
            if(v[0]<8&&v[1]>10&&v[4]>v[3]&&v[4]>v[5])tallFeed=true;
            if(v[0]>8&&v[1]>7&&v[5]>v[3]&&v[3]>v[4])shortCrystal=true;
        }
        assert tallFeed&&shortCrystal:"Tall left feed and short right aether crystal";
        assert Math.abs(EnergyCoreShape.phase(86400002)-2)<1e-6:"Long-world clock remains bounded";
        System.out.println("PASS twin-vial mesh bounds, normals, host feed colors, suspended crystal and bounded animation.");
    }
    private static Sink sample(int feed,double seconds){
        var pose=new PoseStack();
        Sink sink=new Sink();
        EnergyCoreMesh.opaque(pose,sink,0xf000f0,feed,seconds);
        EnergyCoreMesh.glass(pose,sink,0xf000f0);
        return sink;
    }
    private static boolean same(Sink a,Sink b){
        if(a.vertices.size()!=b.vertices.size())return false;
        for(int i=0;i<a.vertices.size();i++)if(!Arrays.equals(a.vertices.get(i),b.vertices.get(i)))return false;return true;
    }
}
