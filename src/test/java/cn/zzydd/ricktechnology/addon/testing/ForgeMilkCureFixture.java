package cn.zzydd.ricktechnology.addon.testing;

import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Test-only exact control flow of Forge 47.4.0 LivingEntity.curePotionEffects, absent from the vanilla JAR.
 * Source: forge-1.20.1-47.4.0-sources.jar, patches/net/minecraft/world/entity/LivingEntity.java.patch.
 * This adds only that Forge method for real Mixin transformation; it is not a full FML runtime.
 */
public final class ForgeMilkCureFixture implements Opcodes {
    private static final String LIVING="net/minecraft/world/entity/LivingEntity",EFFECT="net/minecraft/world/effect/MobEffectInstance",
        STACK="net/minecraft/world/item/ItemStack",ITER="java/util/Iterator",REMOVE="net/minecraftforge/event/entity/living/MobEffectEvent$Remove";
    private ForgeMilkCureFixture(){}
    public static byte[] prepare(String className,byte[] bytes) {
        if(!className.replace('.','/').equals(LIVING))return bytes;
        ClassNode node=new ClassNode();new ClassReader(bytes).accept(node,0);
        if(node.methods.stream().anyMatch(m->m.name.equals("curePotionEffects")))return bytes;
        MethodNode m=new MethodNode(ACC_PUBLIC,"curePotionEffects","(L"+STACK+";)Z",null,null);node.methods.add(m);
        Label server=new Label(),loop=new Label(),next=new Label(),end=new Label();
        m.visitCode();m.visitVarInsn(ALOAD,0);m.visitMethodInsn(INVOKEVIRTUAL,LIVING,"m_9236_","()Lnet/minecraft/world/level/Level;",false);
        m.visitFieldInsn(GETFIELD,"net/minecraft/world/level/Level","f_46443_","Z");m.visitJumpInsn(IFEQ,server);
        m.visitInsn(ICONST_0);m.visitInsn(IRETURN);m.visitLabel(server);m.visitFrame(F_SAME,0,null,0,null);
        m.visitInsn(ICONST_0);m.visitVarInsn(ISTORE,2);m.visitVarInsn(ALOAD,0);m.visitFieldInsn(GETFIELD,LIVING,"f_20945_","Ljava/util/Map;");
        m.visitMethodInsn(INVOKEINTERFACE,"java/util/Map","values","()Ljava/util/Collection;",true);
        m.visitMethodInsn(INVOKEINTERFACE,"java/util/Collection","iterator","()Ljava/util/Iterator;",true);m.visitVarInsn(ASTORE,3);
        m.visitLabel(loop);m.visitFrame(F_FULL,4,new Object[]{LIVING,STACK,INTEGER,ITER},0,null);
        m.visitVarInsn(ALOAD,3);m.visitMethodInsn(INVOKEINTERFACE,ITER,"hasNext","()Z",true);m.visitJumpInsn(IFEQ,end);
        m.visitVarInsn(ALOAD,3);m.visitMethodInsn(INVOKEINTERFACE,ITER,"next","()Ljava/lang/Object;",true);m.visitTypeInsn(CHECKCAST,EFFECT);m.visitVarInsn(ASTORE,4);
        m.visitVarInsn(ALOAD,4);m.visitVarInsn(ALOAD,1);m.visitMethodInsn(INVOKEVIRTUAL,EFFECT,"isCurativeItem","(L"+STACK+";)Z",false);m.visitJumpInsn(IFEQ,next);
        m.visitFieldInsn(GETSTATIC,"net/minecraftforge/common/MinecraftForge","EVENT_BUS","Lnet/minecraftforge/eventbus/api/IEventBus;");
        m.visitTypeInsn(NEW,REMOVE);m.visitInsn(DUP);m.visitVarInsn(ALOAD,0);m.visitVarInsn(ALOAD,4);
        m.visitMethodInsn(INVOKESPECIAL,REMOVE,"<init>","(L"+LIVING+";L"+EFFECT+";)V",false);
        m.visitMethodInsn(INVOKEINTERFACE,"net/minecraftforge/eventbus/api/IEventBus","post","(Lnet/minecraftforge/eventbus/api/Event;)Z",true);m.visitJumpInsn(IFNE,next);
        m.visitVarInsn(ALOAD,0);m.visitVarInsn(ALOAD,4);m.visitMethodInsn(INVOKEVIRTUAL,LIVING,"m_7285_","(L"+EFFECT+";)V",false);
        m.visitVarInsn(ALOAD,3);m.visitMethodInsn(INVOKEINTERFACE,ITER,"remove","()V",true);m.visitInsn(ICONST_1);m.visitVarInsn(ISTORE,2);
        m.visitVarInsn(ALOAD,0);m.visitInsn(ICONST_1);m.visitFieldInsn(PUTFIELD,LIVING,"f_20948_","Z");
        m.visitLabel(next);m.visitFrame(F_FULL,5,new Object[]{LIVING,STACK,INTEGER,ITER,EFFECT},0,null);m.visitJumpInsn(GOTO,loop);
        m.visitLabel(end);m.visitFrame(F_FULL,4,new Object[]{LIVING,STACK,INTEGER,ITER},0,null);m.visitVarInsn(ILOAD,2);m.visitInsn(IRETURN);
        m.visitMaxs(5,5);m.visitEnd();ClassWriter writer=new ClassWriter(0);node.accept(writer);return writer.toByteArray();
    }
}
