package dev.hall127.criticality;

import net.minecraft.network.chat.Component;

import net.minecraft.core.BlockPos;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

/** The reactor panel. It holds nothing: the screen reads the controller the client already has. */
public class ReactorMenu extends AbstractContainerMenu {

    final BlockPos pos;
    /** A map column to pick out, from a Rod Gauge; -1 for none, PICK to choose a rod for one. */
    final int highlight;
    static final int PICK = -2;
    // Server side only: the gauge that opened it, which slot of its panel, and where to stay near
    private BlockPos pickPanel, near;
    private int pickSlot = -1;

    ReactorMenu(int id, BlockPos pos) {
        this(id, pos, -1);
    }

    ReactorMenu(int id, BlockPos pos, int highlight) {
        super(Criticality.REACTOR_MENU.get(), id);
        this.pos = pos;
        this.highlight = highlight;
    }

    ReactorMenu(net.minecraft.world.inventory.MenuType<?> type, int id, BlockPos pos) {
        super(type, id);
        this.pos = pos;
        this.highlight = -1;
    }

    /** The computer's settings from a terminal: kept open while the player stays near it. */
    static void openComputer(Player player, BlockPos controller, BlockPos terminal) {
        player.openMenu(new SimpleMenuProvider((id, inventory, p) -> {
                    ReactorMenu menu = new ReactorMenu(Criticality.REACTOR_COMPUTER_MENU.get(), id, controller);
                    menu.near = terminal;
                    return menu;
                }, Criticality.REACTOR_COMPUTER.get().getName()), buffer -> buffer.writeBlockPos(controller));
    }

    /** The computer's settings, kept by the controller at {@code controller}. */
    static void openComputer(Player player, BlockPos controller) {
        player.openMenu(new SimpleMenuProvider((id, inventory, p) -> new ReactorMenu(
                        Criticality.REACTOR_COMPUTER_MENU.get(), id, controller),
                Criticality.REACTOR_COMPUTER.get().getName()), buffer -> buffer.writeBlockPos(controller));
    }

    static void open(Player player, BlockPos pos) {
        open(player, pos, -1);
    }

    /** The map opened from a gauge panel: kept open while the player stays near the panel. */
    static void openFromGauge(Player player, BlockPos controller, int highlight, BlockPos panel, int slot) {
        Component title = highlight >= 0 && player.level().getBlockEntity(controller) instanceof ReactorControllerBlockEntity be
                ? Component.translatable("criticality.gauge.map_title", be.rodName(highlight))
                : Component.translatable("criticality.gauge.pick_title");
        player.openMenu(new SimpleMenuProvider((id, inventory, p) -> {
            ReactorMenu menu = new ReactorMenu(id, controller, highlight);
            menu.near = panel;
            if (highlight == PICK) {
                menu.pickPanel = panel;
                menu.pickSlot = slot;
            }
            return menu;
        }, title), buffer -> {
            buffer.writeBlockPos(controller);
            buffer.writeVarInt(highlight);
        });
    }

    /** The panel, with one rod's column picked out on the map. */
    static void open(Player player, BlockPos pos, int highlight) {
        Component title = highlight >= 0 && player.level().getBlockEntity(pos) instanceof ReactorControllerBlockEntity be
                ? Component.translatable("criticality.gauge.map_title", be.rodName(highlight))
                : player.level().getBlockState(pos).getBlock().getName();
        player.openMenu(new SimpleMenuProvider((id, inventory, p) -> new ReactorMenu(id, pos, highlight), title), buffer -> {
            buffer.writeBlockPos(pos);
            buffer.writeVarInt(highlight);
        });
    }

    /** Buttons below ACTIONS are map columns: a click hands that rod to the computer or takes it back. */
    static final int ACTIONS = 10000;

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (highlight == PICK) {
            // A rod picked for the gauge that opened this
            if (id < ACTIONS && pickPanel != null && player.level().isLoaded(pos) && player.level().isLoaded(pickPanel) && player.level().getBlockEntity(pos) instanceof ReactorControllerBlockEntity be
                    && ReactorGauge.panel(player.level(), pickPanel) instanceof ReactorGauge.PanelBlockEntity panel
                    && panel.pickRod(pickSlot, be, id, player)) player.closeContainer();
            return true;
        }
        // The map a Rod Gauge opens is only for looking
        if (highlight < 0 && player.level().isLoaded(pos) && player.level().getBlockEntity(pos) instanceof ReactorControllerBlockEntity be) {
            if (id >= ReactorControllerBlockEntity.FUEL_HEIGHT_ACTION) {
                int code = id - ReactorControllerBlockEntity.FUEL_HEIGHT_ACTION;
                be.setFuelHeight(code / 32, code % 32);
            } else LogRecorder.watched(be, player, () -> {
                if (id < ACTIONS) be.toggleAutoRod(id);
                else be.computerAction(id - ACTIONS);
            });
        }
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.level().isLoaded(pos) && player.level().getBlockEntity(pos) instanceof ReactorControllerBlockEntity
                && player.distanceToSqr((near != null ? near : pos).getCenter()) < 64 * 64;
    }
}
