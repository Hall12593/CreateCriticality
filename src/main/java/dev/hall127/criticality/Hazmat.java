package dev.hall127.criticality;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * What a worn hazmat suit keeps out, and the wear it takes doing so. The cloth and rubber stop beta
 * and contamination; only the lead sheets sewn in do anything against gamma, and nothing worn stops neutrons.
 */
final class Hazmat {

    private static final EquipmentSlot[] SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    // Share of the body each slot covers
    private static final float[] COVERAGE = {0.2f, 0.4f, 0.25f, 0.15f};

    private Hazmat() {}

    /** Fraction of beta, acid and contamination kept off the skin, 0 to 1. */
    static float protection(Player player) {
        return soundness(player) * Config.HAZMAT_PROTECTION.get() / 100f;
    }

    /** Fraction of gamma the lead in it stops, 0 to 1. */
    static float gammaProtection(Player player) {
        return soundness(player) * Realism.hazmatGammaPercent() / 100f;
    }

    /** Fraction of dust and vapour the helmet's filter keeps out of the lungs, 0 to 1. */
    static float filter(Player player) {
        ItemStack helmet = player.getItemBySlot(EquipmentSlot.HEAD);
        return Criticality.isHazmat(helmet) ? condition(helmet) * Config.HAZMAT_PROTECTION.get() / 100f : 0f;
    }

    /** Holds up well until half worn, then falls away. */
    private static float condition(ItemStack stack) {
        return Math.min(1f, 0.2f + 1.6f * (1f - (float) stack.getDamageValue() / stack.getMaxDamage()));
    }

    /** How complete and undamaged the suit is, 0 to 1. */
    private static float soundness(Player player) {
        float sound = 0f;
        for (int i = 0; i < SLOTS.length; i++) {
            ItemStack stack = player.getItemBySlot(SLOTS[i]);
            if (Criticality.isHazmat(stack)) sound += COVERAGE[i] * condition(stack);
        }
        return sound;
    }

    /** Damages every worn piece at once. */
    static void scorch(Player player, int points) {
        for (EquipmentSlot slot : SLOTS) {
            ItemStack stack = player.getItemBySlot(slot);
            if (Criticality.isHazmat(stack)) stack.hurtAndBreak(points, player, slot);
        }
    }

    /** Spreads wear over the worn pieces. */
    static void wear(Player player, int points) {
        List<EquipmentSlot> worn = new ArrayList<>();
        for (EquipmentSlot slot : SLOTS)
            if (Criticality.isHazmat(player.getItemBySlot(slot))) worn.add(slot);
        for (int i = 0; i < points && !worn.isEmpty(); i++) {
            EquipmentSlot slot = worn.get(player.getRandom().nextInt(worn.size()));
            player.getItemBySlot(slot).hurtAndBreak(1, player, slot);
        }
    }
}
