package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import java.util.UUID;

/** Actual MC AttributeInstance arithmetic, not an attribute mock or replacement physics implementation. */
public final class UniverseGravityTest {
    public static void main(String[] args) {
        int[] changes = {0};
        var attribute = new AttributeInstance(new RangedAttribute("test.gravity", .08, -8, 8), ignored -> changes[0]++);
        UUID additionId = UUID.fromString("b2e30f9e-3f85-4088-b5ab-f5ecf37bcf99");
        UUID multiplyId = UUID.fromString("1bc99893-a1c0-416d-87c5-edc54edc381e");
        attribute.addPermanentModifier(new AttributeModifier(additionId, "other mod addition", .02, AttributeModifier.Operation.ADDITION));
        attribute.addPermanentModifier(new AttributeModifier(multiplyId, "other mod multiplier", .3, AttributeModifier.Operation.MULTIPLY_TOTAL));
        double baseline = attribute.getValue();
        assert Math.abs(baseline - .13) < 1e-12;
        assert UniverseGravity.apply(attribute, .5);
        assert attribute.getBaseValue() == .08 && Math.abs(attribute.getValue() - .065) < 1e-12;
        int after = changes[0];
        for (int i = 0; i < 500; i++) assert !UniverseGravity.apply(attribute, .5);
        assert changes[0] == after : "Unchanged ticks must not dirty/sync attributes";
        assert UniverseGravity.apply(attribute, 2);
        assert Math.abs(attribute.getValue() - .26) < 1e-12;
        attribute.setBaseValue(.12);
        assert Math.abs(attribute.getValue() - .364) < 1e-12;
        assert UniverseGravity.apply(attribute, 1);
        assert attribute.getBaseValue() == .12 : "Leaving must preserve intervening base changes";
        assert Math.abs(attribute.getValue() - .182) < 1e-12;
        assert attribute.getModifier(additionId) != null && attribute.getModifier(multiplyId) != null;
        assert attribute.getModifier(UniverseGravity.MODIFIER_ID) == null;
        assert !UniverseGravity.apply(attribute, 1);
        assert !UniverseGravity.apply(null, .5);
        System.out.println("PASS gravity: actual AttributeInstance MULTIPLY_TOTAL 0.5/2, reversible own UUID, other-mod modifiers/base edits preserved, 500 clean unchanged ticks");
    }
}
