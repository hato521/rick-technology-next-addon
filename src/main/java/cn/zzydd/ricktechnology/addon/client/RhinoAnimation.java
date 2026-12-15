package cn.zzydd.ricktechnology.addon.client;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** WeaponPresentation's small, immutable sampler. Asset provenance is in artwork/README.md.
 * Only the Rhino root and player hands are retained: the portal gun has no cylinder/reload rig.
 * Bedrock position units remain 1/16 block; coordinates are converted by WeaponPresentation.
 * Authorized Rhino animation excerpt:
 * https://github.com/MCModderAnchor/TACZ/tree/b482eff8c94a733ac8d0910193fca3893954027c
 */
final class RhinoAnimation {
    record Vector(double x,double y,double z) {
        static final Vector ZERO=new Vector(0,0,0), ONE=new Vector(1,1,1);
        Vector add(Vector v){return new Vector(x+v.x,y+v.y,z+v.z);}
        Vector scale(double v){return new Vector(x*v,y*v,z*v);}
        Vector lerp(Vector b,double f){return scale(1-f).add(b.scale(f));}
    }
    record Pose(Vector position,Vector rotation,Vector scale) {
        static final Pose IDENTITY=new Pose(Vector.ZERO,Vector.ZERO,Vector.ONE);
        Pose weighted(double weight){return new Pose(position.scale(weight),rotation.scale(weight),Vector.ONE.lerp(scale,weight));}
        Pose add(Pose other){return new Pose(position.add(other.position),rotation.add(other.rotation),scale);}
    }
    private record Key(double time,Vector value,boolean curved){}
    private record Track(List<Key> keys) {
        Vector sample(double time){
            if(time<=keys.get(0).time)return keys.get(0).value;
            for(int i=1;i<keys.size();i++){
                Key a=keys.get(i-1),b=keys.get(i);
                if(time>b.time)continue;
                double f=(time-a.time)/(b.time-a.time);
                if(!a.curved&&!b.curved)return a.value.lerp(b.value,f);
                Vector p=keys.get(Math.max(0,i-2)).value,q=keys.get(Math.min(keys.size()-1,i+1)).value;
                double f2=f*f,f3=f2*f;
                return a.value.scale(2).add(b.value.add(p.scale(-1)).scale(f))
                    .add(p.scale(2).add(a.value.scale(-5)).add(b.value.scale(4)).add(q.scale(-1)).scale(f2))
                    .add(p.scale(-1).add(a.value.scale(3)).add(b.value.scale(-3)).add(q).scale(f3)).scale(.5);
            }
            return keys.get(keys.size()-1).value;
        }
    }
    private record Bone(Track position,Track rotation,Track scale){
        Pose sample(double time){return new Pose(position.sample(time),rotation.sample(time),scale.sample(time));}
    }
    private record Clip(double duration,Map<String,Bone> bones){}
    private final Map<String,Clip> clips;
    private RhinoAnimation(Map<String,Clip> clips){this.clips=Map.copyOf(clips);}

    static RhinoAnimation load() throws IOException {
        try(InputStream stream=RhinoAnimation.class.getResourceAsStream("/assets/rick_technology_addon/gun_animations/rhino357_presentation.json")){
            if(stream==null)throw new IOException("Missing Rhino presentation asset");
            return read(new InputStreamReader(stream,StandardCharsets.UTF_8));
        }
    }
    static RhinoAnimation read(Reader reader){
        JsonObject animations=JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("animations");
        Map<String,Clip> clips=new HashMap<>();
        for(String name:List.of("static_idle","draw","put_away","shoot")){
            JsonObject clip=animations.getAsJsonObject(name),bones=clip.getAsJsonObject("bones");
            Map<String,Bone> result=new HashMap<>();
            for(String bone:List.of("root","lefthand","righthand"))if(bones.has(bone)){
                JsonObject value=bones.getAsJsonObject(bone);
                result.put(bone,new Bone(track(value.get("position"),Vector.ZERO),track(value.get("rotation"),Vector.ZERO),track(value.get("scale"),Vector.ONE)));
            }
            double duration=clip.get("animation_length").getAsDouble();
            if(!Double.isFinite(duration)||duration<=0||duration>4)throw new IllegalArgumentException("Invalid Rhino duration");
            clips.put(name,new Clip(duration,Map.copyOf(result)));
        }
        return new RhinoAnimation(clips);
    }
    double duration(String clip){return clips.get(clip).duration;}
    Pose pose(String name,String bone,double time){
        Clip clip=clips.get(name);Bone selected=clip.bones.get(bone);
        if(selected==null)selected=clips.get("static_idle").bones.get(bone);
        return selected==null?Pose.IDENTITY:selected.sample(Math.max(0,Math.min(clip.duration,time)));
    }
    private static Track track(JsonElement value,Vector fallback){
        if(value==null)return new Track(List.of(new Key(0,fallback,false)));
        if(!value.isJsonObject())return new Track(List.of(new Key(0,vector(value),false)));
        List<Key> keys=new ArrayList<>();
        for(var entry:value.getAsJsonObject().entrySet()){
            double time=Double.parseDouble(entry.getKey());JsonElement key=entry.getValue();boolean curved=false;
            if(key.isJsonObject()){
                JsonObject object=key.getAsJsonObject();curved=object.has("lerp_mode")&&"catmullrom".equals(object.get("lerp_mode").getAsString());
                key=object.has("post")?object.get("post"):object.get("pre");
            }
            if(!Double.isFinite(time)||time<0||keys.size()>=64)throw new IllegalArgumentException("Invalid Rhino keyframe");
            keys.add(new Key(time,vector(key),curved));
        }
        if(keys.isEmpty())throw new IllegalArgumentException("Empty Rhino channel");
        keys.sort(Comparator.comparingDouble(Key::time));return new Track(List.copyOf(keys));
    }
    private static Vector vector(JsonElement value){
        double x,y,z;
        if(value.isJsonArray()){
            JsonArray row=value.getAsJsonArray();if(row.size()!=3)throw new IllegalArgumentException("Invalid Rhino vector");
            x=row.get(0).getAsDouble();y=row.get(1).getAsDouble();z=row.get(2).getAsDouble();
        }else{x=y=z=value.getAsDouble();}
        if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z))throw new IllegalArgumentException("Non-finite Rhino vector");
        return new Vector(x,y,z);
    }
}
