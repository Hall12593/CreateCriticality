package dev.hall127.criticality;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.foundation.block.IBE;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What the Pressurizer and the Steam Generator have in common: a solid box of one kind of block, as
 * big as the player builds it, that works as one. Its lowest corner keeps what is in it. What a pipe
 * reaches depends on its height: the bottom layer, the top layer, or anything between.
 */
final class BoxVessel {

    private BoxVessel() {}

    static final int MOST_WIDE = 5, LEAST_TALL = 3, MOST_TALL = 16;

    enum Part implements StringRepresentable {
        NONE, BOTTOM, MIDDLE, TOP;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    static final EnumProperty<Part> PART = EnumProperty.create("part", Part.class);

    /** Goes up when any such block is placed or broken, and when chunks load that a search had stopped at. */
    private static volatile int version;
    private static volatile boolean cutShort;

    static void chunkLoaded() {
        if (!cutShort) return;
        cutShort = false;
        version++;
    }

    static int version() {
        return version;
    }

    abstract static class VesselBlock<T extends VesselBlockEntity> extends Block implements IBE<T> {
        VesselBlock(Properties properties) {
            super(properties);
            registerDefaultState(defaultBlockState().setValue(PART, Part.NONE));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            super.createBlockStateDefinition(builder.add(PART));
        }

        @Override
        protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
            super.onPlace(state, level, pos, old, moving);
            if (!old.is(this)) version++;
        }

