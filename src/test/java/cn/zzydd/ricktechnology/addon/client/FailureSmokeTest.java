package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.api.GunMounts;
import cn.zzydd.ricktechnology.addon.core.FailureWindow;
import java.util.UUID;
import java.util.ArrayList;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class FailureSmokeTest {
    public static void main(String[] args)throws Exception{
        enlargedPlume();
        geometry();
        soundAudience();
        var window=new FailureWindow();
        assert window.begin(100);
        for(long tick=100;tick<120;tick++)assert !window.begin(tick):"Repeats within a second must not emit either effect";
        assert window.begin(120):"The first failure at exactly 20 ticks can replay despite a repeat at tick 119";
        assert !window.begin(139)&&window.begin(140);
        assert new FailureWindow().begin(100):"Independent players retain independent gates";
        assert window.begin(5):"A reset server clock may not retain an obsolete window";
        var cache=new FailureSmokeCache();Object world=new Object();cache.world(world);
        UUID owner=new UUID(0,1),gun=new UUID(0,2),otherGun=new UUID(0,3);
        assert cache.add(owner,gun,0,false,100);
        // Both are valid server edges 20 ticks apart; the second network packet takes one tick less.
        assert cache.add(owner,otherGun,1,true,119):"Arrival jitter must never veto a server-authorized new failure";
        assert cache.get(gun,119)==null&&cache.get(otherGun,119).started()==119;
        assert cache.get(otherGun,138)!=null&&cache.get(otherGun,139)==null;
        assert cache.add(owner,otherGun,1,true,140);
        assert cache.get(otherGun,140).yellow()&&cache.get(otherGun,140).hand()==1;
        assert cache.world(new Object())&&cache.size()==0;
        for(int i=0;i<FailureSmokeCache.CAPACITY;i++)assert cache.add(new UUID(1,i),new UUID(2,i),0,false,10);
        assert !cache.add(owner,gun,0,false,10)&&cache.size()==128;
        cache.tick(30);assert cache.size()==0;
        cache.world(null);assert !cache.add(owner,gun,0,false,30);
        for(int puff=0;puff<FailureSmokeShape.PUFFS;puff++){
            assert FailureSmokeShape.puff(puff,-.1)==null&&FailureSmokeShape.puff(puff,20)==null;
            float lastY=-1;
            for(double tick=0;tick<20;tick+=.125){
                var p=FailureSmokeShape.puff(puff,tick);if(p==null)continue;
                assert p.y()>=lastY:"Smoke rises smoothly";lastY=p.y();
                assert Float.isFinite(p.x())&&Float.isFinite(p.y())&&Float.isFinite(p.z());
                assert p.alpha()>=0&&p.alpha()<=.85&&p.size()>=.0625f&&p.size()<.151&&p.frame()>=0&&p.frame()<12;
            }
        }
        assert FailureSmokeShape.puff(0,19.9).alpha()<.004;
        assert FailureSmokeShape.puff(0,Double.NaN)==null;
        var audio=new java.util.ArrayList<String>();
        var bank=new FailureSoundBank<String>(sound->audio.add("stop:"+sound),sound->audio.add("play:"+sound));
        assert bank.replace(owner,"first",100)&&bank.replace(new UUID(7,8),"neighbor",101);
        assert bank.replace(owner,"repeat",120);
        assert audio.equals(java.util.List.of("play:first","play:neighbor","stop:first","play:repeat"))
            :"Repeating one player stops only their old clip, before replaying; nearby players stay independent";
        bank.removeFinished(124,sound->false);assert bank.size()==1:"The fresh queued sound retains its channel startup grace";
        bank.clear();assert audio.get(audio.size()-1).equals("stop:repeat")&&bank.size()==0;
        if(args.length>0)export(java.nio.file.Path.of(args[0]));
        System.out.println("PASS failure smoke: actual camera-facing fullbright vertices, origin outside the private OBJ muzzle front, exactly 25% larger plume dimensions independent of OBJ scale, world-up, yellow/green color, common non-extending server 20-tick gate, exact expiry, independent players, arrival-jitter replay, bounded cache/world cleanup, seven rising/fading clouds ending at tick 20, listener-relative unattenuated self sound, fixed-origin attenuated observer sound and owner-specific stop-before-replay audio. No GPU or listening claim.");
    }
    private static void soundAudience(){
        var owner=new UUID(0,31);var other=new UUID(0,32);
        var point=new net.minecraft.world.phys.Vec3(345,71,-220);
        var random=net.minecraft.util.RandomSource.create(7);
        var self=FailureSoundBank.sound(owner,owner,point,random);
        assert self.isRelative()&&self.getAttenuation()==net.minecraft.client.resources.sounds.SoundInstance.Attenuation.NONE
            :"The shooter's clip must follow the listener without distance attenuation";
        assert self.getX()==0&&self.getY()==0&&self.getZ()==0;
        assert self.getSource()==net.minecraft.sounds.SoundSource.PLAYERS&&!self.isLooping();
        for(UUID listener:new UUID[]{other,null}){
            var observer=FailureSoundBank.sound(owner,listener,point,random);
            assert !observer.isRelative()&&observer.getAttenuation()==net.minecraft.client.resources.sounds.SoundInstance.Attenuation.LINEAR;
            assert observer.getX()==345&&observer.getY()==71&&observer.getZ()==-220
                :"Other players retain the server's stationary origin";
            assert observer.getSource()==self.getSource()&&!observer.isLooping();
            assert observer.getLocation().equals(self.getLocation()):"Self and observer playback keep the same complete clip";
        }
    }
    private static void enlargedPlume(){
        // Fixed snapshots of the user-approved plume before the requested 25% enlargement.
        var first=FailureSmokeShape.puff(0,0);
        assert Math.abs(first.x())<1e-6&&Math.abs(first.y()-.012f*1.25f)<1e-6;
        assert Math.abs(first.z()-.012f*1.25f)<1e-6&&Math.abs(first.size()-.05f*1.25f)<1e-6
            :"Cloud radius and complete plume envelope must grow by 25%, not change birth/lifetime";
        var middle=FailureSmokeShape.puff(0,8);
        assert Math.abs(middle.x()-.025291619f*1.25f)<1e-6&&Math.abs(middle.y()-.156f*1.25f)<1e-6;
        assert Math.abs(middle.z()-.006074643f*1.25f)<1e-6&&Math.abs(middle.size()-.078f*1.25f)<1e-6;
        assert middle.frame()==4&&Math.abs(middle.alpha()-.48460211f)<1e-6
            :"The approved animation and opacity must not change with its dimensions";
    }
    /** Runs the production vertex writer with real VertexConsumer/Matrix4f types, without a GL client. */
    private static void geometry(){
        for(boolean yellow:new boolean[]{false,true})for(float scale:new float[]{.20f,.27f,.5f}){
            var matrix=new Matrix4f().translate(.22f,-.22f,-.65f).rotateY(.3f).scale(scale);
            // The classic OBJ frontmost frame/globe is x=-.34/-1.13; forward is negative X.
            var rawOrigin=yellow?new Vector3f(-1.25f,.53f,.5f):new Vector3f(-.46f,.475f,.5f);
            assert rawOrigin.x<(yellow?-1.13f:-.34f);
            var origin=new Vector3f(rawOrigin);
            matrix.transformPosition(origin);
            var birth=new Sink();FailureSmokeGeometry.render(matrix,new Vector3f(0,1,0),GunMounts.of(yellow).muzzle(),yellow,0,frame->birth);
            Vector3f actualOrigin=new Vector3f();for(int i=0;i<4;i++)actualOrigin.add(birth.vertices.get(i));
            actualOrigin.div(4).sub(0,.015f,.015f);
            assert actualOrigin.distance(origin)<1e-6:"Smoke must emerge just beyond the visible muzzle, not inside the barrel";
            var custom=new Sink();
            FailureSmokeGeometry.render(matrix,new Vector3f(0,1,0),new GunMounts.Point(-.42f,.66f,.49f),yellow,0,frame->custom);
            var customOrigin=new Vector3f();for(int i=0;i<4;i++)customOrigin.add(custom.vertices.get(i));
            customOrigin.div(4).sub(0,.015f,.015f);
            assert customOrigin.distance(matrix.transformPosition(new Vector3f(-.54f,.66f,.49f)))<1e-6:"Ignore classic anchors for a custom shell";
            var sink=new Sink();FailureSmokeGeometry.render(matrix,new Vector3f(0,1,0),GunMounts.of(yellow).muzzle(),yellow,8,frame->sink);
            Vector3f center=new Vector3f();for(int i=0;i<4;i++)center.add(sink.vertices.get(i));center.div(4);
            assert Math.abs(center.y-origin.y-.195f)<1e-6:"At 0.4 seconds the plume rises 19.5 cm, independent of gun OBJ scale";
            assert Math.abs(sink.vertices.get(0).distance(sink.vertices.get(1))-.195f)<1e-6:"The mid-plume cloud diameter is exactly 25% larger";
            assert sink.data.get(0)[6]>.45f:"The gray native sprite needs a readable mid-plume vertex alpha";
            var edgeA=new Vector3f(sink.vertices.get(1)).sub(sink.vertices.get(0));
            var edgeB=new Vector3f(sink.vertices.get(2)).sub(sink.vertices.get(1));
            assert edgeA.cross(edgeB).z>0:"Billboard winding faces the camera";
            var up=new Vector3f(0,.6f,.8f);var tilted=new Sink();
            FailureSmokeGeometry.render(matrix,up,GunMounts.of(yellow).muzzle(),yellow,8,frame->tilted);
            Vector3f tiltedCenter=new Vector3f();for(int i=0;i<4;i++)tiltedCenter.add(tilted.vertices.get(i));tiltedCenter.div(4);
            assert Math.abs(tiltedCenter.y-center.y+.078f)<1e-6&&Math.abs(tiltedCenter.z-center.z-.156f)<1e-6
                :"Looking down still makes the plume rise along world up, without rotating billboards with the gun";
            var expired=new Sink();FailureSmokeGeometry.render(matrix,up,GunMounts.of(yellow).muzzle(),yellow,20,frame->expired);
            assert expired.vertices.isEmpty():"No submitted particles survive the one-second burst";
            for(float[] vertex:sink.data){
                for(float value:vertex)assert Float.isFinite(value);
                assert vertex[6]>=0&&vertex[6]<=.85&&vertex[7]>=0&&vertex[7]<=1&&vertex[8]>=0&&vertex[8]<=1;
                if(yellow)assert vertex[3]>vertex[4]&&vertex[4]>vertex[5];
                else assert vertex[4]>vertex[3]&&vertex[4]>vertex[5];
            }
        }
    }
    private static void export(java.nio.file.Path directory)throws Exception{
        java.nio.file.Files.createDirectories(directory);
        for(boolean yellow:new boolean[]{false,true})for(int tick=0;tick<=20;tick++){
            var sink=new Sink();var matrix=new Matrix4f().scale(yellow?.20f:.27f);
            var origin=yellow?new Vector3f(-1.25f,.53f,.5f):new Vector3f(-.46f,.475f,.5f);matrix.transformPosition(origin);
            matrix.translate(new Vector3f(origin).negate().div(yellow?.20f:.27f));
            FailureSmokeGeometry.render(matrix,new Vector3f(0,1,0),GunMounts.of(yellow).muzzle(),yellow,tick,frame->{sink.frame=frame;return sink;});
            var json=new StringBuilder("[");for(float[] v:sink.data){if(json.length()>1)json.append(',');json.append(java.util.Arrays.toString(v));}
            java.nio.file.Files.writeString(directory.resolve((yellow?"yellow":"green")+"-"+tick+".json"),json.append(']').toString());
        }
    }
    private static final class Sink implements VertexConsumer {
        final ArrayList<Vector3f> vertices=new ArrayList<>();final ArrayList<float[]> data=new ArrayList<>();
        Vector3f point;float[] vertex=new float[10];int frame;
        public VertexConsumer vertex(double x,double y,double z){point=new Vector3f((float)x,(float)y,(float)z);vertex[0]=point.x;vertex[1]=point.y;vertex[2]=point.z;return this;}
        public VertexConsumer color(int r,int g,int b,int a){vertex[3]=r/255f;vertex[4]=g/255f;vertex[5]=b/255f;vertex[6]=a/255f;return this;}
        public VertexConsumer uv(float u,float v){vertex[7]=u;vertex[8]=v;return this;}
        public VertexConsumer overlayCoords(int u,int v){return this;}
        public VertexConsumer uv2(int u,int v){assert u==240&&v==240;return this;}
        public VertexConsumer normal(float x,float y,float z){assert x==0&&y==0&&z==1;return this;}
        public void endVertex(){vertices.add(point);vertex[9]=frame;data.add(vertex);vertex=new float[10];}
        public void defaultColor(int r,int g,int b,int a){}
        public void unsetDefaultColor(){}
    }
}
