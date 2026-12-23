package dev.hall127.criticality;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** While held, crackles and shows the beta and gamma around the holder. Neutrons and dust pass it by. */
public class GeigerCounterItem extends Item {

    static final int NEEDLE_STEPS = 12;

    public GeigerCounterItem(Properties properties) {
        super(properties);
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (!(entity instanceof ServerPlayer player)) return;
        boolean held = selected || player.getOffhandItem() == stack;
        float rate = held ? RadiationDose.geigerRate(player) : 0f;

        // Logarithmic dial: 1 mSv/h barely moves it, 10 Sv/h pins it
        int needle = rate < 1f ? 0 : Math.min(NEEDLE_STEPS, 1 + (int) (Math.log10(rate) / 4.0 * (NEEDLE_STEPS - 1)));
        // Only written on change, so the stack is not resent every tick
        if (stack.getOrDefault(Criticality.NEEDLE, 0) != needle)
            stack.set(Criticality.NEEDLE, needle);
        if (!held) return;

        // Background radiation: the odd click, a few more up high
        float background = RadiationDose.background(player.getY());
        if (rate < 1f) {
            // About one click every three seconds at sea level
            float chance = background * 170f + rate * 0.25f;
            if (player.getRandom().nextFloat() < chance)
                player.playNotifySound(Criticality.GEIGER_CLICK.get(), SoundSource.PLAYERS, 0.8f, 1.0f);
        } else if (level.getGameTime() % 5 == 0) {
            // Each sample lasts 5 ticks; the densest one sounds like a continuous hiss
            int density = rate < 50f ? 0 : rate < 300f ? 1 : rate < 1500f ? 2 : 3;
            player.playNotifySound(Criticality.GEIGER_SOUNDS.get(density).get(), SoundSource.PLAYERS, 0.8f, 1.0f);
        }
        if (level.getGameTime() % 10 == 0) {
            ChatFormatting color = rate < 10f ? ChatFormatting.GREEN
                    : rate < 1000f ? ChatFormatting.YELLOW : ChatFormatting.RED;
            if (rate >= 1f) Milestones.read(player, RadiationDose.formatRate(rate + background));
            player.displayClientMessage(
                    Component.literal("\u2622 " + RadiationDose.formatRate(rate + background)).withStyle(color), true);
        }
    }

    // The needle moving must not replay the equip animation
    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged;
    }
}
