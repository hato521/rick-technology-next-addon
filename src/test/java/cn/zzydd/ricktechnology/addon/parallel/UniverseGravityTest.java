package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import java.util.UUID;

/** Actual MC AttributeInstance arithmetic plus a dry-jump bound. Collision requires a live game. */
public final class UniverseGravityTest {
    public static void main(String[] args) {
        int[] changes = {0};
        var attribute = new AttributeInstance(new RangedAttribute("test.gravity", .08, -8, 8), ignored -> changes[0]++);
        double high = UniverseTraits.Gravity.DOUBLE.multiplier();
        assert high == 1.2 && UniverseGravity.apply(attribute, high);
        assert Math.abs(attribute.getValue() - .096) < 1e-12;
        assert clearTicks(attribute.getValue()) == 3 : "Full-block jump needs horizontal clearance time";
        assert clearTicks(.08 * 2) == 0 && clearTicks(.08 * 1.5) == 0;
        assert clearTicks(.08 * 1.25) == 2;
        assert UniverseGravity.apply(attribute, 1);
        assert clearTicks(attribute.getValue()) == 6;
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
        assert UniverseGravity.apply(attribute, high);
        assert Math.abs(attribute.getValue() - .156) < 1e-12;
        after = changes[0];
        for (int i = 0; i < 500; i++) assert !UniverseGravity.apply(attribute, high);
        assert changes[0] == after;
        attribute.setBaseValue(.12);
        assert Math.abs(attribute.getValue() - .2184) < 1e-12;
        assert UniverseGravity.apply(attribute, 1);
        assert attribute.getBaseValue() == .12 : "Leaving must preserve intervening base changes";
        assert Math.abs(attribute.getValue() - .182) < 1e-12;
        assert attribute.getModifier(additionId) != null && attribute.getModifier(multiplyId) != null;
        assert attribute.getModifier(UniverseGravity.MODIFIER_ID) == null;
        assert !UniverseGravity.apply(attribute, 1);
        assert !UniverseGravity.apply(null, .5);
        System.out.println("PASS gravity: actual AttributeInstance MULTIPLY_TOTAL 0.5/1.2, 3 ticks above a block in the dry-jump model, reversible own UUID, other-mod modifiers/base edits preserved, 500 clean unchanged ticks per trait");
    }

    // LivingEntity.jumpFromGround and travel move before applying the Forge gravity and drag.
    private static int clearTicks(double gravity) {
        double height = 0, velocity = .42F;
        int clear = 0;
        for (int tick = 0; tick < 30; tick++) {
            height += velocity;
            if (height >= 1) clear++;
            if (height <= 0) break;
            velocity = (velocity - gravity) * .98F;
        }
        return clear;
    }
}
