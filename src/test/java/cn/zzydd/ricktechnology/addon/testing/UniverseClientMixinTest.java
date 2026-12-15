package cn.zzydd.ricktechnology.addon.testing;

import com.llamalad7.mixinextras.MixinExtrasBootstrap;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.*;
import java.util.*;

/** Focused real transformer test. Config resource path is supplied by the caller, not shared build state.
 * Uses actual Minecraft/base/BTC SRG classfiles; this is not an FML launch or GPU acceptance test. */
public final class UniverseClientMixinTest {
    public static void main(String[] args) throws Exception {
        MixinBootstrap.init();
        var transformer = TestMixinService.factory.createTransformer();
        MixinExtrasBootstrap.init();
        var phase = MixinEnvironment.class.getDeclaredMethod("gotoPhase", MixinEnvironment.Phase.class);
        phase.setAccessible(true); phase.invoke(null, MixinEnvironment.Phase.DEFAULT);
        MixinEnvironment.getDefaultEnvironment().setSide(MixinEnvironment.Side.CLIENT);
        Mixins.addConfiguration(args.length == 0 ? "rick_technology_addon.mixins.json" : args[0]);
        var targets = new ArrayList<>(List.of("net.minecraft.client.renderer.LevelRenderer"));
        if (MultiverseMixinTransformTest.hasLegacyBoundaryHud())
            targets.add("cn.zzydd.mcmod.rick_technology_btc.client.BoundaryHud");
        for (String target : targets) {
            byte[] input;
            try (var stream = UniverseClientMixinTest.class.getResourceAsStream("/" + target.replace('.', '/') + ".class")) {
                if (stream == null) throw new AssertionError("Missing actual target " + target);
                input = stream.readAllBytes();
            }
            byte[] result = transformer.transformClassBytes(target, target, input);
            assert !Arrays.equals(input, result) : "No real target transformation: " + target;
            ClassNode node = new ClassNode(); new ClassReader(result).accept(node, 0);
            for (var method : node.methods) {
                if (method.instructions.size() > 0)
                    new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
            }
            String owner = target.endsWith("LevelRenderer") ? "UniverseVisuals" : "UniverseHud";
            assert node.methods.stream().anyMatch(method -> calls(method, owner)) : "Missing presentation route " + target;
            if (target.endsWith("BoundaryHud")) {
                Set<String> warnings = new HashSet<>();
                for (var method : node.methods) for (var instruction : method.instructions)
                    if (instruction instanceof LdcInsnNode ldc && ldc.cst instanceof String text) warnings.add(text);
                assert warnings.contains("hud.rick_technology_btc.near_code_limit");
                assert warnings.contains("hud.rick_technology_btc.far_lands");
                assert warnings.contains("hud.rick_technology_btc.near_far_lands");
                assert warnings.contains("hud.rick_technology_btc.outside_absolute_border");
            }
            System.out.println("PASS actual universe client Mixin + stack verification: " + target);
        }
        MixinTransformTest.verifyPublicExtensions(true);
        System.out.println("PASS universe client real transformations BTC=" + Boolean.getBoolean("rtaddon.test.btc"));
    }
    private static boolean calls(MethodNode method, String owner) {
        for (var instruction : method.instructions)
            if (instruction instanceof MethodInsnNode call
                    && call.owner.equals("cn/zzydd/ricktechnology/addon/client/" + owner)) return true;
        return false;
    }
}
