package dev.hall127.criticality;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

/**
 * Radiation Sickness — held while the body dose is high; see RadiationDose.
 * Slows and weakens, causes nausea and mining fatigue, while RadiationDose adds the burns.
 */
public class RadiationSicknessEffect extends MobEffect {

    public RadiationSicknessEffect() {
        super(MobEffectCategory.HARMFUL, 0x39d353); // sickly radioactive green

        this.addAttributeModifier(
                Attributes.MOVEMENT_SPEED,
                ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "effect.radiation_sickness.slowness"),
                -0.15,
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
        );
        this.addAttributeModifier(
                Attributes.ATTACK_DAMAGE,
                ResourceLocation.fromNamespaceAndPath(Criticality.MODID, "effect.radiation_sickness.weakness"),
                -4.0,
                AttributeModifier.Operation.ADD_VALUE
        );
    }

    /** Milk does nothing against radiation. */
    @Override
    public void fillEffectCures(java.util.Set<net.neoforged.neoforge.common.EffectCure> cures, MobEffectInstance instance) {
        super.fillEffectCures(cures, instance);
        cures.remove(net.neoforged.neoforge.common.EffectCures.MILK);
    }

    /** Called every 40 ticks (2 s). The amplifier is the stage set by RadiationDose. */
    @Override
    public boolean applyEffectTick(LivingEntity entity, int amplifier) {
        // Screen wobble — the signature symptom of acute radiation sickness
        entity.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 160, 0, false, false));
        // Too sick to mine or swing a tool properly
        entity.addEffect(new MobEffectInstance(MobEffects.DIG_SLOWDOWN, 80, 1, false, false));
        return true;
    }

    /** Trigger every 40 ticks (2 seconds). */
    @Override
    public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
        return duration % 40 == 0;
    }
}
