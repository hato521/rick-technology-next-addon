package cn.zzydd.ricktechnology.addon.testing;

import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import java.io.*;
import java.util.*;
import java.util.zip.*;

/** Resolves every production method/field descriptor against actual SRG dependency binaries. */
public final class LinkageCheck {
    private static final Map<String,ClassNode> CLASSES=new HashMap<>();
    private static final Set<String> ERRORS=new TreeSet<>();
    private static int references;
    public static void main(String[] args)throws Exception {
        try(ZipFile jar=new ZipFile(args[0])) {
            for(var entry:Collections.list(jar.entries())) {
                if(!entry.getName().endsWith(".class"))continue;
                if(!entry.getName().startsWith("cn/zzydd/ricktechnology/addon/"))
                    throw new AssertionError("Unexpected production class: "+entry.getName());
                ClassNode node=new ClassNode();new ClassReader(jar.getInputStream(entry)).accept(node,0);
                CLASSES.put(node.name,node);
            }
        }
        for(ClassNode node:List.copyOf(CLASSES.values())) {
            for(MethodNode method:node.methods) for(AbstractInsnNode insn:method.instructions) {
                if(insn instanceof MethodInsnNode call)check(call.owner,call.name,call.desc,true,node.name);
                else if(insn instanceof FieldInsnNode call)check(call.owner,call.name,call.desc,false,node.name);
                else if(insn instanceof InvokeDynamicInsnNode call) {
                    handle(call.bsm,node.name);
                    for(Object arg:call.bsmArgs)if(arg instanceof Handle h)handle(h,node.name);
                }
            }
        }
        if(!ERRORS.isEmpty())throw new AssertionError(String.join("\n",ERRORS));
        System.out.println("PASS runtime ABI: "+references+" method/field/handle references resolved against real binaries");
    }
    private static void handle(Handle h,String source) {
        check(h.getOwner(),h.getName(),h.getDesc(),h.getTag()>=Opcodes.H_INVOKEVIRTUAL,source);
    }
    private static void check(String owner,String name,String desc,boolean method,String source) {
        references++;
        if(owner.startsWith("["))return;
        if(!exists(owner,name,desc,method,new HashSet<>()))ERRORS.add(source+" -> "+owner+"."+name+desc);
    }
    private static boolean exists(String owner,String name,String desc,boolean method,Set<String> seen) {
        if(owner==null || !seen.add(owner))return false;
        ClassNode node=load(owner);if(node==null)return false;
        if(method) {
            if(node.methods.stream().anyMatch(m->m.name.equals(name)&&m.desc.equals(desc)))return true;
            // JVM signature-polymorphic MethodHandle / VarHandle calls.
            if(owner.equals("java/lang/invoke/MethodHandle")&&(name.equals("invoke")||name.equals("invokeExact")))return true;
            if(name.equals("<init>"))return false;
        } else if(node.fields.stream().anyMatch(f->f.name.equals(name)&&f.desc.equals(desc)))return true;
        if(exists(node.superName,name,desc,method,seen))return true;
        return node.interfaces.stream().anyMatch(i->exists(i,name,desc,method,seen));
    }
    private static ClassNode load(String name) {
        if(CLASSES.containsKey(name))return CLASSES.get(name);
        try(InputStream stream=LinkageCheck.class.getClassLoader().getResourceAsStream(name+".class")) {
            if(stream==null)return null;
            ClassNode node=new ClassNode();new ClassReader(stream).accept(node,ClassReader.SKIP_CODE);
            CLASSES.put(name,node);return node;
        }catch(IOException e){throw new UncheckedIOException(e);}
    }
}
