import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;

/** Apply public access changes from the supplied Forge 47.4.0 accesstransformer.cfg.
 * This is a compile/test dependency copy, never shipped and never changes an implementation body.
 * Particle entries checked against BOTH the pinned universal JAR and the exact-version userdev JAR:
 * https://maven.minecraftforge.net/net/minecraftforge/forge/1.20.1-47.4.0/forge-1.20.1-47.4.0-userdev.jar
 * public net.minecraft.client.particle.ParticleEngine$SpriteParticleRegistration
 * public net.minecraft.core.particles.SimpleParticleType <init>(Z)V
 * GrenadeSoftParticles uses the original String ShaderInstance constructor; that constructor's
 * namespaced delegation was verified in this userdev's patches/.../ShaderInstance.java.patch.
 * No invented constructor, method body or rendering substitute is added here.
 */
public final class ForgeCompileAccess {
    static int publicAccess(int access){return (access&~(Opcodes.ACC_PRIVATE|Opcodes.ACC_PROTECTED))|Opcodes.ACC_PUBLIC;}
    public static void main(String[] args)throws Exception {
        byte[] persistentSource;
        if (args.length == 3) {
            try (var forge = new ZipFile(args[2])) {
                persistentSource = forge.getInputStream(forge.getEntry("net/minecraft/world/entity/Entity.class")).readAllBytes();
            }
        } else persistentSource = null;
        try(var input=new ZipFile(args[0]);var output=new ZipOutputStream(Files.newOutputStream(Path.of(args[1])))) {
            for(var entry:Collections.list(input.entries())) {
                String path=entry.getName();
                if (persistentSource != null && !path.equals("net/minecraft/world/entity/Entity.class")) continue;
                byte[] bytes=input.getInputStream(entry).readAllBytes();
                if(path.equals("net/minecraft/world/entity/Entity.class")
                    ||path.equals("net/minecraft/client/renderer/entity/LivingEntityRenderer.class")
                    ||path.startsWith("net/minecraft/client/renderer/RenderType")
                    ||path.startsWith("net/minecraft/world/level/block/entity/BlockEntityType")
                    ||path.equals("net/minecraft/client/gui/screens/MenuScreens.class")||path.startsWith("net/minecraft/client/gui/screens/MenuScreens$")
                    ||path.equals("net/minecraft/world/inventory/MenuType.class")||path.startsWith("net/minecraft/world/inventory/MenuType$")
                    ||path.equals("net/minecraft/client/particle/ParticleEngine.class")
                    ||path.equals("net/minecraft/client/particle/ParticleEngine$SpriteParticleRegistration.class")
                    ||path.equals("net/minecraft/core/particles/SimpleParticleType.class")) {
                    ClassWriter writer=new ClassWriter(0);
                    new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9,writer) {
                        String owner;
                        @Override public void visit(int v,int a,String n,String s,String parent,String[] interfaces) {
                            owner=n;super.visit(v,n.endsWith("RenderType$CompositeState")||n.endsWith("$BlockEntitySupplier")||n.endsWith("$ScreenConstructor")||n.endsWith("$MenuSupplier")||n.endsWith("$SpriteParticleRegistration")?publicAccess(a):a,n,s,parent,interfaces);
                        }
                        @Override public void visitInnerClass(String n,String outer,String inner,int a) {
                            super.visitInnerClass(n,outer,inner,n.endsWith("RenderType$CompositeState")||n.endsWith("$BlockEntitySupplier")||n.endsWith("MenuScreens$ScreenConstructor")||n.endsWith("MenuType$MenuSupplier")||n.endsWith("ParticleEngine$SpriteParticleRegistration")?publicAccess(a):a);
                        }
                        @Override public void visitEnd() {
                            if (owner.equals("net/minecraft/world/entity/Entity") && persistentSource != null) {
                                // Copy the actual Forge field and accessor. Their SRG and named descriptors are identical.
                                new ClassReader(persistentSource).accept(new ClassVisitor(Opcodes.ASM9) {
                                    @Override public FieldVisitor visitField(int access,String n,String d,String sig,Object value) {
                                        return n.equals("persistentData") ? writer.visitField(access,n,d,sig,value) : null;
                                    }
                                    @Override public MethodVisitor visitMethod(int access,String n,String d,String sig,String[] exceptions) {
                                        return n.equals("getPersistentData") ? writer.visitMethod(access,n,d,sig,exceptions) : null;
                                    }
                                    @Override public void visit(int version,int access,String n,String sig,String parent,String[] contracts) {}
                                    @Override public void visitEnd() {}
                                }, ClassReader.SKIP_DEBUG);
                            }
                            super.visitEnd();
                        }
                        @Override public MethodVisitor visitMethod(int a,String n,String d,String s,String[] exceptions) {
                            boolean exposed=owner.endsWith("/LivingEntityRenderer")&&n.equals("addLayer")&&d.equals("(Lnet/minecraft/client/renderer/entity/layers/RenderLayer;)Z")
                                ||owner.endsWith("/RenderType")&&n.equals("create")&&d.contains("ZZLnet/minecraft/client/renderer/RenderType$CompositeState;")
                                ||owner.endsWith("/MenuScreens")&&n.equals("register")||owner.endsWith("/MenuType")&&n.equals("<init>")
                                ||owner.endsWith("/SimpleParticleType")&&n.equals("<init>")&&d.equals("(Z)V");
                            return super.visitMethod(exposed?publicAccess(a):a,n,d,s,exceptions);
                        }
                    },0);bytes=writer.toByteArray();
                }
                ZipEntry copy=new ZipEntry(path);copy.setTime(0);output.putNextEntry(copy);output.write(bytes);output.closeEntry();
            }
        }
    }
}
