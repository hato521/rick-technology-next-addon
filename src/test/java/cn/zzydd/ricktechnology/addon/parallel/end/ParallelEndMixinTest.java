package cn.zzydd.ricktechnology.addon.parallel.end;

import cn.zzydd.ricktechnology.addon.testing.TestMixinService;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/** Actual Mixin transformer over Forge 47.4.27 SRG inputs. Not a server or gameplay acceptance test. */
public final class ParallelEndMixinTest {
    public static void main(String[] args) throws Exception {
        MixinBootstrap.init();
        var transformer = TestMixinService.factory.createTransformer();
        var phase = MixinEnvironment.class.getDeclaredMethod("gotoPhase", MixinEnvironment.Phase.class);
        phase.setAccessible(true); phase.invoke(null, MixinEnvironment.Phase.DEFAULT);
        MixinEnvironment.getDefaultEnvironment().setSide(MixinEnvironment.Side.SERVER);
        Mixins.addConfiguration(args[0]);
        for (String type : List.of("net.minecraft.server.level.ServerLevel",
                "net.minecraft.world.level.entity.PersistentEntitySectionManager",
                "net.minecraft.world.level.chunk.storage.EntityStorage",
                "net.minecraft.world.level.dimension.end.EndDragonFight",
                "net.minecraft.world.entity.monster.Shulker")) {
            byte[] input;
            try (var stream = ParallelEndMixinTest.class.getClassLoader().getResourceAsStream(type.replace('.', '/') + ".class")) {
                if (stream == null) throw new AssertionError("Missing actual Forge binary " + type);
                input = stream.readAllBytes();
            }
            byte[] output = transformer.transformClassBytes(type, type, input);
            require(!Arrays.equals(input, output), "Mixin did not transform " + type);
            ClassNode node = node(output);
            for (MethodNode method : node.methods) if ((method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) == 0)
                new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
            if (type.endsWith(".ServerLevel")) {
                MethodNode save = method(node, "m_8806_");
                require(!calls(save, "m_5915_"), "Direct host world-data write remains in saveLevelData");
                require(node.methods.stream().anyMatch(m -> calls(m, "interceptVanillaSave")), "Missing local save guard");
                MethodNode bridge = node.methods.stream().filter(m -> calls(m, "interceptVanillaSave")).findFirst().orElseThrow();
                require(calls(bridge, "m_5915_"), "Native world fallback removed");
                require(node.methods.stream().anyMatch(m -> m.name.equals("rtaddon$endEntities")), "Missing entity manager");
            } else if (type.endsWith(".EndDragonFight")) {
                ClassNode before = node(input);
                // Lifecycle/combat methods themselves are untouched; only field readers/explicit bootstrap invokers added.
                for (String method : List.of("m_289745_", "m_64085_", "m_64095_"))
                    require(instructions(method(before, method)).equals(instructions(method(node, method))),
                        "Native fight method altered: " + method);
                require(calls(method(node, "rtaddon$endPortal"), "m_64093_"), "Portal invoker wrong target");
                require(calls(method(node, "rtaddon$endGateway"), "m_64089_"), "Gateway invoker wrong target");
            }
            Path outputFile = Path.of(args[1], type.replace('.', '/') + ".class");
            Files.createDirectories(outputFile.getParent()); Files.write(outputFile, output);
            System.out.println("PASS Forge 47.4.27 End mixin + stack verification: " + type);
        }
        System.out.println("PARALLEL_END_MIXIN_PASS");
    }
    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode(); new ClassReader(bytes).accept(node, 0); return node;
    }
    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst()
            .orElseThrow(() -> new AssertionError("Missing method " + node.name + "." + name));
    }
    private static boolean calls(MethodNode method, String name) {
        for (AbstractInsnNode insn : method.instructions) if (insn instanceof MethodInsnNode call && call.name.equals(name)) return true;
        return false;
    }
    private static List<String> instructions(MethodNode method) {
        java.util.ArrayList<String> result = new java.util.ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) if (insn.getOpcode() >= 0) {
            String value = Integer.toString(insn.getOpcode());
            if (insn instanceof MethodInsnNode call) value += call.owner + "." + call.name + call.desc;
            if (insn instanceof FieldInsnNode field) value += field.owner + "." + field.name + field.desc;
            result.add(value);
        }
        return result;
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
