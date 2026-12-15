package cn.zzydd.ricktechnology.addon.testing;

import java.io.*;
import java.net.URL;
import java.util.*;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.launch.platform.container.*;
import org.spongepowered.asm.logging.*;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.IMixinTransformerFactory;
import org.spongepowered.asm.service.*;
import org.spongepowered.asm.util.ReEntranceLock;

/** Test host for the REAL Mixin 0.8.5 transformer, reading REAL dependency classfiles. */
public final class TestMixinService implements IMixinService,IClassProvider,IClassBytecodeProvider,ITransformerProvider,IClassTracker {
    public static IMixinTransformerFactory factory;
    private final ReEntranceLock lock=new ReEntranceLock(1);
    private final ClassLoader loader=getClass().getClassLoader();
    public String getName(){return "RickAddonBytecodeTest";}
    public boolean isValid(){return true;}
    public void prepare(){}
    public MixinEnvironment.Phase getInitialPhase(){return MixinEnvironment.Phase.PREINIT;}
    public void offer(IMixinInternal internal){if(internal instanceof IMixinTransformerFactory value)factory=value;}
    public void init(){}
    public void beginPhase(){}
    public void checkEnv(Object bootSource){}
    public ReEntranceLock getReEntranceLock(){return lock;}
    public IClassProvider getClassProvider(){return this;}
    public IClassBytecodeProvider getBytecodeProvider(){return this;}
    public ITransformerProvider getTransformerProvider(){return this;}
    public IClassTracker getClassTracker(){return this;}
    public IMixinAuditTrail getAuditTrail(){return null;}
    public Collection<String> getPlatformAgents(){return List.of();}
    public IContainerHandle getPrimaryContainer(){return new ContainerHandleVirtual("rick-addon-test");}
    public Collection<IContainerHandle> getMixinContainers(){return List.of();}
    public InputStream getResourceAsStream(String name){return loader.getResourceAsStream(name);}
    public String getSideName(){return System.getProperty("rtaddon.test.side","CLIENT");}
    public MixinEnvironment.CompatibilityLevel getMinCompatibilityLevel(){return MixinEnvironment.CompatibilityLevel.JAVA_17;}
    public MixinEnvironment.CompatibilityLevel getMaxCompatibilityLevel(){return MixinEnvironment.CompatibilityLevel.JAVA_17;}
    public ILogger getLogger(String name){return new LoggerAdapterConsole(name);}
    public URL[] getClassPath(){return new URL[0];}
    public Class<?> findClass(String name)throws ClassNotFoundException{return findClass(name,false);}
    public Class<?> findClass(String name,boolean init)throws ClassNotFoundException{return Class.forName(name,init,loader);}
    public Class<?> findAgentClass(String name,boolean init)throws ClassNotFoundException{return findClass(name,init);}
    public ClassNode getClassNode(String name)throws IOException,ClassNotFoundException{return getClassNode(name,false);}
    public ClassNode getClassNode(String name,boolean transformers)throws IOException,ClassNotFoundException {
        try(InputStream stream=getResourceAsStream(name.replace('.','/')+".class")) {
            if(stream==null)throw new ClassNotFoundException(name);
            ClassNode node=new ClassNode();
            new ClassReader(ForgeMilkCureFixture.prepare(name,ForgeInventoryTickFixture.prepare(name,stream.readAllBytes()))).accept(node,0);return node;
        }
    }
    public Collection<ITransformer> getTransformers(){return List.of();}
    public Collection<ITransformer> getDelegatedTransformers(){return List.of();}
    public void addTransformerExclusion(String name){}
    public void registerInvalidClass(String name){}
    public boolean isClassLoaded(String name){return false;}
    public String getClassRestrictions(String name){return "";}
}
