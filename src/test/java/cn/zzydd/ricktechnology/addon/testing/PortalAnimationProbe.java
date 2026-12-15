package cn.zzydd.ricktechnology.addon.testing;

import com.electronwill.nightconfig.core.CommentedConfig;
import net.minecraftforge.common.ForgeConfigSpec;
import java.lang.reflect.*;
import java.util.*;

/** Executes transformed, real native entity methods in SRG form. No world/FML is started.
 * Level fixtures supply clocks and selected block states for real native endpoint/exit checks.
 * They do not start FML, generate chunks, exercise tickets or simulate player traversal.
 */
final class PortalAnimationProbe {
    private static final String PORTAL="cn.zzydd.mcmod.rick_technology.portal.PortalEntity";
    private static final String HOOKS="cn.zzydd.ricktechnology.addon.portal.PortalHooks";
    private static final String PAIRS="cn.zzydd.mcmod.rick_technology.portal.PortalPairService";
    private static final String PORTAL_PACKAGE="cn.zzydd.mcmod.rick_technology.portal.";
    private static final String BODY_WALLS="cn.zzydd.mcmod.rick_technology.portal.PortalBodyWalls";
    private static final String OPENING="cn.zzydd.ricktechnology.addon.portal.EmergencyOpening";
    private static final String WEAPON="cn.zzydd.ricktechnology.addon.weapon.PortalWeaponService";
    private static final String EXIT_LEVEL="cn.zzydd.ricktechnology.addon.testing.NativeExitLevel";
    private static final String SAVE="OpeningOverride";
    private final Class<?> type,entityType,levelType,tagType,accessorType;
    private final Object server,client,fixtureType;
    private final ForgeConfigSpec.IntValue nativeTicks;
    private PortalAnimationProbe(byte[] transformed)throws Exception {
        Class.forName("net.minecraft.SharedConstants").getMethod("m_142977_").invoke(null);
        Class.forName("net.minecraft.server.Bootstrap").getMethod("m_135870_").invoke(null);
        ClassLoader loader=new ClassLoader(PortalAnimationProbe.class.getClassLoader()) {
            @Override protected Class<?> loadClass(String name,boolean resolve)throws ClassNotFoundException {
                if(!name.equals(PORTAL)&&!name.startsWith(PORTAL+"$")&&!name.equals(HOOKS)&&!name.startsWith(HOOKS+"$")
                    &&!name.equals(PAIRS)&&!name.startsWith(PAIRS+"$")&&!name.equals(OPENING)&&!name.equals(EXIT_LEVEL)
                    &&!name.equals(WEAPON)&&!name.startsWith(WEAPON+"$")
                    &&!name.startsWith(PORTAL_PACKAGE+"OwnedPortalPairs")
                    &&!name.startsWith(PORTAL_PACKAGE+"PortalPairClosures")
                    &&!name.startsWith(PORTAL_PACKAGE+"PortalEndpointIndex")
                    &&!name.startsWith("cn.zzydd.mcmod.rick_technology.portal.PortalTeleportService")
                    &&!name.equals("cn.zzydd.mcmod.rick_technology.portal.PortalShotSettings")
                    &&!name.equals(BODY_WALLS)&&!name.startsWith(BODY_WALLS+"$"))return super.loadClass(name,resolve);
                synchronized(getClassLoadingLock(name)) {
                    Class<?> found=findLoadedClass(name);
                    if(found==null)try {
                        byte[] bytes=name.equals(PORTAL)?forgePersistenceFixture(transformed):name.equals(EXIT_LEVEL)?exitLevelBytes():getParent().getResourceAsStream(name.replace('.','/')+".class").readAllBytes();
                        found=defineClass(name,bytes,0,bytes.length);
                    }catch(java.io.IOException error){throw new ClassNotFoundException(name,error);}
                    if(resolve)resolveClass(found);return found;
                }
            }
        };
        type=loader.loadClass(PORTAL);entityType=Class.forName("net.minecraft.world.entity.EntityType");
        levelType=Class.forName("net.minecraft.world.level.Level");tagType=Class.forName("net.minecraft.nbt.CompoundTag");
        accessorType=Class.forName("net.minecraft.network.syncher.EntityDataAccessor");
        fixtureType=Arrays.stream(entityType.getFields()).filter(f->f.getType()==entityType).findFirst().orElseThrow().get(null);
        var unsafeField=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");unsafeField.setAccessible(true);
        var unsafe=(sun.misc.Unsafe)unsafeField.get(null);
        server=unsafe.allocateInstance(Class.forName("net.minecraft.server.level.ServerLevel"));
        client=unsafe.allocateInstance(Class.forName("net.minecraft.server.level.ServerLevel"));
        Object clock=unsafe.allocateInstance(Class.forName("net.minecraft.world.level.storage.PrimaryLevelData"));
        call(clock,"m_6253_",new Class[]{long.class},1L); // Avoid the separate native five-tick collision refresh.
        field(levelType,"f_46442_").set(server,clock);field(levelType,"f_46442_").set(client,clock);
        field(levelType,"f_46443_").setBoolean(client,true);
        Class<?> config=Class.forName("cn.zzydd.mcmod.rick_technology.config.ServerConfig");
        var spec=(ForgeConfigSpec)config.getField("SPEC").get(null);var settings=CommentedConfig.inMemory();
        spec.correct(settings);spec.setConfig(settings);
        nativeTicks=spec.getValues().get("portal.portalOpenTicks");
    }
    static String verify(byte[] transformed)throws Exception {
        new PortalAnimationProbe(transformed).run();
        return "PASS transformed emergency animation: real native server phase/visualScale, shorter-only override, normal portal isolation, native data packet round-trip and late tracking, new NBT, legacy-safe reload, invalid duration fallback, partial close animation, configure reset; visible entry, no premature phase change or forced transmission, no closing resurrection; native partner/exit checks on real air/stone states, unavailable pair refusal and once-only refresh; explicit Forge persistent-NBT fixture on vanilla-derived animation host (not full Forge)";
    }
    private void run()throws Exception {
        for(int[] example:new int[][]{{14,5},{1,0},{4,3},{5,0},{30,1}}) {
            int base=example[0],cap=example[1],effective=cap==0?base:cap;
            baseTicks(base);
            Object emergency=portal(server),normal=portal(server);
            call(emergency,"openingOverride",new Class[]{int.class},cap);
            for(int tick=1;tick<=base;tick++) {
                if(tick<=effective)call(emergency,"tickServerLifecycle",new Class[]{});
                call(normal,"tickServerLifecycle",new Class[]{});
                assert (int)call(emergency,"phase",new Class[]{})==(tick<effective?0:1);
                assert (int)call(normal,"phase",new Class[]{})==(tick<base?0:1);
            }
            assert !(boolean)call(emergency,"transmissionEnabled",new Class[]{}):"Animation must not force traversal";
            assert nativeTicks.get()==base;
        }
        baseTicks(14);
        earlyEntryVisuals();
        nativeExitAuthority();
        Object emergency=portal(server),normal=portal(server),remote=portal(client);
        call(emergency,"openingOverride",new Class[]{int.class},5);
        dataSet(emergency,"PHASE_TICKS",2);
        sync(emergency,remote); // Existing vanilla entity-data packet, including the new per-instance field.
        assert scale(emergency)>0 && scale(emergency)<1;
        assert near(scale(remote),scale(emergency));
        assert near(scale(normal),0);
        field(type,"clientVisualPhase").setInt(remote,0);field(type,"clientVisualTicks").setFloat(remote,2);
        assert near(scale(remote),scale(emergency)); // Client interpolation path, not just server phase ticks.
        Object later=portal(client);sync(emergency,later);assert near(scale(later),scale(emergency));
        baseTicks(1);assert near(scale(emergency),1f)&&near(scale(remote),1f);baseTicks(14);

        Method save=method(type,"m_7380_",tagType),read=method(type,"m_7378_",tagType);
        Object tag=tagType.getConstructor().newInstance();save.invoke(emergency,tag);
        assert (int)call(tag,"m_128451_",new Class[]{String.class},SAVE)==5;
        Object restored=portal(server);read.invoke(restored,tag);assert near(scale(restored),scale(emergency));
        for(Object bad:new Object[]{0,-1,201,Integer.MAX_VALUE,"3"}) {
            Object copy=call(tag,"m_6426_",new Class[]{});
            if(bad instanceof Integer)call(copy,"m_128405_",new Class[]{String.class,int.class},SAVE,bad);
            else call(copy,"m_128359_",new Class[]{String.class,String.class},SAVE,bad);
            read.invoke(restored,copy);assert near(scale(restored),0f);
        }
        call(tag,"m_128473_",new Class[]{String.class},SAVE);read.invoke(restored,tag);
        assert near(scale(restored),0f); // Pre-upgrade entity has no addon duration.

        Object old=call(tag,"m_6426_",new Class[]{});
        call(old,"m_128473_",new Class[]{String.class},"PortalFormat");
        call(old,"m_128379_",new Class[]{String.class,boolean.class},"TransmissionEnabled",true);
        read.invoke(restored,old);
        assert (boolean)call(restored,"legacyClosing",new Class[]{});
        assert !(boolean)call(restored,"transmissionEnabled",new Class[]{});
        Object during=tagType.getConstructor().newInstance();save.invoke(restored,during);
        read.invoke(restored,during);
        assert (boolean)call(restored,"legacyClosing",new Class[]{}):"Saved legacy closure cannot become an active new pair on re-read";
        dataSet(emergency,"PHASE",2);dataSet(normal,"PHASE",2);
        dataSet(emergency,"PHASE_TICKS",2);dataSet(normal,"PHASE_TICKS",2);
        assert near(scale(emergency),scale(normal)):"Closing must remain native";
        // Native configure outside an opening scope must clear any previous cap.
        Class<?> resource=Class.forName("net.minecraft.resources.ResourceLocation"),style=Class.forName("cn.zzydd.mcmod.rick_technology.portal.PortalStyle");
        Class<?> direction=Class.forName("net.minecraft.core.Direction"),vector=Class.forName("net.minecraft.world.phys.Vec3");
        method(type,"configure",UUID.class,UUID.class,UUID.class,resource,style,direction,vector).invoke(emergency,
            UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),resource.getConstructor(String.class).newInstance("minecraft:overworld"),
            style.getEnumConstants()[0],direction.getEnumConstants()[0],vector.getConstructor(double.class,double.class,double.class).newInstance(0.,64.,0.));
        assert near(scale(emergency),0f);
    }
    private void nativeExitAuthority()throws Exception {
        ClassLoader loader=type.getClassLoader();Class<?> pairs=loader.loadClass(PAIRS),opening=loader.loadClass(OPENING);
        Class<?> worldType=loader.loadClass(EXIT_LEVEL),scopeType=loader.loadClass(HOOKS+"$Scope");
        var uf=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");uf.setAccessible(true);
        Object world=((sun.misc.Unsafe)uf.get(null)).allocateInstance(worldType);
        field(levelType,"f_46442_").set(world,field(levelType,"f_46442_").get(server));
        field(levelType,"f_46421_").set(world,field(levelType,"f_46428_").get(null)); // Level.OVERWORLD
        Class<?> block=Class.forName("net.minecraft.world.level.block.Blocks");
        Object air=call(field(block,"f_50016_").get(null),"m_49966_",new Class[]{});
        Object stone=call(field(block,"f_50069_").get(null),"m_49966_",new Class[]{});
        var sample=worldType.getField("sample");var reads=worldType.getField("reads");
        Class<?> runtimeType=loader.loadClass(PAIRS+"$RuntimeState");var ctor=runtimeType.getDeclaredConstructor();ctor.setAccessible(true);
        Object runtime=ctor.newInstance();Map<Object,Object> states=(Map<Object,Object>)field(pairs,"STATES").get(null);
        states.put(null,runtime); // This clock-only fixture has no server; native identity map accepts that key.
        Object endpoints=field(runtimeType,"endpoints").get(runtime);
        var clear=method(endpoints.getClass(),"clear");
        var add=method(endpoints.getClass(),"add",Class.forName("net.minecraft.server.level.ServerLevel"),type);
        Class<?> resource=Class.forName("net.minecraft.resources.ResourceLocation");
        Object dim=resource.getConstructor(String.class).newInstance("minecraft:overworld");
        var ready=opening.getMethod("pairReady",scopeType);
        try {
            for(int scenario=0;scenario<4;scenario++) {
                clear.invoke(endpoints);sample.set(world,scenario==1?stone:air);reads.setInt(world,0);
                Object a=portal(world),b=portal(world);UUID idA=(UUID)call(a,"m_20148_",new Class[]{}),idB=(UUID)call(b,"m_20148_",new Class[]{});
                UUID pair=UUID.randomUUID(),owner=UUID.randomUUID();field(type,"pairId").set(a,pair);field(type,"pairId").set(b,pair);
                if (scenario != 2) {
                    field(type,"pairOpeningOrder").setLong(a,1L);
                    field(type,"pairOpeningOrder").setLong(b,1L);
                }
                call(a,"setPartner",new Class[]{UUID.class,resource},idB,dim);call(b,"setPartner",new Class[]{UUID.class,resource},idA,dim);
                assert (boolean)add.invoke(endpoints,world,a);
                if(scenario!=2)assert (boolean)add.invoke(endpoints,world,b);
                if(scenario==3)dataSet(a,"PHASE",2);
                Object metadata=tagType.getConstructor().newInstance();call(metadata,"m_128379_",new Class[]{String.class,boolean.class},"emergency",true);
                Object scope=scopeType.getConstructors()[0].newInstance(null,null,metadata);
                scopeType.getField("emergencySource").set(scope,a);scopeType.getField("emergencyTarget").set(scope,b);
                ready.invoke(null,scope);
                if(scenario<2) {
                    assert (int)call(a,"phase",new Class[]{})==0&&(int)call(b,"phase",new Class[]{})==0;
                    assert !(boolean)call(b,"fullyFormed",new Class[]{});
                    assert (boolean)call(a,"transmissionEnabled",new Class[]{})==(scenario==0);
                    assert (boolean)call(b,"transmissionEnabled",new Class[]{})==(scenario==0);
                    assert reads.getInt(world)>0:"Must perform real native exit-space reads";
                } else {
                    assert (int)call(a,"phase",new Class[]{})==(scenario==3?2:0);
                    assert reads.getInt(world)==0:"Missing/closing pair cannot be declared ready";
                }
                int before=reads.getInt(world);ready.invoke(null,scope);assert reads.getInt(world)==before;
                if(scenario==1) {
                    sample.set(world,air);pairs.getMethod("refreshTransmissionState",type).invoke(null,a);
                    assert (boolean)call(a,"transmissionEnabled",new Class[]{}):"Native later refresh still owns transmission";
                }
            }
        }finally{states.clear();}
    }
    /** Minimal real ServerLevel subclass: only block-state reads are supplied by the fixture. */
    private static byte[] exitLevelBytes() {
        var w=new org.objectweb.asm.ClassWriter(0);String name=EXIT_LEVEL.replace('.','/');
        w.visit(61,1,name,null,"net/minecraft/server/level/ServerLevel",null);
        w.visitField(1,"sample","Lnet/minecraft/world/level/block/state/BlockState;",null,null).visitEnd();
        w.visitField(1,"reads","I",null,null).visitEnd();
        var m=w.visitMethod(1,"m_8055_","(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",null,null);
        m.visitCode();m.visitVarInsn(25,0);m.visitInsn(89);m.visitFieldInsn(180,name,"reads","I");m.visitInsn(4);m.visitInsn(96);
        m.visitFieldInsn(181,name,"reads","I");m.visitVarInsn(25,0);m.visitFieldInsn(180,name,"sample","Lnet/minecraft/world/level/block/state/BlockState;");
        m.visitInsn(176);m.visitMaxs(3,2);m.visitEnd();
        var loaded=w.visitMethod(1,"m_46805_","(Lnet/minecraft/core/BlockPos;)Z",null,null);
        loaded.visitCode();loaded.visitInsn(4);loaded.visitInsn(172);loaded.visitMaxs(1,2);loaded.visitEnd();
        w.visitEnd();return w.toByteArray();
    }
    private void earlyEntryVisuals()throws Exception {
        for(int[] example:new int[][]{{14,5},{1,0},{4,3}}) {
            baseTicks(example[0]);int duration=example[1]==0?example[0]:example[1];
            Object early=portal(server),remote=portal(client),ordinary=portal(server);
            call(early,"openingOverride",new Class[]{int.class},example[1]);
            assert (boolean)call(early,"enableDuringOpening",new Class[]{});
            assert (int)call(early,"phase",new Class[]{})==1;
            assert (int)call(ordinary,"phase",new Class[]{})==0;
            assert !(boolean)call(early,"transmissionEnabled",new Class[]{}):"Advancing phase must not fake native exit readiness";
            assert near(scale(early),0);
            sync(early,remote);assert near(scale(remote),scale(early));
            field(type,"clientVisualPhase").setInt(remote,1);field(type,"clientVisualTicks").setFloat(remote,0);
            assert near(scale(remote),0):"Real phase interpolation must remain usable";
            Object tag=tagType.getConstructor().newInstance();method(type,"m_7380_",tagType).invoke(early,tag);
            Object restored=portal(server);method(type,"m_7378_",tagType).invoke(restored,tag);
            assert (int)call(restored,"phase",new Class[]{})==1&&near(scale(restored),scale(early));
            assert !(boolean)call(early,"enableDuringOpening",new Class[]{}):"Repeated readiness must not restart animation";
            for(int tick=1;tick<=duration;tick++) {
                call(early,"tickServerLifecycle",new Class[]{});
                assert (int)call(early,"phase",new Class[]{})==1;
                if(tick<duration)assert !(boolean)call(early,"fullyFormed",new Class[]{});
                else assert scale(early)>.999f;
            }
            dataSet(restored,"PHASE_TICKS",1);
            float previous=(float)call(restored,"visualScale",new Class[]{float.class},0f);
            method(type,"startClosingAnimation",boolean.class).invoke(restored,false);
            assert near((float)call(restored,"visualScale",new Class[]{float.class},0f),previous)
                :"Early-ready retraction must start at the visible radius";
            assert !(boolean)call(restored,"fullyFormed",new Class[]{});
            assert !(boolean)call(restored,"transmissionEnabled",new Class[]{});
            assert !(boolean)call(restored,"enableDuringOpening",new Class[]{}):"Closed pair must not reopen";
        }
        baseTicks(14);
    }
    private Object portal(Object world)throws Exception {
        Object p=type.getConstructor(entityType,levelType).newInstance(fixtureType,world);
        field(type,"ticketValidated").setBoolean(p,true);
        return p;
    }
    /** The animation host intentionally uses vanilla-derived Entity bytes, which lack Forge's
     * IForgeEntity storage and tracking flags. These allocated fixtures never join a world. Supply these edges to this TEST
     * entity. No portal logic is replaced; full patched Forge is separately tested by the probe. */
    private static byte[] forgePersistenceFixture(byte[] nativePortal){
        var reader=new org.objectweb.asm.ClassReader(nativePortal);
        var writer=new org.objectweb.asm.ClassWriter(reader,0);
        reader.accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9,writer){
            String owner;
            @Override public void visit(int version,int access,String name,String signature,String parent,String[] interfaces){
                owner=name;var list=new ArrayList<>(Arrays.asList(interfaces));
                list.add("net/minecraftforge/common/extensions/IForgeEntity");
                super.visit(version,access,name,signature,parent,list.toArray(String[]::new));
            }
            @Override public void visitEnd(){
                var added=super.visitMethod(1,"isAddedToWorld","()Z",null,null);
                added.visitCode();
                added.visitInsn(org.objectweb.asm.Opcodes.ICONST_0);
                added.visitInsn(org.objectweb.asm.Opcodes.IRETURN);
                added.visitMaxs(1,1);
                added.visitEnd();
                super.visitField(2,"rtaddonTestPersistentData","Lnet/minecraft/nbt/CompoundTag;",null,null).visitEnd();
                var m=super.visitMethod(1,"getPersistentData","()Lnet/minecraft/nbt/CompoundTag;",null,null);
                var ready=new org.objectweb.asm.Label();m.visitCode();
                m.visitVarInsn(25,0);m.visitFieldInsn(180,owner,"rtaddonTestPersistentData","Lnet/minecraft/nbt/CompoundTag;");
                m.visitJumpInsn(199,ready);m.visitVarInsn(25,0);m.visitTypeInsn(187,"net/minecraft/nbt/CompoundTag");
                m.visitInsn(89);m.visitMethodInsn(183,"net/minecraft/nbt/CompoundTag","<init>","()V",false);
                m.visitFieldInsn(181,owner,"rtaddonTestPersistentData","Lnet/minecraft/nbt/CompoundTag;");
                m.visitLabel(ready);m.visitFrame(3,0,null,0,null);
                m.visitVarInsn(25,0);m.visitFieldInsn(180,owner,"rtaddonTestPersistentData","Lnet/minecraft/nbt/CompoundTag;");
                m.visitInsn(176);m.visitMaxs(3,1);m.visitEnd();super.visitEnd();
            }
        },0);
        return writer.toByteArray();
    }
    private void baseTicks(int ticks)throws Exception { nativeTicks.set(ticks); }
    private float scale(Object portal)throws Exception {return (float)call(portal,"visualScale",new Class[]{float.class},.25f);}
    private Object data(Object portal)throws Exception {return call(portal,"m_20088_",new Class[]{});}
    private void dataSet(Object portal,String key,int value)throws Exception {
        call(data(portal),"m_135381_",new Class[]{accessorType,Object.class},field(type,key).get(null),value);
    }
    private void sync(Object from,Object to)throws Exception {
        List<?> values=(List<?>)call(data(from),"m_252804_",new Class[]{});
        Class<?> packet=Class.forName("net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket");
        Class<?> buffer=Class.forName("net.minecraft.network.FriendlyByteBuf");
        var raw=io.netty.buffer.Unpooled.buffer();
        try {
            Object buf=buffer.getConstructor(io.netty.buffer.ByteBuf.class).newInstance(raw);
            Object outgoing=packet.getConstructor(int.class,List.class).newInstance(77,values);
            call(outgoing,"m_5779_",new Class[]{buffer},buf);
            Object incoming=packet.getConstructor(buffer).newInstance(buf);
            call(data(to),"m_135356_",new Class[]{List.class},call(incoming,"f_133144_",new Class[]{}));
        }finally{raw.release();}
    }
    private static boolean near(float a,float b){return Math.abs(a-b)<0.00001f;}
    private static Field field(Class<?> type,String name)throws Exception {var f=type.getDeclaredField(name);f.setAccessible(true);return f;}
    private static Method method(Class<?> type,String name,Class<?>...params)throws Exception {var m=type.getDeclaredMethod(name,params);m.setAccessible(true);return m;}
    private static Object call(Object value,String name,Class<?>[] types,Object...args)throws Exception {
        return value.getClass().getMethod(name,types).invoke(value,args);
    }
}
