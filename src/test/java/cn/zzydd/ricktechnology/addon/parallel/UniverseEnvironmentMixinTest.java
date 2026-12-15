package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.testing.TestMixinService;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.*;
import java.io.InputStream;
import java.nio.file.*;
import java.util.*;

/**
 * Focused REAL Mixin transformer over real MC/Forge target bytes.
 * An isolated generated configuration avoids editing the production registration list owned by integration.
 * This proves injection/stack shape, not a Forge server start or client gameplay.
 */
public final class UniverseEnvironmentMixinTest {
    public static void main(String[] args) throws Exception {
        Path output = Path.of(System.getProperty("rtaddon.environment.output"));
        Files.createDirectories(output);
        MixinBootstrap.init();
        var transformer = TestMixinService.factory.createTransformer();
        var phase = MixinEnvironment.class.getDeclaredMethod("gotoPhase", MixinEnvironment.Phase.class);
        phase.setAccessible(true); phase.invoke(null, MixinEnvironment.Phase.DEFAULT);
        boolean client = System.getProperty("rtaddon.test.side", "SERVER").equals("CLIENT");
        MixinEnvironment.getDefaultEnvironment().setSide(client ? MixinEnvironment.Side.CLIENT : MixinEnvironment.Side.SERVER);
        Mixins.addConfiguration("rtaddon.environment-test.mixins.json");
        List<String> targets = new ArrayList<>(List.of("net.minecraft.world.level.Level", "net.minecraft.server.level.ServerLevel",
            "net.minecraft.server.level.ServerPlayer"));
        if (client) targets.add("net.minecraft.client.multiplayer.ClientLevel");
        for (String target : targets) {
            byte[] original;
            try (InputStream stream = UniverseEnvironmentMixinTest.class.getClassLoader()
                    .getResourceAsStream(target.replace('.', '/') + ".class")) {
                if (stream == null) throw new AssertionError(target);
                original = stream.readAllBytes();
            }
            byte[] transformed = transformer.transformClassBytes(target, target, original);
            assert !Arrays.equals(original, transformed) : target;
            ClassNode node = new ClassNode();
            new ClassReader(transformed).accept(node, 0);
            for (MethodNode method : node.methods)
                if ((method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) == 0)
                    new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
            if (target.equals("net.minecraft.world.level.Level")) {
                assert position(method(node, "m_46942_"), "solarTime") >= 0;
                assert position(method(node, "m_46941_"), "fixedMoonPhase") >= 0;
                assert position(method(node, "m_46940_"), "fixedMoonPhase") >= 0;
                assert node.methods.stream().noneMatch(m -> m.name.equals("m_8044_"))
                    : "LevelAccessor.dayTime calendar must remain inherited and unmodified";
            }
            if (target.endsWith("ServerPlayer")) {
                MethodNode sleep = method(node, "m_7720_");
                int bound = position(sleep, "m_9158_"), blocked = positionContaining(sleep, "rtaddon$nightCannotSleep");
                assert bound >= 0 && blocked > bound : "Bed is validated/bound before rejection";
                int nativeSleep = position(sleep, "m_7720_");
                assert blocked < nativeSleep : "No native sleeping or insomnia reset before rejection";
            }
            if (target.endsWith("ServerLevel")) {
                MethodNode clock = method(node, "m_8809_");
                assert positionContaining(clock, "rtaddon$longDay") >= 0;
                assert calls(clock, "m_8615_") == 1 : "Exactly the original daylight setter remains";
                MethodNode weather = method(node, "m_184096_");
                assert positionContaining(weather, "rtaddon$weather") > position(weather, "m_46471_")
                    : "Capture old rain flag before forcing weather so native transitions still broadcast";
            }
            Path file = output.resolve(target.replace('.', '/') + ".class");
            Files.createDirectories(file.getParent()); Files.write(file, transformed);
            System.out.println("PASS actual Mixin transform + ASM stack validation: " + target);
        }
        System.out.println("PASS environment Mixin scope/order on " + (client ? "CLIENT" : "SERVER"));
    }
    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(method -> method.name.equals(name)).findFirst().orElseThrow();
    }
    private static int position(MethodNode method, String name) {
        for (int i = 0; i < method.instructions.size(); i++)
            if (method.instructions.get(i) instanceof MethodInsnNode call && call.name.equals(name)) return i;
        return -1;
    }
    private static int positionContaining(MethodNode method, String fragment) {
        for (int i = 0; i < method.instructions.size(); i++)
            if (method.instructions.get(i) instanceof MethodInsnNode call && call.name.contains(fragment)) return i;
        return -1;
    }
    private static int calls(MethodNode method, String name) {
        int count = 0;
        for (var instruction : method.instructions)
            if (instruction instanceof MethodInsnNode call && call.name.equals(name)) count++;
        return count;
    }
}
