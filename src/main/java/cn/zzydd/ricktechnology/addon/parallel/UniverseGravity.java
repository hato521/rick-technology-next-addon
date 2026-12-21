package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraftforge.common.ForgeMod;
import java.util.UUID;

/**
 * Forge 1.20.1 uses forge:entity_gravity (ForgeMod.ENTITY_GRAVITY), not minecraft:generic.gravity.
 * Linked: UniverseEnvironmentEvents. Only our transient multiplier is added/removed; base and other mods survive.
 */
public final class UniverseGravity {
    public static final UUID MODIFIER_ID = UUID.fromString("493c1d25-746a-4c37-950b-054fc9a6a613");
    private UniverseGravity() {}

    public static void update(LivingEntity entity, double multiplier) {
        if (!ForgeMod.ENTITY_GRAVITY.isPresent()) return;
        apply(entity.getAttribute(ForgeMod.ENTITY_GRAVITY.get()), multiplier);
    }
    public static void remove(LivingEntity entity) { update(entity, 1); }

    /** Testable without constructing a Level or starting a Forge registry. Returns whether this changed anything. */
    public static boolean apply(AttributeInstance attribute, double multiplier) {
        if (attribute == null) return false;
        if (multiplier != UniverseTraits.Gravity.LOW.multiplier() && multiplier != 1
                && multiplier != UniverseTraits.Gravity.DOUBLE.multiplier())
            throw new IllegalArgumentException("Unsupported universe gravity multiplier");
        AttributeModifier current = attribute.getModifier(MODIFIER_ID);
        double amount = multiplier - 1;
        if (current != null && current.getAmount() == amount
                && current.getOperation() == AttributeModifier.Operation.MULTIPLY_TOTAL && multiplier != 1) return false;
        if (current != null) attribute.removeModifier(MODIFIER_ID);
        if (multiplier == 1) return current != null;
        attribute.addTransientModifier(new AttributeModifier(MODIFIER_ID, "Rick parallel overworld gravity",
            amount, AttributeModifier.Operation.MULTIPLY_TOTAL));
        return true;
    }
}
