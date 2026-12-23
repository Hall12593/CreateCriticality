package dev.hall127.criticality;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

import java.util.List;
import java.util.Map;

/**
 * A fuel rod in hand: fresh, part burnt or spent. It shows its history, and a spent rod still hot
 * with decay heat burns whoever carries it.
 */
public class FuelRodItem extends BlockItem {

    /** The spent rod places the same block as the fresh one; only the fresh one names it. */
    private final boolean spent, mox;

    public FuelRodItem(Block block, Properties properties, boolean spent) {
        this(block, properties, spent, false);
    }

    /** The MOX rod, like the spent one, places the uranium rod's block and names itself. */
    public FuelRodItem(Block block, Properties properties, boolean spent, boolean mox) {
        super(block, properties);
        this.spent = spent;
        this.mox = mox;
    }

    @Override
    public void registerBlocks(Map<Block, Item> map, Item item) {
        if (!spent && !mox) super.registerBlocks(map, item);
    }

    /** A BlockItem takes its block's name; the spent and MOX rods have their own. */
    @Override
    public String getDescriptionId() {
        return spent ? "item." + Criticality.MODID + ".spent_fuel_rod"
                : mox ? "item." + Criticality.MODID + ".mox_fuel_rod" : super.getDescriptionId();
    }

    /** A spent MOX rod says so. */
    @Override
    public Component getName(ItemStack stack) {
        FuelRodBlockEntity.Fuel fuel = stack.get(Criticality.FUEL.get());
        if (spent && fuel != null && fuel.mox()) return Component.translatable("item." + Criticality.MODID + ".spent_mox_fuel_rod");
        if (!spent && !mox && fuel != null && fuel.grade() > Enrichment.LOWEST)
            return Component.translatable("item." + Criticality.MODID + ".graded_fuel_rod", super.getName(stack), fuel.grade());
        return super.getName(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        super.appendHoverText(stack, context, lines, flag);
        FuelRodBlockEntity.Fuel fuel = stack.get(Criticality.FUEL.get());
        if (fuel == null && spent) fuel = new FuelRodBlockEntity.Fuel(1f, 0f, 0L);
        if (fuel == null && mox) lines.add(Component.translatable("criticality.fuel.mox").withStyle(net.minecraft.ChatFormatting.GOLD));
        // A new rod of a higher grade carries a history too, for the grade alone
        int grade = fuel == null ? Enrichment.LOWEST : fuel.grade();
        if (fuel == null || fuel.equals(FuelRodBlockEntity.Fuel.fresh(grade))) {
            if (!mox) lines.add(Component.translatable("criticality.fuel.grade", grade).withStyle(net.minecraft.ChatFormatting.AQUA));
            float days = Realism.shownFuelLife() * Enrichment.life(grade);
            lines.add(Component.translatable("criticality.fuel.fresh",
                    String.format("%.0f", days), String.format("%.0f", days / 3f)).withStyle(net.minecraft.ChatFormatting.GRAY));
            return;
        }
        Level level = net.neoforged.fml.loading.FMLEnvironment.dist.isClient() ? ClientTime.level() : null;
        FuelRodBlockEntity.describe(lines, fuel, level == null ? fuel.decayAt() : level.getGameTime(), "");
    }

    /** Hot spent fuel in the inventory sets its carrier alight, hazmat suit or not. */
    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (level.isClientSide() || level.getGameTime() % 20 != 0) return;
        FuelRodBlockEntity.Fuel fuel = stack.get(Criticality.FUEL.get());
        if (fuel == null) return;
        // A fresh rod that only picked up a trace in an idle core (saved before such rods came out
        // plain) is a fresh rod again, so it stacks
        if (!spent && fuel.burnup() < 1e-5f
                && fuel.decayAt(level.getGameTime()) < 1e-3f && fuel.xenon() < 0.01f && fuel.iodine() < 0.01f) {
            if (fuel.grade() == Enrichment.LOWEST) stack.remove(Criticality.FUEL.get());
            else if (!fuel.equals(FuelRodBlockEntity.Fuel.fresh(fuel.grade()))) stack.set(Criticality.FUEL.get(), FuelRodBlockEntity.Fuel.fresh(fuel.grade()));
            return;
        }
        if (!(entity instanceof ServerPlayer player) || player.isCreative() || player.isSpectator()) return;
        float heat = fuel.decayAt(level.getGameTime());
        if (heat < FuelRodBlockEntity.COOLED) return;
        player.igniteForSeconds(heat >= 0.6f ? 4 : 2);
        player.hurt(level.damageSources().hotFloor(), heat >= 0.6f ? 3f : 1f);
    }

    /** The client's level, kept out of the item so a dedicated server never loads client classes. */
    static final class ClientTime {
        static Level level() {
            return net.minecraft.client.Minecraft.getInstance().level;
        }
    }
}
