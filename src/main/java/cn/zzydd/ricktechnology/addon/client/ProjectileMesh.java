package cn.zzydd.ricktechnology.addon.client;

import com.google.gson.*;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Immutable mesh for two authorized static assets; no external animation/runtime library.
 * Linked: PortalBulletRenderer loads the M79 model and the single Rhino entity light.
 * Retains original face UVs, signed cube sizes and nested cube/bone rotations.
 * Bedrock coordinate conversion follows SimpleBedrockModel v1: mirror the cube origin and
 * pivot on X, negate X/Y rotations, retain Z rotation and original per-face vertex/UV order.
 * https://github.com/MCModderAnchor/SimpleBedrockModel/blob/8eae58bff28fb977e5151c55dd17df22d760a6ed/src/main/java/com/github/mcmodderanchor/simplebedrockmodel/v1/common/model/BedrockModel.java
 * Coordinate/face adaptation: SimpleBedrockModel contributors, LGPL-3.0 (bundled license).
 */
final class ProjectileMesh {
    private record Vertex(Vector3f point,float u,float v){}
    private record Face(List<Vertex> vertices,Vector3f normal){}
    private final List<Face> faces;
    private ProjectileMesh(List<Face> faces){this.faces=List.copyOf(faces);}
    static ProjectileMesh load(ResourceManager resources,ResourceLocation location){
        try(var reader=new InputStreamReader(resources.open(location),StandardCharsets.UTF_8)){
            return parse(JsonParser.parseReader(reader).getAsJsonObject());
        }catch(Exception failure){throw new IllegalStateException("Invalid projectile model "+location,failure);}
    }
    static ProjectileMesh parse(JsonObject root){
        JsonObject geometry=root.getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
        JsonObject description=geometry.getAsJsonObject("description");
        float width=description.get("texture_width").getAsFloat(),height=description.get("texture_height").getAsFloat();
        Map<String,JsonObject> bones=new LinkedHashMap<>();Map<String,Matrix4f> matrices=new HashMap<>();
        for(JsonElement value:geometry.getAsJsonArray("bones")){JsonObject bone=value.getAsJsonObject();bones.put(bone.get("name").getAsString(),bone);}
        List<Face> faces=new ArrayList<>();
        for(var entry:bones.entrySet()){
            JsonObject bone=entry.getValue();if(!bone.has("cubes"))continue;
            Matrix4f boneMatrix=bone(entry.getKey(),bones,matrices,new HashSet<>());
            for(JsonElement value:bone.getAsJsonArray("cubes")){
                JsonObject cube=value.getAsJsonObject();Matrix4f transform=new Matrix4f(boneMatrix).mul(rotation(cube));
                Vector3f from=vector(cube,"origin"),dimensions=vector(cube,"size");
                from.x=-(from.x+dimensions.x);Vector3f to=new Vector3f(from).add(dimensions);
                float x=from.x,y=from.y,z=from.z,X=to.x,Y=to.y,Z=to.z;
                Map<String,float[][]> corners=Map.of(
                    "north",new float[][]{{x,Y,z},{X,Y,z},{X,y,z},{x,y,z}},
                    "south",new float[][]{{X,Y,Z},{x,Y,Z},{x,y,Z},{X,y,Z}},
                    "west",new float[][]{{x,Y,Z},{x,Y,z},{x,y,z},{x,y,Z}},
                    "east",new float[][]{{X,Y,z},{X,Y,Z},{X,y,Z},{X,y,z}},
                    "up",new float[][]{{x,Y,Z},{X,Y,Z},{X,Y,z},{x,Y,z}},
                    "down",new float[][]{{x,y,z},{X,y,z},{X,y,Z},{x,y,Z}});
                JsonObject uv=cube.getAsJsonObject("uv");
                for(var face:corners.entrySet()){
                    if(!uv.has(face.getKey()))continue;JsonObject texture=uv.getAsJsonObject(face.getKey());
                    JsonArray origin=texture.getAsJsonArray("uv"),size=texture.getAsJsonArray("uv_size");
                    float u=origin.get(0).getAsFloat()/width,v=origin.get(1).getAsFloat()/height;
                    float U=u+size.get(0).getAsFloat()/width,V=v+size.get(1).getAsFloat()/height;
                    float[][] tex={{U,v},{u,v},{u,V},{U,V}};List<Vertex> vertices=new ArrayList<>();
                    for(int i=0;i<4;i++){
                        float[] point=face.getValue()[i];Vector3f position=transform.transformPosition(new Vector3f(point[0],point[1],point[2])).mul(1F/16);
                        vertices.add(new Vertex(position,tex[i][0],tex[i][1]));
                    }
                    Vector3f normal=new Vector3f(vertices.get(1).point()).sub(vertices.get(0).point())
                        .cross(new Vector3f(vertices.get(2).point()).sub(vertices.get(0).point())).normalize();
                    faces.add(new Face(List.copyOf(vertices),normal));
                }
            }
        }
        if(faces.isEmpty()||faces.size()>2048)throw new IllegalArgumentException("Empty or excessive projectile mesh");
        // Rhino's generic tracer is stretched about its center. The M79 renderer instead uses
        // the source model's original pivot and half-height translation; recentering would move it.
        if(!description.get("identifier").getAsString().equals("geometry.gun_grenade")){
            Vector3f min=new Vector3f(Float.POSITIVE_INFINITY),max=new Vector3f(Float.NEGATIVE_INFINITY);
            for(Face face:faces)for(Vertex vertex:face.vertices()){min.min(vertex.point());max.max(vertex.point());}
            Vector3f center=min.add(max).mul(.5F);
            for(Face face:faces)for(Vertex vertex:face.vertices())vertex.point().sub(center);
        }
        return new ProjectileMesh(faces);
    }
    private static Matrix4f bone(String name,Map<String,JsonObject> bones,Map<String,Matrix4f> matrices,Set<String> active){
        if(matrices.containsKey(name))return matrices.get(name);
        if(!active.add(name))throw new IllegalArgumentException("Cyclic projectile bone");
        JsonObject data=Objects.requireNonNull(bones.get(name));Matrix4f result=new Matrix4f();
        if(data.has("parent"))result.set(bone(data.get("parent").getAsString(),bones,matrices,active));
        result.mul(rotation(data));matrices.put(name,result);active.remove(name);return result;
    }
    private static Matrix4f rotation(JsonObject data){
        Vector3f pivot=vector(data,"pivot"),angles=vector(data,"rotation").mul((float)(Math.PI/180));
        pivot.x=-pivot.x;angles.x=-angles.x;angles.y=-angles.y;
        return new Matrix4f().translate(pivot).rotateZ(angles.z).rotateY(angles.y).rotateX(angles.x).translate(-pivot.x,-pivot.y,-pivot.z);
    }
    private static Vector3f vector(JsonObject data,String key){
        if(!data.has(key))return new Vector3f();JsonArray value=data.getAsJsonArray(key);
        return new Vector3f(value.get(0).getAsFloat(),value.get(1).getAsFloat(),value.get(2).getAsFloat());
    }
    void render(PoseStack pose,VertexConsumer out,int light,boolean yellow){
        float red=yellow?1:.3F,green=yellow?.96F:1,blue=.18F;
        render(pose,out,light,red,green,blue);
    }
    void render(PoseStack pose,VertexConsumer out,int light,float red,float green,float blue){
        for(Face face:faces)for(Vertex vertex:face.vertices()){
            Vector3f p=vertex.point(),n=face.normal();
            out.vertex(pose.last().pose(),p.x,p.y,p.z).color(red,green,blue,1).uv(vertex.u(),vertex.v())
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(pose.last().normal(),n.x,n.y,n.z).endVertex();
        }
    }
    int faceCount(){return faces.size();}
}
