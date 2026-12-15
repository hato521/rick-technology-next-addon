package cn.zzydd.ricktechnology.addon.testing;

import com.llamalad7.mixinextras.MixinExtrasBootstrap;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;
import java.nio.file.*;
import java.util.*;

/** Run with actual Forge SRG server classes first on the classpath, not the vanilla compile fixture. */
public final class UniverseTravelMixinTest {
    public static void main(String[] args) throws Exception {
        MixinBootstrap.init();
        var transformer = TestMixinService.factory.createTransformer();
        MixinExtrasBootstrap.init();
        var phase = MixinEnvironment.class.getDeclaredMethod("gotoPhase", MixinEnvironment.Phase.class);
        phase.setAccessible(true); phase.invoke(null, MixinEnvironment.Phase.DEFAULT);
        MixinEnvironment.getDefaultEnvironment().setSide(MixinEnvironment.Side.SERVER);
        Mixins.addConfiguration(args[0]);
        for (String name : List.of("net.minecraft.world.entity.Entity", "net.minecraft.server.level.ServerPlayer",
                "net.minecraft.server.players.PlayerList", "net.minecraft.server.network.ServerGamePacketListenerImpl",
                "net.minecraft.world.level.block.EndPortalBlock")) {
            byte[] input;
            try (var stream = UniverseTravelMixinTest.class.getClassLoader().getResourceAsStream(name.replace('.', '/') + ".class")) {
                if (stream == null) throw new AssertionError("Missing binary " + name);
                input = stream.readAllBytes();
            }
            ClassNode before = node(input);
            if (name.equals("net.minecraft.world.entity.Entity") || name.equals("net.minecraft.server.level.ServerPlayer"))
                require(before.methods.stream().anyMatch(m -> m.name.equals("changeDimension")
                    && m.desc.contains("net/minecraftforge/common/util/ITeleporter")), "Actual Forge travel overload required");
            byte[] output = transformer.transformClassBytes(name, name, input);
            require(!Arrays.equals(input, output), "No transformation: " + name);
            ClassNode after = node(output);
            for (MethodNode method : after.methods) if ((method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) == 0)
                new Analyzer<>(new BasicVerifier()).analyze(after.name, method);
            switch (name) {
                case "net.minecraft.world.entity.Entity" -> {
                    require(calls(after, "netherLookup") && calls(after, "nether"), "Native wait tick must reach local route");
                    require(after.methods.stream().filter(m -> m.name.equals("rtaddon$changeDimension"))
                        .flatMap(m -> java.util.stream.StreamSupport.stream(m.instructions.spliterator(), false))
                        .anyMatch(i -> i instanceof MethodInsnNode call && call.name.equals("changeDimension")
                            && call.getOpcode() == Opcodes.INVOKEVIRTUAL), "Invoker must dispatch the ServerPlayer override");
                }
                case "net.minecraft.server.level.ServerPlayer" ->
                    require(calls(after, "bound") && calls(after, "constructing"), "Binding/constructor scoped hooks");
                case "net.minecraft.server.players.PlayerList" ->
                    require(calls(after, "respawn") && calls(after, "respawning"), "Native respawn must use ready context");
                case "net.minecraft.server.network.ServerGamePacketListenerImpl" -> require(calls(after, "deferCommand"), "Async packet resume hook");
                case "net.minecraft.world.level.block.EndPortalBlock" -> require(calls(after, "end"), "End portal local route");
            }
            Path file = Path.of(args[1], name.replace('.', '/') + ".class");
            Files.createDirectories(file.getParent()); Files.write(file, output);
            System.out.println("PASS real Forge travel Mixin + stack verification: " + name);
        }
    }
    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode(); new ClassReader(bytes).accept(node, 0); return node;
    }
    private static boolean calls(ClassNode node, String method) {
        return node.methods.stream().flatMap(m -> java.util.stream.StreamSupport.stream(m.instructions.spliterator(), false))
            .anyMatch(i -> i instanceof MethodInsnNode call && call.owner.startsWith("cn/zzydd/ricktechnology/addon/parallel/Universe")
                && call.name.equals(method));
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
