package dev.hall127.criticality;

import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.neoforged.neoforge.common.EffectCure;
import net.neoforged.neoforge.common.EffectCures;

import java.util.Set;

/** A medicine at work in the body; RadiationDose looks for it. Milk does not wash it out. */
public class MedicineEffect extends MobEffect {
    public MedicineEffect(int color) {
        super(MobEffectCategory.BENEFICIAL, color);
    }

    @Override
    public void fillEffectCures(Set<EffectCure> cures, MobEffectInstance instance) {
        super.fillEffectCures(cures, instance);
        cures.remove(EffectCures.MILK);
    }
}
