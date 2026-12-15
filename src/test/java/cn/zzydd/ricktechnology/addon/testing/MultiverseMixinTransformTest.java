package cn.zzydd.ricktechnology.addon.testing;

import com.llamalad7.mixinextras.MixinExtrasBootstrap;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.*;
import java.util.*;

/** Real Forge-patched SRG bytecode. Does not bootstrap raw (not AT-processed) Forge classes;
 * the separate actual FML server probes are responsible for access transformers and execution. */
public final class MultiverseMixinTransformTest {
    static boolean hasLegacyBoundaryHud() {
        return Boolean.getBoolean("rtaddon.test.btc") && MultiverseMixinTransformTest.class.getResource(
                "/cn/zzydd/mcmod/rick_technology_btc/client/BoundaryHud.class") != null;
    }

    public static void main(String[] args)throws Exception {
        MixinBootstrap.init();var transformer=TestMixinService.factory.createTransformer();
        MixinExtrasBootstrap.init();
        var phase=MixinEnvironment.class.getDeclaredMethod("gotoPhase",MixinEnvironment.Phase.class);
        phase.setAccessible(true);phase.invoke(null,MixinEnvironment.Phase.DEFAULT);
        boolean client=System.getProperty("rtaddon.test.side","SERVER").equals("CLIENT");
        MixinEnvironment.getDefaultEnvironment().setSide(client?MixinEnvironment.Side.CLIENT:MixinEnvironment.Side.SERVER);
        Mixins.addConfiguration("rick_technology_addon.mixins.json");
        var targets=new ArrayList<>(List.of("net.minecraft.server.MinecraftServer","net.minecraft.server.level.ServerLevel",
            "net.minecraft.server.level.ServerPlayer","net.minecraft.server.players.PlayerList",
            "net.minecraft.server.network.ServerGamePacketListenerImpl","net.minecraft.world.entity.Entity",
            "net.minecraft.world.level.block.EndPortalBlock","net.minecraft.world.level.block.BaseFireBlock",
            "net.minecraft.server.level.ServerChunkCache",
            "net.minecraft.server.level.ChunkMap","net.minecraft.world.level.chunk.ChunkAccess","net.minecraft.world.level.chunk.LevelChunk",
            "net.minecraft.server.level.ThreadedLevelLightEngine","net.minecraft.world.level.Level",
            "net.minecraft.world.level.levelgen.structure.placement.StructurePlacement",
            "net.minecraft.world.level.entity.PersistentEntitySectionManager","net.minecraft.world.level.chunk.storage.EntityStorage",
            "net.minecraft.world.level.dimension.end.EndDragonFight","net.minecraft.world.entity.monster.Shulker","net.minecraft.server.level.WorldGenRegion"));
        if(client) {
            // The base control panel is extended via GunPanel and RickTechnologyClientApi.
            // MixinTransformTest.verifyPublicExtensions checks both ends of that registration.
            targets.addAll(List.of("net.minecraft.client.renderer.LevelRenderer","net.minecraft.client.multiplayer.ClientLevel"));
            if (hasLegacyBoundaryHud()) targets.add("cn.zzydd.mcmod.rick_technology_btc.client.BoundaryHud");
        }
        for(String name:targets) {
            byte[] input;
            try(var stream=MultiverseMixinTransformTest.class.getResourceAsStream("/"+name.replace('.','/')+".class")) {
                if(stream==null)throw new AssertionError("Missing actual target "+name);
                input=stream.readAllBytes();
            }
            byte[] output=transformer.transformClassBytes(name,name,input);
            if(Arrays.equals(input,output))throw new AssertionError("No transformation "+name);
            var node=new ClassNode();new ClassReader(output).accept(node,0);
            for(var method:node.methods)if(method.instructions.size()>0)new Analyzer<>(new BasicVerifier()).analyze(node.name,method);
            System.out.println("PASS real Forge multiverse Mixin and stack verification: "+name);
        }
        System.out.println("PASS multiverse actual Forge transformer side="+(client?"CLIENT":"SERVER")+" BTC="+Boolean.getBoolean("rtaddon.test.btc"));
    }
}