        @Override
        protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
            if (!newState.is(this)) {
                // Whichever block goes, the whole vessel is open: tell its lowest corner before this one is gone
                if (!level.isClientSide() && level.getBlockEntity(pos) instanceof VesselBlockEntity be && be.main() != null) be.main().open();
                version++;
            }
            IBE.onRemove(state, level, pos, newState);
        }
    }

    abstract static class VesselBlockEntity extends SmartBlockEntity implements IHaveGoggleInformation, Metered {
        /** The corners of the box it is part of; null while it is part of none. */
        BlockPos lo, hi;
        /** Why it is part of none, as a lang key's end. */
        private String problem = "not_box";
        private int checked = -1;

        VesselBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
            super(type, pos, state);
        }

        @Override
        public void addBehaviours(List<BlockEntityBehaviour> behaviours) {}

        boolean formed() {
            return lo != null && hi != null;
        }

        boolean isMain() {
            return formed() && worldPosition.equals(lo);
        }

        /** The block that keeps what is in the vessel; null while it is not complete, or that block is not loaded. */
        VesselBlockEntity main() {
            if (!formed() || level == null) return null;
            if (isMain()) return this;
            return level.isLoaded(lo) && level.getBlockEntity(lo) instanceof VesselBlockEntity be && be.getClass() == getClass() && lo.equals(be.lo) ? be : null;
        }

        int volume() {
            return !formed() ? 0 : base() * tall();
        }

        int base() {
            return (hi.getX() - lo.getX() + 1) * (hi.getZ() - lo.getZ() + 1);
        }

        int tall() {
            return hi.getY() - lo.getY() + 1;
        }

        Part part() {
            return !formed() ? Part.NONE : worldPosition.getY() == lo.getY() ? Part.BOTTOM : worldPosition.getY() == hi.getY() ? Part.TOP : Part.MIDDLE;
        }

        /** Broken open: what was in it is lost. */
        abstract void open();

        abstract IFluidHandler handler();

        /** Each tick, on the block that keeps the contents. */
        abstract void work();

        @Override
        public void tick() {
            super.tick();
            if (level == null || level.isClientSide()) return;
            if (checked != version) check();
            if (isMain()) work();
        }

        /** Works out the box this block is part of, for all of its blocks at once. */
        void check() {
            int now = version;
            Block kind = getBlockState().getBlock();
            Set<BlockPos> seen = new HashSet<>(Set.of(worldPosition));
            ArrayDeque<BlockPos> queue = new ArrayDeque<>(seen);
            int most = MOST_WIDE * MOST_WIDE * MOST_TALL;
            while (!queue.isEmpty() && seen.size() <= most) {
                BlockPos at = queue.poll();
                for (Direction d : Direction.values()) {
                    BlockPos next = at.relative(d);
                    // Part of it may lie over there: it stays as it was until that has loaded
                    if (!level.isLoaded(next)) {
                        cutShort = true;
                        checked = now;
                        return;
                    }
                    if (level.getBlockState(next).is(kind) && seen.add(next)) queue.add(next);
                }
            }
            int x0 = Integer.MAX_VALUE, y0 = x0, z0 = x0, x1 = Integer.MIN_VALUE, y1 = x1, z1 = x1;
            for (BlockPos p : seen) {
                x0 = Math.min(x0, p.getX()); y0 = Math.min(y0, p.getY()); z0 = Math.min(z0, p.getZ());
                x1 = Math.max(x1, p.getX()); y1 = Math.max(y1, p.getY()); z1 = Math.max(z1, p.getZ());
            }
            int wide = Math.max(x1 - x0, z1 - z0) + 1, tall = y1 - y0 + 1;
            String wrong = wide > MOST_WIDE || tall > MOST_TALL ? "too_big"
                    : seen.size() != (x1 - x0 + 1) * (z1 - z0 + 1) * tall ? "not_box" : tall < LEAST_TALL ? "too_low" : "";
            BlockPos a = wrong.isEmpty() ? new BlockPos(x0, y0, z0) : null, b = wrong.isEmpty() ? new BlockPos(x1, y1, z1) : null;
            for (BlockPos p : seen) if (level.getBlockEntity(p) instanceof VesselBlockEntity be) be.become(a, b, wrong, now);
        }

        private void become(BlockPos a, BlockPos b, String wrong, int now) {
            checked = now;
            if (java.util.Objects.equals(a, lo) && java.util.Objects.equals(b, hi) && wrong.equals(problem)) return;
            if (isMain() && !(a != null && a.equals(lo) && b.equals(hi))) open();
            lo = a;
            hi = b;
            problem = wrong;
            if (getBlockState().getValue(PART) != part()) level.setBlock(worldPosition, getBlockState().setValue(PART, part()), Block.UPDATE_CLIENTS);
            setChanged();
            sendData();
        }

        /** The networks of Industrial Pipes on one layer's sides, by a pipe of each, and where each leads that is not this vessel. */
        List<List<IndustrialPipes.Outlet>> networks(Part part) {
            if (!formed()) return List.of();
            long stamp = ((long) IndustrialPipes.version() << 32) + version;
            List<List<IndustrialPipes.Outlet>> known = part == Part.BOTTOM ? below : above;
            if (known != null && stamp == searchedAt && level.getGameTime() % 40 != 0) return known;
            if (stamp != searchedAt) below = above = null;
            searchedAt = stamp;
            known = search(part);
            if (part == Part.BOTTOM) below = known;
            else above = known;
            return known;
        }

        private List<List<IndustrialPipes.Outlet>> below, above;
        private long searchedAt = Long.MIN_VALUE;

        private List<List<IndustrialPipes.Outlet>> search(Part part) {
            List<List<IndustrialPipes.Outlet>> all = new ArrayList<>();
            Set<BlockPos> known = new HashSet<>();
            int y = part == Part.BOTTOM ? lo.getY() : hi.getY();
            for (BlockPos at : BlockPos.betweenClosed(lo.getX(), y, lo.getZ(), hi.getX(), y, hi.getZ()))
                for (Direction d : Direction.values()) {
                    if (d == (part == Part.BOTTOM ? Direction.UP : Direction.DOWN)) continue;
                    BlockPos pipe = at.relative(d);
                    if (!level.isLoaded(pipe) || known.contains(pipe)) continue;
                    BlockState state = level.getBlockState(pipe);
                    if (state.getBlock() instanceof IndustrialPipeBlock) {
                        if (!state.getValue(IndustrialPipeBlock.PROPERTY_BY_DIRECTION.get(d.getOpposite()))) continue;
                        known.addAll(IndustrialPipes.network(level, pipe));
                    } else if (!(IndustrialPipeBlock.pipeLike(state) || state.getBlock() instanceof ReactorPortBlock)) continue;
                    all.add(IndustrialPipes.outlets(level, at.immutable(), d).stream().filter(o -> !within(o.pos())).toList());
                }
            return all;
        }

        boolean within(BlockPos p) {
            return formed() && p.getX() >= lo.getX() && p.getX() <= hi.getX() && p.getY() >= lo.getY() && p.getY() <= hi.getY()
                    && p.getZ() >= lo.getZ() && p.getZ() <= hi.getZ();
        }

        static Component line(String key, ChatFormatting colour, Object... args) {
            return Component.literal("    ").append(Component.translatable("criticality." + key, args).withStyle(colour));
        }

        abstract void goggles(List<Component> tooltip);

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            tooltip.add(Component.literal("    ").append(getBlockState().getBlock().getName()));
            if (!formed()) {
                tooltip.add(line("box_vessel." + problem, ChatFormatting.RED));
                return GoggleText.wrap(tooltip);
            }
            tooltip.add(line("box_vessel.size", ChatFormatting.DARK_GRAY, hi.getX() - lo.getX() + 1, hi.getZ() - lo.getZ() + 1, tall()));
            if (main() != null) main().goggles(tooltip);
            return GoggleText.wrap(tooltip);
        }

        @Override
        public Component meteredName() {
            return getBlockState().getBlock().getName();
        }

        @Override
        public java.util.Collection<BlockPos> signalPoints() {
            if (!formed()) return List.of(worldPosition);
            List<BlockPos> all = new ArrayList<>();
            for (BlockPos p : BlockPos.betweenClosed(lo, hi)) all.add(p.immutable());
            return all;
        }

        @Override
        protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.write(tag, registries, clientPacket);
            if (formed()) {
                tag.putLong("Lo", lo.asLong());
                tag.putLong("Hi", hi.asLong());
            }
            tag.putString("Problem", problem);
        }

        @Override
        protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            super.read(tag, registries, clientPacket);
            lo = tag.contains("Lo") ? BlockPos.of(tag.getLong("Lo")) : null;
            hi = tag.contains("Hi") ? BlockPos.of(tag.getLong("Hi")) : null;
            problem = tag.contains("Problem") ? tag.getString("Problem") : "not_box";
        }
    }
}
