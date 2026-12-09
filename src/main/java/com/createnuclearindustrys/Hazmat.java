package com.createnuclearindustrys;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** How much radiation a worn hazmat suit keeps out, and the wear it takes doing so. */
final class Hazmat {

    private static final EquipmentSlot[] SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    // Share of the body each slot covers
    private static final float[] COVERAGE = {0.2f, 0.4f, 0.25f, 0.15f};

    private Hazmat() {}

    /** Fraction of radiation kept out, 0 to 1. A damaged piece protects less. */
    static float protection(Player player) {
        float protection = 0f;
        for (int i = 0; i < SLOTS.length; i++) {
            ItemStack stack = player.getItemBySlot(SLOTS[i]);
            if (!CreateNuclearIndustrys.isHazmat(stack)) continue;
            float condition = 1f - (float) stack.getDamageValue() / stack.getMaxDamage();
            // Holds up well until half worn, then falls away
            protection += COVERAGE[i] * Math.min(1f, 0.2f + 1.6f * condition);
        }
        return protection * Config.HAZMAT_PROTECTION.get() / 100f;
    }

    /** Damages every worn piece at once. */
    static void scorch(Player player, int points) {
        for (EquipmentSlot slot : SLOTS) {
            ItemStack stack = player.getItemBySlot(slot);
            if (CreateNuclearIndustrys.isHazmat(stack)) stack.hurtAndBreak(points, player, slot);
        }
    }

    /** Spreads wear over the worn pieces. */
    static void wear(Player player, int points) {
        List<EquipmentSlot> worn = new ArrayList<>();
        for (EquipmentSlot slot : SLOTS)
            if (CreateNuclearIndustrys.isHazmat(player.getItemBySlot(slot))) worn.add(slot);
        for (int i = 0; i < points && !worn.isEmpty(); i++) {
            EquipmentSlot slot = worn.get(player.getRandom().nextInt(worn.size()));
            player.getItemBySlot(slot).hurtAndBreak(1, player, slot);
        }
    }
}
