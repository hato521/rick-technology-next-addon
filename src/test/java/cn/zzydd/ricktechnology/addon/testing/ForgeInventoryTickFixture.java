package cn.zzydd.ricktechnology.addon.testing;

import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import java.io.*;

/** Test-only representative Forge inventory route, NOT a full Forge patched Minecraft JAR.
 * Real Forge interface bytecode supplies slot adaptation and the final inventoryTick call.
 * Our raw vanilla test dependency lacks those interfaces and the Forge Inventory.tick patch.
 * Only these three classes are overlaid, never packaged in the production addon.
 */
public final class ForgeInventoryTickFixture implements Opcodes {
    private static final String INVENTORY="net/minecraft/world/entity/player/Inventory";
    private static final String PLAYER="net/minecraft/world/entity/player/Player";
    private static final String STACK="net/minecraft/world/item/ItemStack";
    private static final String ITEM="net/minecraft/world/item/Item";
    private static final String EXT="net/minecraftforge/common/extensions/";
    private ForgeInventoryTickFixture(){}
    public static boolean enabled(){return Boolean.getBoolean("rtaddon.test.forgeInventory");}
    public static byte[] prepare(String className,byte[] bytes) {
        String name=className.replace('.','/');
        if(!enabled()||!(name.equals(INVENTORY)||name.equals(STACK)||name.equals(ITEM)))return bytes;
        ClassNode node=new ClassNode();new ClassReader(bytes).accept(node,0);
        if(name.equals(INVENTORY)) {
            MethodNode method=node.methods.stream().filter(m->m.name.equals("m_36068_")&&m.desc.equals("()V")).findFirst().orElseThrow();
            // Equivalent inventory traversal, with Forge global slot/selected-slot arguments.
            // There must be NO direct ItemStack.inventoryTick invoke left for the old hook.
            method.instructions.clear();method.tryCatchBlocks.clear();method.localVariables=null;
            method.visibleLocalVariableAnnotations=null;method.invisibleLocalVariableAnnotations=null;
            Label loop=new Label(),next=new Label(),end=new Label();
            method.visitCode();method.visitInsn(ICONST_0);method.visitVarInsn(ISTORE,1);
            method.visitLabel(loop);method.visitFrame(F_FULL,2,new Object[]{INVENTORY,INTEGER},0,null);
            method.visitVarInsn(ILOAD,1);method.visitVarInsn(ALOAD,0);
            method.visitMethodInsn(INVOKEVIRTUAL,INVENTORY,"m_6643_","()I",false);
            method.visitJumpInsn(IF_ICMPGE,end);
            method.visitVarInsn(ALOAD,0);method.visitVarInsn(ILOAD,1);
            method.visitMethodInsn(INVOKEVIRTUAL,INVENTORY,"m_8020_","(I)L"+STACK+";",false);method.visitVarInsn(ASTORE,2);
            method.visitVarInsn(ALOAD,2);method.visitMethodInsn(INVOKEVIRTUAL,STACK,"m_41619_","()Z",false);
            method.visitJumpInsn(IFNE,next);
            method.visitVarInsn(ALOAD,2);
            player(method);method.visitMethodInsn(INVOKEVIRTUAL,PLAYER,"m_9236_","()Lnet/minecraft/world/level/Level;",false);
            player(method);method.visitVarInsn(ILOAD,1);
            method.visitVarInsn(ALOAD,0);method.visitFieldInsn(GETFIELD,INVENTORY,"f_35977_","I");
            method.visitMethodInsn(INVOKEVIRTUAL,STACK,"onInventoryTick",
                "(Lnet/minecraft/world/level/Level;L"+PLAYER+";II)V",false);
            method.visitLabel(next);method.visitFrame(F_FULL,3,new Object[]{INVENTORY,INTEGER,STACK},0,null);
            method.visitIincInsn(1,1);method.visitJumpInsn(GOTO,loop);
            method.visitLabel(end);method.visitFrame(F_FULL,2,new Object[]{INVENTORY,INTEGER},0,null);
            method.visitInsn(RETURN);method.visitMaxs(5,3);method.visitEnd();
        } else node.interfaces.add(EXT+(name.equals(STACK)?"IForgeItemStack":"IForgeItem"));
        ClassWriter writer=new ClassWriter(0);node.accept(writer);return writer.toByteArray();
    }
    private static void player(MethodVisitor method) {
        method.visitVarInsn(ALOAD,0);method.visitFieldInsn(GETFIELD,INVENTORY,"f_35978_","L"+PLAYER+";");
    }
    /** Fail if the pinned Forge library stops providing the verified delegate chain. */
    public static void verifyDelegates()throws IOException {
        requireCall(EXT+"IForgeItemStack",ITEM,"onInventoryTick",
            "(L"+STACK+";Lnet/minecraft/world/level/Level;L"+PLAYER+";II)V");
        requireCall(EXT+"IForgeItem",STACK,"m_41666_",
            "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;IZ)V");
    }
    private static void requireCall(String type,String owner,String name,String desc)throws IOException {
        ClassNode node=new ClassNode();
        try(InputStream in=ForgeInventoryTickFixture.class.getClassLoader().getResourceAsStream(type+".class")) {
            if(in==null)throw new IOException("Missing real Forge extension "+type);
            new ClassReader(in).accept(node,0);
        }
        for(MethodNode method:node.methods)if(method.name.equals("onInventoryTick"))
            for(AbstractInsnNode insn:method.instructions)
                if(insn instanceof MethodInsnNode call&&call.owner.equals(owner)&&call.name.equals(name)&&call.desc.equals(desc))return;
        throw new AssertionError("Forge inventory delegate changed: "+type+" -> "+owner+"."+name+desc);
    }
}
