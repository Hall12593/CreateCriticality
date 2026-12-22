package dev.hall127.criticality;

import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

/** A tablet swallowed at any time, hungry or not, that gives an effect. */
public class MedicineItem extends Item {
    private final Holder<MobEffect> effect;
    private final int duration;

    public MedicineItem(Holder<MobEffect> effect, int duration, Properties properties) {
        super(properties);
        this.effect = effect;
        this.duration = duration;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        return ItemUtils.startUsingInstantly(level, player, hand);
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 24;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.EAT;
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (entity instanceof ServerPlayer player) {
            // Only the first tablet drives iodine out: more while it still works do nothing extra
            if (effect.is(Criticality.IODINE_PROTECTION.getKey()) && !player.hasEffect(effect))
                player.setData(Criticality.INTERNAL_DOSE, player.getData(Criticality.INTERNAL_DOSE).flushIodine());
            player.awardStat(Stats.ITEM_USED.get(this));
        }
        if (!level.isClientSide) entity.addEffect(new MobEffectInstance(effect, duration, 0, false, false, true));
        stack.consume(1, entity);
        return stack;
    }
}
