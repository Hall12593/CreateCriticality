package dev.hall127.criticality;

import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.element.ElementLink;
import net.createmod.ponder.api.element.WorldSectionElement;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.createmod.ponder.api.scene.Selection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * The Ponder scenes. Their text is also in en_us.json under criticality.ponder.*:
 * after changing a line here, run tools/ponder_lang.py to copy it over.
 */
public final class NuclearPonderScenes {

    private NuclearPonderScenes() {}

    public static void vessel(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("reactor_vessel", "Building a Reactor Vessel");
        scene.scaleSceneView(0.85f);
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos controller = util.grid().at(1, 4, 3), port = util.grid().at(1, 2, 4);
        Selection inside = util.select().fromTo(2, 2, 2, 4, 5, 4);
        Selection walls = util.select().fromTo(1, 1, 1, 5, 6, 5).substract(inside)
                .substract(util.select().position(controller)).substract(util.select().position(port));

        scene.world().showSection(inside, Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(80)
                .text("Fuel and control rods sit inside a closed vessel. Water piped in fills the room around them.")
                .pointAt(util.vector().topOf(3, 5, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(90);

        scene.world().showSection(walls, Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("Build the box from Reactor Casing and Reactor Glass: 3 to 25 blocks wide and 4 to 16 high inside. It can be round too.")
                .pointAt(util.vector().blockSurface(util.grid().at(1, 5, 2), Direction.WEST)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.overlay().showText(70)
                .text("Glass is a window. Like casing, it stops all radiation.")
                .pointAt(util.vector().blockSurface(util.grid().at(3, 4, 1), Direction.NORTH)).placeNearTarget();
        scene.idle(80);

        scene.world().showSection(util.select().position(controller), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(70)
                .text("The Reactor Controller goes in a side wall, facing out.")
                .pointAt(util.vector().blockSurface(controller, Direction.WEST)).placeNearTarget().attachKeyFrame();
        scene.idle(80);
        scene.overlay().showControls(util.vector().blockSurface(controller, Direction.WEST), Pointing.DOWN, 60).rightClick();
        scene.overlay().showText(90)
                .text("Right-click it for the control panel: a map of the core, k, heat, temperatures, water and pressure.")
                .pointAt(util.vector().blockSurface(controller, Direction.WEST)).placeNearTarget();
        scene.idle(100);
        scene.overlay().showText(80)
                .text("A comparator on the controller reads the fuel temperature. 15 means meltdown. A Display Link on any wall block reads the reactor's numbers.")
                .pointAt(util.vector().blockSurface(controller, Direction.WEST)).placeNearTarget();
        scene.idle(90);

        scene.world().showSection(util.select().position(port), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("Reactor Ports take water in and let steam out. Any port does both.")
                .pointAt(util.vector().blockSurface(port, Direction.WEST)).placeNearTarget().attachKeyFrame();
        scene.idle(100);

        // A breach: the vessel stays, and leaks
        BlockPos low = util.grid().at(3, 2, 1), lid = util.grid().at(3, 6, 3);
        scene.world().destroyBlock(low);
        scene.idle(10);
        scene.world().setBlock(low.north(), Criticality.CONTAMINATED_WATER_BLOCK.get().defaultBlockState(), false);
        scene.idle(10);
        scene.overlay().showText(110)
                .text("A broken shell block does not undo the reactor: it leaks. Low in a wall, water pours out, the faster the deeper the hole. A hole in the floor is worst.")
                .colored(PonderPalette.RED).pointAt(util.vector().blockSurface(low, Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.world().destroyBlock(lid);
        scene.idle(10);
        scene.overlay().showText(100)
                .text("Above the water, or in the lid, steam vents instead. Pressure in the vessel pushes both out much faster, and from a core that has run, they are radioactive.")
                .colored(PonderPalette.RED).pointAt(util.vector().topOf(lid)).placeNearTarget();
        scene.idle(110);
        scene.world().restoreBlocks(util.select().position(low).add(util.select().position(lid)));
        scene.world().setBlock(low.north(), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), false);
        scene.idle(10);
        scene.overlay().showText(90)
                .text("Patch the holes with casing to seal it. More than 32 holes and the vessel is wrecked: the water is lost at once.")
                .pointAt(util.vector().blockSurface(low, Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
    }

    public static void core(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("reactor_core", "Laying Out the Core");
        scene.configureBasePlate(0, 0, 9);
        scene.showBasePlate();
        scene.idle(10);
        scene.world().showSection(util.select().layer(1), Direction.DOWN);
        scene.idle(20);

        BlockPos fuel = util.grid().at(4, 1, 3);
        scene.overlay().showText(90)
                .text("Uranium only fissions with water beside it. The water slows the neutrons down so the fuel can catch them.")
                .pointAt(util.vector().topOf(fuel)).placeNearTarget().attachKeyFrame();
        scene.idle(100);

        scene.overlay().showOutline(PonderPalette.GREEN, "fuel", util.select().position(fuel), 100);
        scene.overlay().showOutline(PonderPalette.BLUE, "water", util.select().position(3, 1, 3).add(util.select().position(5, 1, 3)), 100);
        scene.overlay().showOutline(PonderPalette.RED, "rods", util.select().position(4, 1, 2).add(util.select().position(4, 1, 4)), 100);
        scene.overlay().showText(100)
                .text("Fuel runs at full power with water on three sides. In this checkerboard each block has two waters and two control rods.")
                .pointAt(util.vector().topOf(fuel)).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        BlockPos rod = util.grid().at(4, 1, 4);
        scene.overlay().showText(100)
                .text("Boron Control Rods soak up neutrons. Pull one out and water takes its place, so the fuel beside it speeds up.")
                .pointAt(util.vector().topOf(rod)).placeNearTarget().attachKeyFrame();
        scene.idle(30);
        scene.world().setBlock(rod, Blocks.WATER.defaultBlockState(), false);
        scene.idle(60);
        scene.world().setBlock(rod, Criticality.BORON_CONTROL_ROD.get().defaultBlockState(), false);
        scene.idle(20);

        scene.overlay().showText(90)
                .text("Small cores leak too many neutrons. A checkerboard like this one needs at least 7 by 7 blocks to go critical.")
                .pointAt(util.vector().topOf(1, 1, 1)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.overlay().showText(110)
                .text("The panel shows k. Below 1 the reaction dies down, at 1 it holds, above 1 it grows. Past 1.0065 it grows within seconds (sooner with MOX fuel), so raise rods slowly.")
                .pointAt(util.vector().topOf(4, 1, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(90)
                .text("Hotter fuel and boiling water both pull k back down, so a reactor settles once it warms up.")
                .pointAt(util.vector().topOf(4, 1, 4)).placeNearTarget();
        scene.idle(100);
        scene.overlay().showText(120)
                .text("Running fuel also makes xenon, which soaks up neutrons and takes up to 3 percent off k. The panel shows how much.")
                .pointAt(util.vector().topOf(4, 1, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        scene.overlay().showText(140)
                .text("Cut the power and the xenon keeps growing for a few minutes, then takes most of a day to clear. A poisoned core may not restart until it does.")
                .colored(PonderPalette.RED).pointAt(util.vector().topOf(4, 1, 4)).placeNearTarget();
        scene.idle(150);
        scene.overlay().showText(130)
                .text("Pull the rods to climb out of it and the xenon burns off as the power comes back, so k keeps rising after the rods stop. Be ready to push them back in.")
                .colored(PonderPalette.RED).pointAt(util.vector().topOf(4, 1, 4)).placeNearTarget();
        scene.idle(140);
    }

    public static void rods(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("control_rods", "Moving Control Rods");
        scene.scaleSceneView(0.55f);
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos drive = util.grid().at(3, 9, 1), lever = util.grid().at(0, 1, 1);
        Selection rods = util.select().fromTo(3, 2, 1, 3, 5, 1);
        Selection kinetics = util.select().fromTo(3, 9, 1, 3, 11, 1);
        scene.world().showSection(util.select().fromTo(1, 1, 1, 5, 9, 3).substract(rods).substract(util.select().position(drive)), Direction.DOWN);
        ElementLink<WorldSectionElement> rodLink = scene.world().showIndependentSection(rods, Direction.DOWN);
        scene.idle(15);
        scene.world().showSection(util.select().position(drive), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("The Control Rod Drive moves Boron Control Rods. Build it into the lid of the vessel, right above a rod column.")
                .pointAt(util.vector().topOf(drive)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.overlay().showOutline(PonderPalette.GREEN, "rods", rods, 80);
        scene.overlay().showText(80)
                .text("Stick the rods together with Super Glue, hanging below the drive.")
                .pointAt(util.vector().blockSurface(util.grid().at(3, 4, 1), Direction.NORTH)).placeNearTarget();
        scene.idle(90);

        scene.world().showSection(util.select().fromTo(3, 10, 1, 3, 11, 1), Direction.DOWN);
        scene.idle(10);
        scene.world().setKineticSpeed(kinetics, 32);
        scene.overlay().showText(80)
                .text("Give the drive rotation from above. Faster rotation moves the rods faster.")
                .pointAt(util.vector().topOf(3, 10, 1)).placeNearTarget().attachKeyFrame();
        scene.idle(90);
        scene.overlay().showControls(util.vector().blockSurface(drive, Direction.NORTH), Pointing.DOWN, 60).rightClick();
        scene.overlay().showText(90)
                .text("Right-click the drive with an empty hand to choose its Raise, Lower and Hold frequencies.")
                .pointAt(util.vector().blockSurface(drive, Direction.NORTH)).placeNearTarget();
        scene.idle(100);

        scene.world().showSection(util.select().position(lever), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showText(110)
                .text("A Rod Lever sends those signals. Set the same frequencies on it with a wrench, then right-click to step up, or sneak and right-click to step down.")
                .pointAt(util.vector().topOf(lever)).placeNearTarget().attachKeyFrame();
        scene.idle(120);

        scene.world().modifyBlock(lever, s -> s.setValue(RodLeverBlock.POSITION, 0), false);
        scene.world().moveSection(rodLink, new Vec3(0, 3, 0), 60);
        scene.overlay().showText(70)
                .text("Raise pulls the rods up...")
                .pointAt(util.vector().topOf(lever)).placeNearTarget();
        scene.idle(70);
        scene.world().modifyBlock(lever, s -> s.setValue(RodLeverBlock.POSITION, 1), false);
        scene.overlay().showText(70)
                .text("...and the middle position holds them where they are.")
                .pointAt(util.vector().topOf(lever)).placeNearTarget();
        scene.idle(80);

        scene.world().destroyBlock(lever);
        scene.idle(5);
        scene.world().moveSection(rodLink, new Vec3(0, -3, 0), 10);
        scene.overlay().showText(110)
                .text("Without a Hold signal, or without redstone at all, the rods drop back in by themselves. That is the SCRAM.")
                .colored(PonderPalette.RED).pointAt(util.vector().blockSurface(util.grid().at(3, 3, 1), Direction.NORTH))
                .placeNearTarget().attachKeyFrame();
        scene.idle(120);
    }

    public static void steam(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("steam_cycle", "The Steam Cycle");
        scene.scaleSceneView(0.8f);
        scene.configureBasePlate(0, 0, 11);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos port = util.grid().at(1, 2, 2), turbine = util.grid().at(5, 1, 2), condenser = util.grid().at(8, 1, 2);
        Vec3 portFace = util.vector().blockSurface(port, Direction.EAST);
        scene.world().showSection(util.select().fromTo(1, 1, 1, 1, 3, 3), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(80)
                .text("Steam leaves the reactor through any Reactor Port. Pull it out with pipes and a Mechanical Pump.")
                .pointAt(portFace).placeNearTarget().attachKeyFrame();
        scene.idle(90);

        scene.world().showSection(util.select().fromTo(5, 1, 1, 5, 1, 2), Direction.DOWN);
        scene.idle(10);
        Vec3 turbineBack = util.vector().blockSurface(turbine, Direction.SOUTH);
        scene.overlay().showBigLine(PonderPalette.WHITE, portFace, turbineBack, 100);
        scene.world().setKineticSpeed(util.select().fromTo(5, 1, 1, 5, 1, 2), 16);
        scene.overlay().showText(100)
                .text("Feed it into the back of a Steam Turbine. The turbine spins at 16 RPM; the more steam flows through, the more stress it carries, up to 10,000 SU.")
                .pointAt(turbineBack).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        scene.world().showSection(util.select().position(condenser), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showBigLine(PonderPalette.WHITE, util.vector().blockSurface(turbine, Direction.EAST),
                util.vector().blockSurface(condenser, Direction.WEST), 100);
        scene.overlay().showText(100)
                .text("Spent exhaust steam leaves the turbine's other faces. No turbine can use it again, so send it to a Condenser, through a Condenser Port.")
                .pointAt(util.vector().topOf(condenser)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(100)
                .text("The condenser turns 10 mB of steam into 1 mB of water. On its own it is slow: give it fans or cooling water, as the Condenser scene shows.")
                .pointAt(util.vector().topOf(condenser)).placeNearTarget();
        scene.idle(110);

        scene.overlay().showBigLine(PonderPalette.BLUE, util.vector().topOf(condenser), util.vector().topOf(1, 3, 2), 100);
        scene.overlay().showText(90)
                .text("The condensed water comes out of a green Condenser Port as Contaminated Water. Pump it back into a Reactor Port to close the loop. Above half pressure only an Industrial Pump is strong enough.")
                .pointAt(util.vector().topOf(1, 3, 2)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.overlay().showText(110)
                .text("Let out less steam than the reactor makes and the pressure climbs. The boiling point climbs with it, up to 285°C, and at 125 percent the vessel bursts.")
                .colored(PonderPalette.RED).pointAt(portFace).placeNearTarget();
        scene.idle(120);
    }

    public static void radiation(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("radiation", "Radiation and Protection");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos ore = util.grid().at(3, 1, 2);
        scene.world().showSection(util.select().position(ore), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showText(90)
                .text("Uranium ore, fuel and corium give off radiation that hurts nearby players.")
                .pointAt(util.vector().topOf(ore)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.world().showSection(util.select().fromTo(5, 1, 1, 5, 2, 3), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showText(90)
                .text("Beta stops at the first block, gamma goes through walls and is stopped best by lead. Reactor Casing and Reactor Glass stop everything.")
                .pointAt(util.vector().topOf(5, 2, 2)).placeNearTarget();
        scene.idle(100);

        Vec3 above = util.vector().topOf(ore).add(0, 0.5, 0);
        scene.overlay().showControls(above, Pointing.DOWN, 90).withItem(new ItemStack(Criticality.GEIGER_COUNTER.get()));
        scene.overlay().showText(90)
                .text("Hold a Geiger Counter: its needle and its clicking rise with the beta and gamma around you.")
                .pointAt(above).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.overlay().showControls(above, Pointing.DOWN, 90).withItem(new ItemStack(Criticality.DOSIMETER.get())).rightClick();
        scene.overlay().showText(100)
                .text("A Dosimeter adds up the dose you take while you carry it. Right-click to read it, or sneak and right-click to reset it.")
                .pointAt(above).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showControls(above, Pointing.DOWN, 90).withItem(new ItemStack(Criticality.HAZMAT_CHESTPLATE.get()));
        scene.overlay().showText(100)
                .text("A Hazmat Suit stops beta, and its helmet filters dust and fumes. It stops only some gamma, so keep your distance or build a shield. Repair it with dried kelp.")
                .pointAt(above).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(110)
                .text("A core making power also gives off neutrons. Its sealed vessel stops them, but a hole lets them out. Water and concrete stop them, lead hardly does.")
                .colored(PonderPalette.RED).pointAt(above).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(110)
                .text("Radioactive powders, leaking steam and molten corium get into your lungs. What is inside you fades slowly.")
                .pointAt(above).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showControls(above, Pointing.DOWN, 90).withItem(new ItemStack(Criticality.IODIDE_TABLETS.get()));
        scene.overlay().showText(100)
                .text("A Potassium Iodide Tablet, best taken before, keeps radioactive iodine out for a Minecraft day.")
                .pointAt(above).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showControls(above, Pointing.DOWN, 90).withItem(new ItemStack(Criticality.PRUSSIAN_BLUE.get()));
        scene.overlay().showText(90)
                .text("Prussian Blue clears caesium. Milk does nothing.")
                .pointAt(above).placeNearTarget();
        scene.idle(100);
        scene.overlay().showText(80)
                .text("Too large a dose brings radiation sickness.")
                .colored(PonderPalette.RED).pointAt(above).placeNearTarget();
        scene.idle(90);
    }

    // ── Leaving a controlled area: on the radiation scene's plate, a shower at x = 4 and a monitor at x = 2 ──

    private static BlockState booth(BlockState state, boolean upper) {
        return state.setValue(Decontamination.BoothBlock.FACING, Direction.NORTH).setValue(Decontamination.BoothBlock.HALF,
                upper ? net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER : net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER);
    }

    private static void verdict(CreateSceneBuilder scene, BlockPos foot, Decontamination.Verdict verdict, boolean boots) {
        BlockState state = Criticality.CONTAMINATION_MONITOR.get().defaultBlockState().setValue(Decontamination.MonitorBlock.VERDICT, verdict);
        scene.world().setBlock(foot, booth(state, false).setValue(Decontamination.MonitorBlock.LOW, boots), false);
        scene.world().setBlock(foot.above(), booth(state, true), false);
    }

    public static void decontamination(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("decontamination", "Contamination and Decontamination");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos dirty = util.grid().at(3, 0, 2), shower = util.grid().at(4, 1, 2), monitor = util.grid().at(2, 1, 2);
        scene.overlay().showText(110)
                .text("Fuel left in the open, leaks, corium and explosions leave radioactive dust on the ground. It stays for weeks and slowly kills plants.")
                .pointAt(util.vector().topOf(dirty)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(110)
                .text("Walk over it and it sticks to your boots and legs. Leaking steam and powders dirty the rest of you. A little of it gets into your lungs all the time.")
                .pointAt(util.vector().topOf(dirty)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(110)
                .text("Armour catches the dust in place of your skin and keeps it when you take it off. Wash it before you do. Dirty boots leave faint traces where you walk.")
                .pointAt(util.vector().topOf(dirty)).placeNearTarget();
        scene.idle(120);

        BlockState wash = Criticality.DECONTAMINATION_SHOWER.get().defaultBlockState();
        scene.world().setBlock(shower, booth(wash, false), false);
        scene.world().setBlock(shower.above(), booth(wash, true), false);
        scene.world().showSection(util.select().fromTo(shower, shower.above()), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(110)
                .text("A Decontamination Shower washes you while you stand in it. Pipe water in. Lakes and rivers wash you too, and rain a little.")
                .pointAt(util.vector().blockSurface(shower, Direction.WEST)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showControls(util.vector().topOf(shower.above()), Pointing.DOWN, 100).withItem(new ItemStack(Criticality.LIGHT_WATER_BUCKET.get()));
        scene.overlay().showText(110)
                .text("The used water is lightly contaminated. Pump it out, or the shower stops. Mix it with charcoal to clean it, or feed it to the reactor.")
                .pointAt(util.vector().blockSurface(shower, Direction.WEST)).placeNearTarget().attachKeyFrame();
        scene.idle(120);

        verdict(scene, monitor, Decontamination.Verdict.IDLE, false);
        scene.world().showSection(util.select().fromTo(monitor, monitor.above()), Direction.DOWN);
        scene.idle(15);
        verdict(scene, monitor, Decontamination.Verdict.COUNTING, false);
        scene.overlay().showText(90)
                .text("Then stand still in a Contamination Monitor for five seconds. If you move, it starts again.")
                .pointAt(util.vector().blockSurface(monitor, Direction.WEST)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        verdict(scene, monitor, Decontamination.Verdict.DIRTY, true);
        scene.overlay().showText(100)
                .text("Red lamps show where the dust is: head, body, legs or boots. It also tells you what is inside your body.")
                .colored(PonderPalette.RED).pointAt(util.vector().blockSurface(monitor, Direction.WEST)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        verdict(scene, monitor, Decontamination.Verdict.CLEAN, false);
        scene.overlay().showText(110)
                .text("Clean: it gives a redstone signal, to open a door. A comparator gives one for a contaminated player instead.")
                .colored(PonderPalette.GREEN).pointAt(util.vector().blockSurface(monitor, Direction.WEST)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(110)
                .text("On a Custom Annunciator, link the monitor by Signal Cable and let a window light when the dirtiest spot is above 0.5.")
                .pointAt(util.vector().blockSurface(monitor, Direction.WEST)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
    }

    // ── Spent fuel pool: 7x5, racks at x = 2..4, z = 2, under three blocks of water ──

    public static void spentFuel(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("spent_fuel", "Burnup and the Spent Fuel Pool");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos middle = util.grid().at(3, 1, 2);
        Vec3 over = util.vector().topOf(3, 3, 2);
        scene.overlay().showControls(over, Pointing.DOWN, 90).withItem(new ItemStack(Criticality.URANIUM_FUEL_ROD_ITEM.get()));
        scene.overlay().showText(100)
                .text("Fuel rods burn up as their reactor makes power: the more power, the faster. Nothing burns while it is shut down.")
                .pointAt(over).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showControls(over, Pointing.DOWN, 90).withItem(new ItemStack(Criticality.SPENT_FUEL_ROD.get()));
        scene.overlay().showText(110)
                .text("Past their rated life, one Minecraft year at full power by default, they are spent: the reactor slowly coasts down until it is refuelled.")
                .pointAt(over).placeNearTarget();
        scene.idle(120);

        scene.world().showSection(util.select().fromTo(0, 1, 0, 6, 3, 4), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(100)
                .text("Spent fuel leaves the core hot with decay heat and far more radioactive than fresh fuel. In open air it heats until it melts.")
                .colored(PonderPalette.RED).pointAt(util.vector().topOf(middle)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(100)
                .text("A Spent Fuel Rack holds nine rods on the floor of a pool, under three blocks of water counting its own.")
                .pointAt(util.vector().centerOf(middle)).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        scene.overlay().showControls(util.vector().topOf(middle), Pointing.DOWN, 70).withItem(new ItemStack(Criticality.SPENT_FUEL_ROD.get())).rightClick();
        for (int x = 2; x <= 4; x++) {
            int n = x == 3 ? 9 : 5;
            scene.world().modifyBlockEntity(util.grid().at(x, 1, 2), SpentFuelRack.RackBlockEntity.class, be -> {
                for (int i = 0; i < n; i++) be.inventory.setStackInSlot(i, new ItemStack(Criticality.SPENT_FUEL_ROD.get()));
            });
            scene.idle(8);
        }
        scene.overlay().showText(90)
                .text("Right-click with a rod to put it in, or bring the rods in with funnels and chutes.")
                .pointAt(util.vector().topOf(middle)).placeNearTarget();
        scene.idle(100);
        scene.overlay().showText(110)
                .text("The water shields the rods and carries their heat away. Once cool, about an hour of play later, a spent rod becomes Cooled Spent Fuel.")
                .colored(PonderPalette.BLUE).pointAt(util.vector().centerOf(middle)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showControls(util.vector().blockSurface(util.grid().at(4, 1, 2), Direction.EAST), Pointing.RIGHT, 80)
                .withItem(new ItemStack(Criticality.COOLED_SPENT_FUEL.get()));
        scene.overlay().showText(90)
                .text("Cooled Spent Fuel is all a funnel can take out of a rack: the rest stays in to cool.")
                .pointAt(util.vector().centerOf(4, 1, 2)).placeNearTarget();
        scene.idle(100);

        // The pool drains
        scene.world().setBlocks(util.select().fromTo(1, 1, 1, 5, 3, 3), Blocks.AIR.defaultBlockState(), false);
        for (int x = 2; x <= 4; x++)
            scene.world().setBlock(util.grid().at(x, 1, 2), Criticality.SPENT_FUEL_RACK.get().defaultBlockState(), false);
        for (int x = 2; x <= 4; x++) {
            int n = x == 3 ? 9 : 5;
            scene.world().modifyBlockEntity(util.grid().at(x, 1, 2), SpentFuelRack.RackBlockEntity.class, be -> {
                for (int i = 0; i < n; i++) be.inventory.setStackInSlot(i, new ItemStack(Criticality.SPENT_FUEL_ROD.get()));
            });
        }
        scene.idle(10);
        scene.overlay().showText(110)
                .text("If the pool runs dry the racks heat up and give off radiation. Full of fresh spent fuel, they melt down into corium.")
                .colored(PonderPalette.RED).pointAt(util.vector().topOf(middle)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
    }

    // ── Refuelling: 7x7 vessel, fuel at (2|4, 2..4, 2|4), hatch at (3, 6, 3), machine on it ──

    public static void refuelling(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("refuelling", "Refuelling a Reactor");
        scene.configureBasePlate(0, 0, 7);
        scene.scaleSceneView(0.7f);
        scene.showBasePlate();
        scene.idle(10);
        scene.world().showSection(util.select().fromTo(0, 1, 0, 6, 6, 6).substract(util.select().position(3, 6, 3)), Direction.DOWN);
        scene.idle(15);

        BlockPos hatch = util.grid().at(3, 6, 3), machine = util.grid().at(3, 7, 3);
        scene.world().showSection(util.select().position(hatch), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showText(90)
                .text("A Refuelling Hatch goes in the lid like casing, over any column.")
                .pointAt(util.vector().topOf(hatch)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.world().showSection(util.select().position(machine), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showText(100)
                .text("The Fuel Handling Machine stands on it and runs on rotation. Its grapple reaches every column under the lid.")
                .pointAt(util.vector().topOf(machine)).placeNearTarget();
        scene.idle(110);
        scene.overlay().showText(120)
                .text("It works only in Shutdown, with every control rod in, the fuel under 100°C, no pressure and at least a block of water over the fuel, which shields the work.")
                .colored(PonderPalette.RED).pointAt(util.vector().centerOf(machine)).placeNearTarget().attachKeyFrame();
        scene.idle(130);

        scene.overlay().showControls(util.vector().blockSurface(machine, Direction.NORTH), Pointing.DOWN, 90).rightClick()
                .withItem(new ItemStack(com.simibubi.create.AllItems.WRENCH.get()));
        scene.overlay().showText(100)
                .text("Pick its mode on its side: replace spent columns, replace the most burnt third, unload, or load.")
                .pointAt(util.vector().blockSurface(machine, Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        // A spent column comes out from the top down and fresh rods go in from the bottom up
        BlockState hatchOpen = Criticality.REFUELLING_HATCH.get().defaultBlockState().setValue(FuelHandling.HatchBlock.OPEN, true);
        scene.world().setBlock(hatch, hatchOpen, false);
        scene.overlay().showText(110)
                .text("Each outage it opens the hatch and works column by column, as real fuel assemblies are handled.")
                .pointAt(util.vector().topOf(hatch)).placeNearTarget().attachKeyFrame();
        BlockState spent = Criticality.URANIUM_FUEL_ROD.get().defaultBlockState().setValue(UraniumFuelRod.SPENT, true);
        scene.world().setBlocks(util.select().fromTo(2, 2, 2, 2, 4, 2), spent, false);
        scene.idle(30);
        for (int y = 4; y >= 2; y--) {
            scene.world().setBlock(util.grid().at(2, y, 2), Blocks.AIR.defaultBlockState(), true);
            scene.idle(15);
        }
        scene.overlay().showControls(util.vector().topOf(machine), Pointing.DOWN, 60).withItem(new ItemStack(Criticality.SPENT_FUEL_ROD.get()));
        scene.idle(30);
        for (int y = 2; y <= 4; y++) {
            scene.world().setBlock(util.grid().at(2, y, 2), Criticality.URANIUM_FUEL_ROD.get().defaultBlockState(), true);
            scene.idle(15);
        }
        scene.overlay().showText(110)
                .text("Spent rods come out of the machine, for funnels, chutes and belts to take to the Spent Fuel Rack. Feed it fresh rods the same way.")
                .pointAt(util.vector().topOf(machine)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.world().setBlock(hatch, Criticality.REFUELLING_HATCH.get().defaultBlockState(), false);
        scene.overlay().showText(110)
                .text("To load a new core, click columns on the controller's map to mark them, and set the machine to load. Each gets as many rods as the control rods are long; scroll over a column to change it. It stops if the core comes too near critical.")
                .pointAt(util.vector().topOf(3, 4, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
    }

    // ── Fuel Transfer Tube: ports at (1, 1, 2) and (7, 1, 2), tube between along x ──

    public static void transferTube(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("transfer_tube", "Moving Fuel Safely");
        scene.configureBasePlate(0, 0, 9);
        scene.showBasePlate();
        scene.idle(10);
        BlockPos from = util.grid().at(1, 1, 2), to = util.grid().at(7, 1, 2);
        scene.overlay().showText(100)
                .text("Spent rods are fiercely radioactive. On belts, in chutes, on depots, in chests or in a Mechanical Arm's hand, they radiate in full.")
                .colored(PonderPalette.RED).pointAt(util.vector().topOf(4, 0, 2)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.world().showSection(util.select().fromTo(2, 1, 2, 6, 1, 2), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showText(90)
                .text("A Fuel Transfer Tube is sealed: lay it in a straight line, any direction, up to 64 blocks.")
                .pointAt(util.vector().topOf(4, 1, 2)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.world().showSection(util.select().position(from), Direction.DOWN);
        scene.world().showSection(util.select().position(to), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showText(90)
                .text("A Fuel Transfer Port goes on each end, its mouth facing the tube.")
                .pointAt(util.vector().topOf(from)).placeNearTarget();
        scene.idle(100);
        scene.overlay().showControls(util.vector().topOf(from), Pointing.DOWN, 60)
                .withItem(new ItemStack(Criticality.SPENT_FUEL_ROD.get()));
        scene.overlay().showText(110)
                .text("Rods put into one port, by hand, funnel or Mechanical Arm, ride to the other one at a time and wait there to be taken out.")
                .pointAt(util.vector().topOf(from)).placeNearTarget().attachKeyFrame();
        scene.idle(70);
        scene.overlay().showControls(util.vector().topOf(to), Pointing.DOWN, 60)
                .withItem(new ItemStack(Criticality.SPENT_FUEL_ROD.get()));
        scene.idle(60);
        scene.overlay().showText(110)
                .text("Only a twentieth of their radiation gets through the tube, and a tenth through the ports. Break the tube with rods inside, and they fall out.")
                .colored(PonderPalette.GREEN).pointAt(util.vector().centerOf(4, 1, 2)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
    }

    // ── Pool crane: pool walls x 1..8, z 1..5, racks at (3|5|7, 1, 3), rails at y 4 on z 1 and 5, crane (1, 4, 1) ──

    public static void poolCrane(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("pool_crane", "The Spent Fuel Pool Crane");
        scene.configureBasePlate(0, 0, 9);
        scene.scaleSceneView(0.8f);
        scene.showBasePlate();
        scene.idle(10);
        scene.world().showSection(util.select().fromTo(1, 1, 1, 8, 3, 5), Direction.UP);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("A big pool holds many Spent Fuel Racks. Under water, fresh spent rods glow blue, dimming as they cool.")
                .pointAt(util.vector().topOf(5, 1, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.world().showSection(util.select().fromTo(2, 4, 1, 8, 4, 1), Direction.DOWN);
        scene.world().showSection(util.select().fromTo(2, 4, 5, 8, 4, 5), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showText(90)
                .text("Lay two straight lines of Crane Rail along opposite sides of the pool.")
                .pointAt(util.vector().topOf(5, 4, 5)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        BlockPos crane = util.grid().at(1, 4, 1);
        scene.world().showSection(util.select().position(crane), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showText(100)
                .text("The crane goes at the start of one rail and runs on rotation. Its bridge rides the rails and its grapple reaches every rack below, however deep.")
                .pointAt(util.vector().topOf(crane)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showControls(util.vector().topOf(crane), Pointing.DOWN, 60)
                .withItem(new ItemStack(Criticality.SPENT_FUEL_ROD.get()));
        scene.overlay().showText(110)
                .text("Spent rods given to it, or arriving at a Fuel Transfer Port beside it, go into the racks, the hottest spread apart. They stay under water all the way.")
                .pointAt(util.vector().topOf(crane)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showControls(util.vector().topOf(crane), Pointing.DOWN, 60)
                .withItem(new ItemStack(Criticality.COOLED_SPENT_FUEL.get()));
        scene.overlay().showText(100)
                .text("Rods that have cooled come back out to the crane, for funnels and Mechanical Arms to take on.")
                .pointAt(util.vector().topOf(crane)).placeNearTarget();
        scene.idle(110);
    }

    // ── Dry cask: front cask (2, 1, 1), two behind at (1|3, 1, 3), lead wall x 4 ──

    public static void dryCask(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("dry_cask", "Dry Cask Storage");
        scene.configureBasePlate(0, 0, 5);
        scene.showBasePlate();
        scene.idle(10);
        BlockPos cask = util.grid().at(2, 1, 1);
        scene.world().showSection(util.select().position(cask), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("Once fuel has cooled in the pool it can leave the water. A Dry Cask holds 64 Cooled Spent Fuel or Vitrified Waste, sealed in steel, concrete and lead.")
                .pointAt(util.vector().topOf(cask)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.overlay().showControls(util.vector().topOf(cask), Pointing.DOWN, 60)
                .withItem(new ItemStack(Criticality.COOLED_SPENT_FUEL.get()));
        scene.overlay().showText(90)
                .text("Fill it by hand, funnel or Mechanical Arm, straight from the pool crane. Hot rods are refused: they must cool under water first.")
                .pointAt(util.vector().topOf(cask)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.world().showSection(util.select().fromTo(1, 1, 3, 3, 1, 3), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showText(100)
                .text("Air cools it, and only a trace of radiation gets out. Broken, it keeps its fuel, so full casks can be carried to a storage yard. They are very heavy.")
                .pointAt(util.vector().topOf(1, 1, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.world().showSection(util.select().fromTo(4, 1, 1, 4, 2, 3), Direction.WEST);
        scene.idle(10);
        scene.overlay().showText(100)
                .text("Lead is the best shield to build with: a block of lead cuts radiation to a sixteenth, where stone only halves it.")
                .pointAt(util.vector().blockSurface(util.grid().at(4, 2, 2), Direction.WEST)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
    }

    public static void reprocessing(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("reprocessing", "Reprocessing Spent Fuel");
        scene.configureBasePlate(0, 0, 9);
        scene.showBasePlate();
        scene.idle(10);
        BlockPos saw = util.grid().at(1, 1, 2);
        scene.world().showSection(util.select().position(saw), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("Spent fuel need not be stored for ever. Reprocessing takes its uranium and plutonium back out, and nearly all of it comes back as new fuel.")
                .pointAt(util.vector().topOf(saw)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.world().setKineticSpeed(util.select().position(saw), 64);
        scene.overlay().showControls(util.vector().topOf(saw), Pointing.DOWN, 60)
                .withItem(new ItemStack(Criticality.COOLED_SPENT_FUEL.get()));
        scene.overlay().showText(90)
                .text("First a Mechanical Saw chops Cooled Spent Fuel into 4 Spent Fuel Pellets. The cladding is left behind as iron nuggets.")
                .pointAt(util.vector().topOf(saw)).placeNearTarget().attachKeyFrame();
        scene.idle(100);

        BlockPos dissolver = util.grid().at(3, 2, 2);
        scene.world().showSection(util.select().fromTo(3, 1, 2, 3, 4, 2).add(util.select().position(2, 4, 2)), Direction.DOWN);
        scene.idle(10);
        scene.world().setKineticSpeed(util.select().position(3, 4, 2), 64);
        scene.world().setKineticSpeed(util.select().position(2, 4, 2), -64);
        scene.overlay().showControls(util.vector().topOf(dissolver), Pointing.DOWN, 60)
                .withItem(new ItemStack(Criticality.NITRIC_ACID_BUCKET.get()));
        scene.overlay().showText(100)
                .text("Over a heated burner a Mechanical Mixer makes Nitric Acid from water and gunpowder, then dissolves each pellet in 250 mB of it.")
                .pointAt(util.vector().blockSurface(dissolver, Direction.WEST)).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        BlockPos separator = util.grid().at(5, 2, 2);
        scene.world().showSection(util.select().fromTo(5, 1, 2, 5, 4, 2).add(util.select().position(4, 4, 2)), Direction.DOWN);
        scene.idle(10);
        scene.world().setKineticSpeed(util.select().position(5, 4, 2), 64);
        scene.world().setKineticSpeed(util.select().position(4, 4, 2), -64);
        scene.overlay().showControls(util.vector().topOf(separator), Pointing.DOWN, 60)
                .withItem(new ItemStack(Criticality.PLUTONIUM_DIOXIDE.get()));
        scene.overlay().showText(110)
                .text("A second mixer splits the Dissolved Fuel: each 500 mB gives 4 Reprocessed Uranium, 1 to 2 Plutonium Dioxide and 1 High-Level Waste.")
                .pointAt(util.vector().blockSurface(separator, Direction.WEST)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(90)
                .colored(PonderPalette.RED)
                .text("Dissolved Fuel is as radioactive as the rods it came from, in tanks and pipes as well as spilled.")
                .pointAt(util.vector().topOf(separator)).placeNearTarget();
        scene.idle(100);

        BlockPos mox = util.grid().at(7, 2, 2);
        scene.world().showSection(util.select().fromTo(7, 1, 2, 7, 4, 2).add(util.select().position(6, 4, 2)), Direction.DOWN);
        scene.idle(10);
        scene.world().setKineticSpeed(util.select().position(7, 4, 2), 64);
        scene.world().setKineticSpeed(util.select().position(6, 4, 2), -64);
        scene.overlay().showControls(util.vector().topOf(mox), Pointing.DOWN, 60)
                .withItem(new ItemStack(Criticality.MOX_FUEL.get()));
        scene.overlay().showText(110)
                .text("Over a superheated burner, 3 Plutonium Dioxide carried in 6 Reprocessed or Depleted Uranium make MOX Fuel, for MOX Fuel Rods. MOX answers faster than uranium and makes rods worth less: mind k.")
                .pointAt(util.vector().blockSurface(mox, Direction.WEST)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(90)
                .text("Reprocessed uranium left over is like yellowcake: mixed with Fluorite it becomes a gas that Gas Centrifuges enrich again.")
                .pointAt(util.vector().topOf(mox)).placeNearTarget();
        scene.idle(100);

        BlockPos cask = util.grid().at(7, 1, 4);
        scene.world().showSection(util.select().position(cask), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showControls(util.vector().topOf(cask), Pointing.DOWN, 60)
                .withItem(new ItemStack(Criticality.VITRIFIED_WASTE.get()));
        scene.overlay().showText(110)
                .text("The High-Level Waste does not go away. Melted into glass with sand and boron carbide over a superheated burner, it goes into a Dry Cask for good.")
                .pointAt(util.vector().topOf(cask)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
    }

    public static void enrichment(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("gas_centrifuge", "Enriching Uranium");
        scene.configureBasePlate(0, 0, 9);
        scene.scaleSceneView(0.85f);
        scene.world().showSection(util.select().layer(0), Direction.UP);
        scene.idle(10);

        BlockPos basin = util.grid().at(7, 2, 2), first = util.grid().at(5, 2, 2), third = util.grid().at(3, 2, 2), tank = util.grid().at(0, 2, 2);
        scene.world().showSection(util.select().fromTo(7, 1, 2, 7, 4, 2).add(util.select().position(8, 4, 2)), Direction.DOWN);
        scene.world().setKineticSpeed(util.select().position(7, 4, 2), 64);
        scene.world().setKineticSpeed(util.select().position(8, 4, 2), -64);
        scene.idle(10);
        scene.overlay().showControls(util.vector().topOf(basin), Pointing.DOWN, 60)
                .withItem(new ItemStack(Enrichment.FLUORITE.get()));
        scene.overlay().showText(120)
                .text("Only a gas can be enriched. Over a heated burner, 4 Yellowcake and 1 Fluorite become 400 mB of Uranium Hexafluoride. Fluorite comes from crushing Limestone, Calcite or Granite.")
                .pointAt(util.vector().blockSurface(basin, Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(130);

        // Meshed cogwheels turn against each other, so every second one goes the other way
        for (int x = 1; x <= 5; x++) scene.world().setKineticSpeed(util.select().fromTo(x, 1, 2, x, 2, 2), x % 2 == 0 ? -128 : 128);
        scene.world().setKineticSpeed(util.select().position(6, 2, 2), 64);
        scene.world().setKineticSpeed(util.select().position(6, 2, 3), -64);
        scene.world().showSection(util.select().fromTo(6, 2, 2, 6, 2, 3).add(util.select().fromTo(5, 1, 2, 5, 2, 2)), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(120)
                .text("A Gas Centrifuge takes it in at the back, enriches it one step and passes it on at the front. It turns from below or above, at 128 RPM or more. Faster means more gas.")
                .pointAt(util.vector().blockSurface(first, Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(130);

        for (int x = 4; x >= 1; x--) {
            scene.world().showSection(util.select().fromTo(x, 1, 2, x, 2, 2), Direction.DOWN);
            scene.idle(5);
        }
        scene.idle(10);
        scene.overlay().showText(100)
                .text("One step is little, so put several in a row, each feeding the next. Cogwheels side by side under them turn the whole row.")
                .pointAt(util.vector().blockSurface(third, Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        scene.overlay().showOutline(PonderPalette.GREEN, third, util.select().fromTo(3, 2, 2, 5, 2, 2), 110);
        scene.overlay().showText(110)
                .text("The number of centrifuges sets the grade: 3 in a row give gas for 3 percent fuel, 5 for 4 percent and 7 for 5 percent. Goggles show how far the gas is.")
                .pointAt(util.vector().topOf(third)).placeNearTarget().attachKeyFrame();
        scene.idle(120);

        scene.overlay().showControls(util.vector().topOf(first), Pointing.DOWN, 60)
                .withItem(new ItemStack(Criticality.DEPLETED_URANIUM.get()));
        scene.overlay().showText(100)
                .text("Depleted Uranium stays behind in each. Take it out by hand or with a funnel: a centrifuge that holds 64 stops.")
                .pointAt(util.vector().blockSurface(first, Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        scene.world().showSection(util.select().fromTo(0, 1, 2, 0, 2, 2), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showControls(util.vector().topOf(tank), Pointing.DOWN, 60)
                .withItem(new ItemStack(Enrichment.ENRICHED_URANIUM_4.get()));
        scene.overlay().showText(100)
                .text("A Mechanical Press over a Basin turns 1000 mB of the finished gas into Enriched Uranium of its grade, for a Uranium Fuel Rod.")
                .pointAt(util.vector().blockSurface(tank, Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(100)
                .colored(PonderPalette.RED)
                .text("Rods of 4 or 5 percent last longer, but react more strongly. A reactor needs more control rods to shut them down.")
                .pointAt(util.vector().topOf(tank)).placeNearTarget();
        scene.idle(110);
    }

    // ── Big turbine: 7x7x16 along x, bearing at x = 1, rings in slices x = 2..15 ──

    /** Rotor rings of the expert layout, one per odd slice, as in tools/ponder_schematics.py. */
    private static final int[] EXPERT_RINGS = {5, 7, 9, 11, 14, 18, 24};

    /** (dy, dz) around the shaft in the order blades go in, matching ring_cells in the schematic script. */
    private static java.util.List<int[]> ringCells(boolean rotor) {
        java.util.List<int[]> out = new java.util.ArrayList<>(), queue = new java.util.ArrayList<>();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        seen.add(0L);
        for (int i = -2; i <= 2; i++)
            for (int j = -2; j <= 2; j++)
                if (rotor ? Math.abs(i) + Math.abs(j) == 1 : Math.max(Math.abs(i), Math.abs(j)) == 2) {
                    queue.add(new int[]{i, j});
                    seen.add(i * 16L + j);
                }
        while (!queue.isEmpty()) {
            int[] c = queue.remove(0);
            out.add(c);
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int a = c[0] + d[0], b = c[1] + d[1];
                if (Math.max(Math.abs(a), Math.abs(b)) <= 2 && seen.add(a * 16L + b)) queue.add(new int[]{a, b});
            }
        }
        return out;
    }

    private static Selection slice(SceneBuildingUtil util, int x) {
        return util.select().fromTo(x, 2, 6, x, 6, 10).substract(util.select().position(x, 4, 8));
    }

    private static Selection rotorSlices(SceneBuildingUtil util) {
        Selection all = slice(util, 3);
        for (int x = 5; x <= 15; x += 2) all = all.add(slice(util, x));
        return all;
    }

    private static Selection statorSlices(SceneBuildingUtil util) {
        Selection all = slice(util, 2);
        for (int x = 4; x <= 14; x += 2) all = all.add(slice(util, x));
        return all;
    }

    /** Degrees the rotor turns in 30 ticks at {@code rpm}, so it keeps pace with the shaft outside. */
    private static double turn(int rpm) {
        return rpm * 360 / 1200.0 * 30;
    }

    public static void bigTurbine(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("big_turbine", "Building a Big Turbine");
        scene.scaleSceneView(0.5f);
        scene.configureBasePlate(0, 0, 17);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos bearing = util.grid().at(1, 4, 8), inlet = util.grid().at(2, 7, 8), exhaust = util.grid().at(15, 7, 8);
        Selection shaft = util.select().fromTo(2, 4, 8, 15, 4, 8);
        Selection rotors = rotorSlices(util), stators = statorSlices(util);
        Selection walls = util.select().fromTo(1, 1, 5, 16, 7, 11).substract(util.select().fromTo(2, 2, 6, 15, 6, 10))
                .substract(util.select().position(bearing)).substract(util.select().position(inlet))
                .substract(util.select().position(exhaust));
        Selection bottom = util.select().fromTo(1, 1, 5, 16, 1, 11);

        scene.world().showSection(bottom, Direction.UP);
        scene.idle(10);
        scene.world().showSection(util.select().position(bearing).add(shaft), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("A Big Turbine gets far more out of steam than the small one. The Turbine Bearing sits in the middle of one end, and a line of Turbine Rotor Shaft runs from its back to the far end.")
                .pointAt(util.vector().blockSurface(bearing, Direction.WEST)).placeNearTarget().attachKeyFrame();
        scene.idle(100);

        scene.world().showSection(stators, Direction.DOWN);
        ElementLink<WorldSectionElement> rotor = scene.world().showIndependentSection(rotors, Direction.DOWN);
        scene.world().configureCenterOfRotation(rotor, util.vector().centerOf(8, 4, 8));
        scene.idle(15);
        scene.overlay().showText(90)
                .text("Rings of blades go around the shaft. See the Rotor and Stator Blade scene for how to lay them out.")
                .pointAt(util.vector().topOf(5, 6, 8)).placeNearTarget().attachKeyFrame();
        scene.idle(100);

        scene.world().showSection(walls.substract(bottom), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("Close it in Turbine Casing: 5 to 9 blocks across and 5 to 16 long. Reactor Glass works as a window.")
                .pointAt(util.vector().blockSurface(util.grid().at(8, 5, 5), Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(100);

        scene.world().showSection(util.select().position(inlet), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showText(80)
                .text("Pipe steam into a Turbine Steam Inlet at one end...")
                .pointAt(util.vector().topOf(inlet)).placeNearTarget().attachKeyFrame();
        scene.idle(90);
        scene.world().showSection(util.select().position(exhaust), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showText(100)
                .text("...and pump the spent steam out of a Turbine Exhaust at the other end, to Condensers. With the exhaust full, the turbine stops taking steam.")
                .pointAt(util.vector().topOf(exhaust)).placeNearTarget();
        scene.idle(110);

        // Complete: it forms, and the blade blocks give way to the drawn rotor
        scene.world().modifyBlocks(rotors.add(stators).add(shaft),
                state -> state.hasProperty(TurbinePartBlock.HIDDEN) ? state.setValue(TurbinePartBlock.HIDDEN, true) : state, false);
        scene.world().modifyBlockEntity(bearing, TurbineBearingBlockEntity.class, be -> {
            be.check();
            be.rpm = 0;
        });
        scene.idle(10);
        scene.overlay().showText(120)
                .text("Once it is formed, the blade blocks give way to the real rotor: each ring's blades as many and as long as its blocks make them. Reactor Glass in the casing lets you watch it turn.")
                .pointAt(util.vector().blockSurface(util.grid().at(8, 4, 5), Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(130);

        Selection output = util.select().position(bearing).add(util.select().position(0, 4, 8));
        scene.world().showSection(util.select().position(0, 4, 8), Direction.EAST);
        scene.idle(10);
        scene.overlay().showText(110)
                .text("The bearing turns whatever is attached to its front. The rotor is heavy: it takes most of a minute to come up to 256 RPM, and its power grows with its speed.")
                .pointAt(util.vector().blockSurface(bearing, Direction.WEST)).placeNearTarget().attachKeyFrame();
        // Spinning up: each step a little faster
        int[] speeds = {32, 96, 160, 256};
        for (int speed : speeds) {
            scene.world().setKineticSpeed(output, speed);
            scene.world().modifyBlockEntity(bearing, TurbineBearingBlockEntity.class, be -> be.rpm = speed);
            scene.idle(30);
        }
        scene.overlay().showText(100)
                .text("It needs a quarter of its steam to reach full speed. Cut the steam and it keeps turning for about half a minute as it runs down.")
                .pointAt(util.vector().blockSurface(bearing, Direction.WEST)).placeNearTarget();
        scene.idle(120);
        scene.overlay().showText(90)
                .text("Engineer's Goggles on the bearing show its size, efficiency score, steam flow and rotor speed.")
                .pointAt(util.vector().blockSurface(bearing, Direction.WEST)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
    }

    /** What a big turbine needs watching for, and the Steam Dump Valve that goes round it. */
    public static void turbineTrips(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("turbine_trips", "Turbine Trips and the Steam Dump Valve");
        scene.scaleSceneView(0.5f);
        scene.configureBasePlate(0, 0, 17);
        scene.showBasePlate();
        scene.idle(10);
        BlockPos bearing = util.grid().at(1, 4, 8), valve = util.grid().at(7, 1, 2), condenser = util.grid().at(9, 1, 2);
        Vec3 front = util.vector().blockSurface(bearing, Direction.WEST), window = util.vector().blockSurface(util.grid().at(8, 4, 5), Direction.NORTH);
        BlockState pipe = Criticality.INDUSTRIAL_PIPE.get().defaultBlockState().setValue(IndustrialPipeBlock.EAST, true).setValue(IndustrialPipeBlock.WEST, true);
        for (int x : new int[]{5, 6, 8}) scene.world().setBlock(util.grid().at(x, 1, 2), pipe, false);
        scene.world().setBlock(valve, Criticality.STEAM_DUMP.get().defaultBlockState().setValue(net.minecraft.world.level.block.DirectionalBlock.FACING, Direction.EAST), false);
        scene.world().setBlock(condenser, Criticality.CONDENSER.get().defaultBlockState(), false);

        Selection output = util.select().position(bearing).add(util.select().position(0, 4, 8));
        java.util.function.IntConsumer turn = rpm -> {
            scene.world().setKineticSpeed(output, Math.min(256, rpm));
            scene.world().modifyBlockEntity(bearing, TurbineBearingBlockEntity.class, be -> be.rpm = rpm);
        };
        scene.world().showSection(util.select().fromTo(0, 1, 5, 16, 7, 11), Direction.DOWN);
        scene.world().modifyBlocks(util.select().fromTo(2, 2, 6, 15, 6, 10),
                state -> state.hasProperty(TurbinePartBlock.HIDDEN) ? state.setValue(TurbinePartBlock.HIDDEN, true) : state, false);
        scene.world().modifyBlockEntity(bearing, TurbineBearingBlockEntity.class, TurbineBearingBlockEntity::check);
        turn.accept(1);
        scene.idle(20);
        scene.overlay().showText(110)
                .text("A turbine started against a load creeps at 1 RPM until its steam can carry it. Then it runs up. Nothing breaks while it starts.")
                .pointAt(front).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        for (int speed : new int[]{96, 192, 256}) {
            turn.accept(speed);
            scene.idle(25);
        }
        scene.overlay().showText(110)
                .text("At speed, overstressing it stops the shaft dead and trips it: no steam gets in until it is reset. More than 25 percent over, the rotor breaks.")
                .pointAt(front).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(110)
                .text("If most of its load goes at once, the rotor runs away. Cut the steam within a few seconds, or it comes apart.")
                .pointAt(window).placeNearTarget().attachKeyFrame();
        for (int speed : new int[]{275, 295, 315, 335}) {
            turn.accept(speed);
            scene.idle(28);
        }
        turn.accept(120);
        scene.idle(15);
        scene.overlay().showText(110)
                .text("With Signal Cable to a Reactor Computer, it trips in time by itself. It also trips when its exhaust backs up.")
                .pointAt(front).placeNearTarget().attachKeyFrame();
        turn.accept(0);
        scene.idle(120);
        scene.overlay().showText(90)
                .text("Right-click the bearing to reset it, or sneak and right-click to trip it. A linked panel control does both.")
                .pointAt(front).placeNearTarget().attachKeyFrame();
        scene.idle(20);
        scene.overlay().showControls(front, Pointing.DOWN, 40).rightClick();
        scene.idle(80);

        scene.world().showSection(util.select().fromTo(5, 1, 2, 9, 1, 2), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(120)
                .text("A tripped turbine takes no steam, so the reactor's pressure climbs. A Steam Dump Valve between the steam line and the Condensers gives it a way round.")
                .pointAt(util.vector().topOf(valve)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        scene.overlay().showText(120)
                .text("On Signal Cable to the reactor it opens by itself. One valve takes 1600 mB per tick: at low power that is enough, at high power bring the reactor down.")
                .pointAt(util.vector().topOf(valve)).placeNearTarget();
        scene.idle(130);
        scene.overlay().showText(110)
                .text("A SCRAM trips the turbine too, but only if there is a Steam Dump Valve on the cable or an open Steam Vent. Otherwise it keeps taking the steam.")
                .pointAt(util.vector().topOf(valve)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
    }

    public static void turbineBlades(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("turbine_blades", "Laying Out Turbine Blades");
        scene.scaleSceneView(0.5f);
        scene.configureBasePlate(0, 0, 17);
        scene.showBasePlate();
        scene.idle(10);

        // Cut away: no north wall and no roof, so the rings show
        Selection inside = util.select().fromTo(2, 2, 6, 15, 6, 10).substract(util.select().fromTo(2, 4, 8, 15, 4, 8));
        Selection frame = util.select().fromTo(1, 1, 6, 16, 6, 11).substract(inside);
        BlockState rotorBlade = Criticality.TURBINE_ROTOR_BLADE.get().defaultBlockState();
        // Start from rings that are all the same size
        for (int x = 3; x <= 15; x += 2) scene.world().setBlocks(slice(util, x), rotorBlade, false);

        scene.world().showSection(frame, Direction.UP);
        scene.idle(15);
        scene.overlay().showText(80)
                .text("The walls are cut away here to show the rings. Each slice across the shaft is one ring.")
                .pointAt(util.vector().topOf(8, 4, 8)).placeNearTarget().attachKeyFrame();
        scene.idle(90);

        scene.world().showSection(slice(util, 3), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showOutline(PonderPalette.GREEN, "rotor", slice(util, 3), 90);
        scene.overlay().showText(90)
                .text("Rotor Blades hold on to the shaft, or to a rotor blade that does, and turn with it. Each rotor ring is a stage that takes energy from the steam.")
                .pointAt(util.vector().topOf(3, 6, 8)).placeNearTarget().attachKeyFrame();
        scene.idle(100);

        scene.world().showSection(slice(util, 2), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showOutline(PonderPalette.BLUE, "stator", slice(util, 2), 100);
        scene.overlay().showText(100)
                .text("Stator Blades hold on to the casing and stand still. A stator ring just before a rotor ring aims the steam at its blades: that stage does over three times the work.")
                .pointAt(util.vector().topOf(2, 6, 7)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(80)
                .text("A stator ring needs at least half as many blades as the rotor ring after it.")
                .pointAt(util.vector().topOf(2, 6, 7)).placeNearTarget();
        scene.idle(90);

        Selection rest = statorSlices(util).add(rotorSlices(util)).substract(slice(util, 2)).substract(slice(util, 3));
        scene.world().showSection(rest, Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(110)
                .text("Alternate stator and rotor rings along the shaft. With every ring the same size this turbine scores about 74 percent, Advanced: 186 SU per mB of steam each tick.")
                .pointAt(util.vector().topOf(9, 6, 8)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(100)
                .text("It takes seven stator and rotor pairs to use all of the steam, so build it 16 long. Shorter turbines score less.")
                .pointAt(util.vector().topOf(9, 6, 8)).placeNearTarget();
        scene.idle(110);

        scene.overlay().showText(110)
                .text("But steam swells as it gives up its energy. Make each rotor ring 20 to 80 percent bigger than the one before it.")
                .pointAt(util.vector().topOf(5, 6, 8)).placeNearTarget().attachKeyFrame();
        scene.idle(30);
        java.util.List<int[]> cells = ringCells(true);
        for (int n = 0; n < EXPERT_RINGS.length; n++) {
            int x = 3 + 2 * n;
            scene.world().setBlocks(slice(util, x), Blocks.AIR.defaultBlockState(), true);
            for (int k = 0; k < EXPERT_RINGS[n]; k++)
                scene.world().setBlock(util.grid().at(x, 4 + cells.get(k)[0], 8 + cells.get(k)[1]), rotorBlade, false);
            scene.idle(8);
        }
        scene.idle(30);
        scene.overlay().showText(120)
                .text("Here the rotor rings have 5, 7, 9, 11, 14, 18 and 24 blades. Every stage scores 100 percent: Expert, 250 SU per mB of steam each tick.")
                .colored(PonderPalette.GREEN).pointAt(util.vector().topOf(15, 6, 8)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        scene.overlay().showOutline(PonderPalette.WHITE, "last", slice(util, 15), 100);
        scene.overlay().showText(100)
                .text("The biggest rotor ring sets how much steam the turbine takes: 50 mB per tick for each of its blades.")
                .pointAt(util.vector().blockSurface(util.grid().at(15, 2, 8), Direction.UP)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(110)
                .text("Engineer's Goggles on the bearing show the score. Sneak to see every stage: one short of 100 percent says how many blades it wants.")
                .pointAt(util.vector().blockSurface(util.grid().at(1, 4, 8), Direction.WEST)).placeNearTarget();
        scene.idle(120);

        // Better blades
        scene.overlay().showText(110)
                .text("Better blades get more from the same steam. Machined Rotor Blades, made by sequenced assembly from steel ones, give four times as much...")
                .pointAt(util.vector().topOf(5, 6, 8)).placeNearTarget().attachKeyFrame();
        BlockState machined = Criticality.MACHINED_ROTOR_BLADE.get().defaultBlockState(),
                precision = Criticality.PRECISION_ROTOR_BLADE.get().defaultBlockState();
        for (int n = 0; n < EXPERT_RINGS.length; n++) {
            scene.world().replaceBlocks(slice(util, 3 + 2 * n), machined, true);
            scene.idle(6);
        }
        scene.idle(80);
        scene.overlay().showText(110)
                .text("...and Precision Rotor Blades, clad in Turbine Alloy and quenched, ten times: here 2500 SU per mB of steam each tick. The steam it takes does not change.")
                .pointAt(util.vector().topOf(9, 6, 8)).placeNearTarget().attachKeyFrame();
        for (int n = 0; n < EXPERT_RINGS.length; n++) {
            scene.world().replaceBlocks(slice(util, 3 + 2 * n), precision, true);
            scene.idle(6);
        }
        scene.idle(80);
        scene.world().setBlock(util.grid().at(15, 4 + cells.get(0)[0], 8 + cells.get(0)[1]), rotorBlade, true);
        scene.overlay().showOutline(PonderPalette.RED, "worst", util.select().position(15, 4 + cells.get(0)[0], 8 + cells.get(0)[1]), 100);
        scene.overlay().showText(110)
                .text("A ring counts as its worst blade: one steel blade here makes this whole stage steel.")
                .colored(PonderPalette.RED).pointAt(util.vector().topOf(15, 4 + cells.get(0)[0], 8 + cells.get(0)[1])).placeNearTarget();
        scene.idle(120);
    }

    public static void industrialPiping(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("industrial_piping", "Industrial Pipes and Pumps");
        scene.scaleSceneView(0.8f);
        scene.configureBasePlate(0, 0, 11);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos highFlow = util.grid().at(1, 2, 2), pump = util.grid().at(5, 2, 4), inlet = util.grid().at(9, 2, 2);
        Vec3 portFace = util.vector().blockSurface(highFlow, Direction.EAST);
        scene.world().showSection(util.select().fromTo(1, 1, 1, 1, 3, 5), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(100)
                .text("A Create pipe moves only about 120 mB per tick. A big reactor boils thousands, so the plant has its own Industrial Pipes.")
                .pointAt(util.vector().topOf(1, 3, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        scene.world().showSection(util.select().fromTo(2, 2, 2, 9, 2, 2), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(110)
                .text("A High-Flow Reactor Port pushes steam into them by itself: up to 4000 mB per tick at full pressure, less as the pressure falls.")
                .pointAt(portFace).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(100)
                .text("Industrial Pipes join each other and any block that holds fluid. Everything on the network that takes the steam gets an even share.")
                .pointAt(util.vector().topOf(inlet)).placeNearTarget();
        scene.idle(110);

        scene.world().showSection(util.select().fromTo(9, 1, 4, 10, 2, 4).add(util.select().fromTo(2, 2, 4, 8, 2, 4)), Direction.DOWN);
        scene.idle(10);
        scene.world().showSection(util.select().position(1, 2, 4).add(util.select().position(5, 2, 5)), Direction.DOWN);
        scene.world().setKineticSpeed(util.select().fromTo(5, 2, 4, 5, 2, 5), 256);
        scene.idle(15);
        scene.overlay().showText(110)
                .text("Anything else needs an Industrial Pump: water, exhaust, or steam at low pressure. It pulls from the pipes behind it and pushes into the pipes in front, the way its arrows point.")
                .pointAt(util.vector().topOf(pump)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(100)
                .text("It moves 4000 mB per tick at 256 RPM, and takes 8 stress units per RPM. The shaft goes in at the sides.")
                .pointAt(util.vector().blockSurface(pump, Direction.SOUTH)).placeNearTarget();
        scene.idle(110);
        scene.overlay().showText(100)
                .text("Keep steam, exhaust and water on separate networks: a pipe touching a block hands it whatever it takes.")
                .colored(PonderPalette.RED).pointAt(util.vector().topOf(util.grid().at(7, 2, 4))).placeNearTarget();
        scene.idle(110);
        scene.overlay().showText(90)
                .text("Engineer's Goggles on the port or the pump show how much is flowing.")
                .pointAt(portFace).placeNearTarget();
        scene.idle(100);
    }

    public static void waterPump(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("water_pump", "Circulating Water Pumps");
        scene.scaleSceneView(0.8f);
        scene.configureBasePlate(0, 0, 9);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos suction = util.grid().at(3, 2, 4), discharge = util.grid().at(5, 2, 4), drive = util.grid().at(4, 5, 4);
        scene.world().showSection(util.select().fromTo(3, 1, 3, 5, 3, 5), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(100)
                .text("A Circulating Water Pump moves the condenser's cooling water. Its body is a 3x3x3 of Pump Casing.")
                .pointAt(util.vector().blockSurface(util.grid().at(3, 1, 3), Direction.WEST)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(110)
                .text("Pump Nozzles go in its faces, facing out. A Wrench flips them: suction (blue) draws in, discharge (orange) pushes out. It needs one of each.")
                .pointAt(util.vector().blockSurface(suction, Direction.WEST)).placeNearTarget().attachKeyFrame();
        scene.idle(120);

        scene.world().showSection(util.select().fromTo(3, 4, 3, 5, 5, 5), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(110)
                .text("On top stands its motor: a 3x3 of Pump Motor Casing, two deep, with the Pump Motor Drive in the middle of the top layer.")
                .pointAt(util.vector().topOf(drive)).placeNearTarget().attachKeyFrame();
        scene.idle(120);

        scene.world().showSection(util.select().fromTo(4, 6, 4, 4, 7, 4), Direction.DOWN);
        scene.world().showSection(util.select().fromTo(0, 2, 4, 2, 2, 4).add(util.select().fromTo(6, 2, 4, 8, 2, 4)), Direction.DOWN);
        scene.world().setKineticSpeed(util.select().fromTo(4, 5, 4, 4, 7, 4), 256);
        scene.idle(15);
        scene.overlay().showText(120)
                .text("Turn the drive and it moves 24,000 mB per tick at 256 RPM, from what the suction pipes reach to what the discharge pipes reach.")
                .pointAt(util.vector().blockSurface(discharge, Direction.EAST)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        scene.overlay().showText(110)
                .text("That is six Industrial Pumps of flow for 36 stress units per RPM, over 9,000 at full speed: a big pump does more for its power.")
                .colored(PonderPalette.RED).pointAt(util.vector().topOf(drive)).placeNearTarget();
        scene.idle(120);
        scene.overlay().showText(100)
                .text("Goggles on the drive show its flow and anything wrong with the build. A panel lever linked to the drive sets its throttle.")
                .pointAt(util.vector().topOf(drive)).placeNearTarget();
        scene.idle(110);
    }

    /** Only with Create: Power Grid installed. */
    public static void electricMotors(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("electric_motors", "Pump motors on the electric grid");
        scene.scaleSceneView(0.8f);
        scene.configureBasePlate(0, 0, 9);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos drive = util.grid().at(4, 5, 4);
        scene.world().showSection(util.select().fromTo(3, 1, 3, 5, 5, 5), Direction.DOWN);
        scene.world().showSection(util.select().fromTo(0, 2, 4, 2, 2, 4).add(util.select().fromTo(6, 2, 4, 8, 2, 4)), Direction.DOWN);
        scene.idle(20);
        scene.overlay().showText(110)
                .text("With Create: Power Grid installed, a Pump Motor Drive has two terminals beside its shaft. So have Industrial Pumps, cranes, Control Rod Drives and the other machines that take a shaft.")
                .pointAt(util.vector().topOf(drive)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.world().modifyBlockEntity(drive, LargePump.DriveBlockEntity.class, be -> {
            if (be.supply != null) be.supply.share = 1f;
        });
        scene.overlay().showText(110)
                .text("Wire both to a supply of 240 volts or more and the motor runs up to full speed by itself, with no shaft.")
                .colored(PonderPalette.GREEN).pointAt(util.vector().topOf(drive)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(120)
                .text("Goggles show the voltage, current and power. When the voltage is low it runs slower; over 480 volts its protection trips until the voltage falls.")
                .colored(PonderPalette.RED).pointAt(util.vector().topOf(drive)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        scene.overlay().showText(110)
                .text("A turning shaft takes over and the terminals draw next to nothing. If the shaft stops, the grid runs the motor up again.")
                .pointAt(util.vector().topOf(drive)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
    }

    public static void internalPump(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("internal_pump", "Reactor Internal Pumps");
        scene.scaleSceneView(0.8f);
        scene.configureBasePlate(0, 0, 10);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos housing = util.grid().at(4, 3, 3), drive = util.grid().at(2, 3, 3);
        scene.world().showSection(util.select().fromTo(4, 1, 1, 8, 5, 5).substract(util.select().position(housing)), Direction.DOWN);
        scene.idle(15);
        scene.world().showSection(util.select().position(housing), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showText(110)
                .text("A Reactor Internal Pump is part of the vessel wall: its impeller turns inside the vessel, its motor stays outside, as on a modern boiling water reactor.")
                .pointAt(util.vector().blockSurface(housing, Direction.WEST)).placeNearTarget().attachKeyFrame();
        scene.idle(120);

        scene.world().showSection(util.select().fromTo(2, 2, 2, 3, 4, 4), Direction.EAST);
        scene.idle(15);
        scene.overlay().showText(110)
                .text("Bolt a motor on the outside, centred on it: a 3x3 of Pump Motor Casing, two deep, with the Pump Motor Drive in the middle of the outer layer.")
                .pointAt(util.vector().blockSurface(drive, Direction.WEST)).placeNearTarget().attachKeyFrame();
        scene.idle(120);

        scene.world().showSection(util.select().fromTo(0, 3, 3, 1, 3, 3), Direction.EAST);
        scene.world().setKineticSpeed(util.select().fromTo(0, 3, 3, 2, 3, 3), 256);
        scene.idle(15);
        scene.overlay().showText(120)
                .text("At 256 RPM it drives water through 512 blocks of fuel, sweeping the steam bubbles out. More flow means more power: a lever on the drive trims it, the way real plants set their power.")
                .pointAt(util.vector().topOf(6, 5, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(130);

        scene.world().setKineticSpeed(util.select().fromTo(0, 3, 3, 2, 3, 3), 0);
        scene.overlay().showText(100)
                .text("If the motor stops, the flow coasts down in seconds, the bubbles build up and the fuel heats fast. The MCP TRIP window lights.")
                .colored(PonderPalette.RED).pointAt(util.vector().blockSurface(housing, Direction.WEST)).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        scene.overlay().showText(120)
                .text("It works in the side walls or in the floor. Real boiling water reactors set them in the bottom of the vessel, ringed round the core, with the motors hanging underneath: build the motor below the pump the same way.")
                .pointAt(util.vector().blockSurface(util.grid().at(6, 1, 3), Direction.DOWN)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
    }

    public static void painting(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("pipe_painting", "Painting Industrial Pipes");
        scene.configureBasePlate(0, 0, 9);
        scene.showBasePlate();
        scene.idle(10);

        scene.world().showSection(util.select().fromTo(1, 1, 1, 7, 1, 2), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(100)
                .text("Right-click an Industrial Pipe with a dye to paint it, as real plants mark each line by what it carries. A water bottle washes it bare.")
                .pointAt(util.vector().topOf(4, 1, 1)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(110)
                .text("Pipes of different paint do not join, painted and bare ones neither: lines can run side by side and stay apart.")
                .pointAt(util.vector().topOf(4, 1, 2)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(120)
                .text("A Paint Roller paints a whole line, up to 128 pipes: hold it with a dye in the other hand, one dye a pipe. A water bottle in the other hand washes the line instead.")
                .pointAt(util.vector().topOf(2, 1, 1)).placeNearTarget().attachKeyFrame();
        scene.idle(130);

        scene.world().showSection(util.select().fromTo(1, 1, 4, 7, 1, 4), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(110)
                .text("To join two lines of different paint, put an Industrial Pipe Joiner between them: it joins pipes of any colour.")
                .pointAt(util.vector().topOf(4, 1, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
    }

    public static void condensers(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("condensers", "Condensers");
        scene.scaleSceneView(0.9f);
        scene.configureBasePlate(0, 0, 9);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos first = util.grid().at(4, 1, 2), steamPort = util.grid().at(4, 2, 1);
        Selection group = util.select().fromTo(4, 1, 2, 5, 2, 3);
        scene.world().showSection(util.select().position(first), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(100)
                .text("A Condenser turns exhaust steam back into the water it was boiled from: 10 mB of steam into 1 mB of water.")
                .pointAt(util.vector().blockSurface(first, Direction.WEST)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(90)
                .text("On its own it manages only 10 mB of steam per tick. It needs something to carry the heat away.")
                .colored(PonderPalette.RED).pointAt(util.vector().blockSurface(first, Direction.WEST)).placeNearTarget();
        scene.idle(100);

        scene.world().showSection(util.select().fromTo(1, 1, 2, 2, 1, 2), Direction.EAST);
        scene.world().setKineticSpeed(util.select().fromTo(1, 1, 2, 2, 1, 2), 256);
        scene.idle(15);
        scene.overlay().showText(100)
                .text("An Encased Fan in line with it, up to 4 blocks away, adds 100 mB per tick at 256 RPM. Blowing or sucking, either works.")
                .pointAt(util.vector().topOf(2, 1, 2)).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        scene.world().showSection(group.substract(util.select().position(first)), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showOutline(PonderPalette.GREEN, "group", group, 100);
        scene.overlay().showText(100)
                .text("Condensers side by side join into one, like fluid tanks. A fan on any side cools the whole group.")
                .pointAt(util.vector().topOf(5, 2, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        scene.world().showSection(util.select().position(steamPort), Direction.SOUTH);
        scene.idle(15);
        scene.overlay().showText(110)
                .text("Pipes reach the group only through Condenser Ports, on any of its blocks. Each port does one job. This white one takes exhaust steam in.")
                .pointAt(util.vector().blockSurface(steamPort, Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showControls(util.vector().blockSurface(steamPort, Direction.NORTH), Pointing.DOWN, 60)
                .withItem(new ItemStack(com.simibubi.create.AllItems.WRENCH.get()));
        scene.overlay().showText(110)
                .text("Use a wrench to change its job: exhaust steam in, cooling water in, warm water out, condensed water out. The colour shows which.")
                .pointAt(util.vector().blockSurface(steamPort, Direction.NORTH)).placeNearTarget();
        scene.idle(120);

        scene.world().showSection(util.select().fromTo(5, 3, 3, 6, 5, 3), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(110)
                .text("Cold water through a blue port adds up to 200 mB of steam per tick, per block. Each mB of steam warms 2 mB of it, which becomes Warm Water.")
                .pointAt(util.vector().topOf(5, 3, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(90)
                .text("So a 2x2x2 group with cooling water keeps up with a whole big turbine.")
                .colored(PonderPalette.GREEN).pointAt(util.vector().topOf(5, 2, 3)).placeNearTarget();
        scene.idle(100);

        scene.world().showSection(util.select().fromTo(6, 1, 2, 7, 2, 3), Direction.WEST);
        scene.idle(15);
        scene.overlay().showText(110)
                .text("The green port gives the condensed water. It has been through the reactor, so it is Contaminated Water: pump it back into a Reactor Port.")
                .pointAt(util.vector().blockSurface(util.grid().at(6, 1, 2), Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(110)
                .text("Steam, exhaust steam and contaminated water are radioactive to stand in or beside. Keep them in pipes and tanks.")
                .colored(PonderPalette.RED).pointAt(util.vector().blockSurface(util.grid().at(6, 1, 2), Direction.NORTH)).placeNearTarget();
        scene.idle(120);
        scene.overlay().showText(120)
                .text("The orange port gives the warm water. It is clean: it cools down out in the open, at once next to a river or the sea, or in a Cooling Tower. Tanks and pipes keep it warm.")
                .pointAt(util.vector().topOf(6, 2, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        scene.overlay().showText(80)
                .text("Engineer's Goggles on any condenser show the group's rate, fans, cooling water, and what is holding it back.")
                .pointAt(util.vector().topOf(4, 2, 2)).placeNearTarget();
        scene.idle(90);
    }

    public static void coolingTower(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("cooling_tower", "Cooling Towers");
        scene.scaleSceneView(0.55f);
        scene.setSceneOffsetY(-2);
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(10);

        Selection basins = util.select().fromTo(2, 1, 2, 4, 1, 2), fill = util.select().fromTo(2, 6, 2, 4, 8, 2);
        Selection sprayers = util.select().fromTo(2, 9, 2, 4, 9, 2), gap = util.select().fromTo(2, 2, 2, 4, 5, 2);
        scene.world().showSection(util.select().fromTo(1, 1, 3, 5, 10, 3), Direction.UP);
        scene.idle(10);
        scene.world().showSection(basins, Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(110)
                .text("A cooling tower turns Warm Water back into cold water for the condensers. It is built as columns, any number side by side; the walls can be anything.")
                .pointAt(util.vector().topOf(3, 1, 2)).placeNearTarget().attachKeyFrame();
        scene.idle(120);

        scene.world().showSection(sprayers, Direction.DOWN);
        scene.world().showSection(util.select().fromTo(2, 10, 2, 4, 10, 2), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("A Cooling Tower Sprayer on top takes warm water from pipes and rains it down.")
                .pointAt(util.vector().blockSurface(util.grid().at(2, 9, 2), Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(100);

        scene.world().showSection(fill, Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("Cooling Tower Fill goes right under it and spreads the water out. Three layers work best.")
                .pointAt(util.vector().blockSurface(util.grid().at(2, 7, 2), Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(100);

        scene.overlay().showOutline(PonderPalette.BLUE, "gap", gap, 100);
        scene.overlay().showText(100)
                .text("Leave at least 3 blocks of open air under the fill. The air drawn in there does the cooling.")
                .pointAt(util.vector().blockSurface(util.grid().at(2, 4, 2), Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(100)
                .text("A Cooling Tower Basin on the floor catches the cold water: pump it from there. It must be at least 8 blocks below the sprayer.")
                .pointAt(util.vector().blockSurface(util.grid().at(2, 1, 2), Direction.NORTH)).placeNearTarget();
        scene.idle(110);
        scene.overlay().showText(100)
                .text("Each column cools 200 mB of warm water per tick at 10 tall, and up to twice that at 20 tall.")
                .colored(PonderPalette.GREEN).pointAt(util.vector().topOf(3, 10, 2)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(90)
                .text("2 percent of it evaporates, so top the loop up with water. A full basin spills over its overflow, so a water source can stay connected.")
                .colored(PonderPalette.RED).pointAt(util.vector().topOf(3, 10, 2)).placeNearTarget();
        scene.idle(100);
        scene.overlay().showText(80)
                .text("Engineer's Goggles on a sprayer show its rate, or what is wrong with its column.")
                .pointAt(util.vector().blockSurface(util.grid().at(2, 9, 2), Direction.NORTH)).placeNearTarget();
        scene.idle(90);
        scene.overlay().showText(80)
                .text("Gauges and Mimic Boards read the whole tower as one machine. One Signal Cable to any of its sprayers or basins is enough.")
                .pointAt(util.vector().blockSurface(util.grid().at(2, 9, 2), Direction.NORTH)).placeNearTarget();
        scene.idle(90);
    }

    public static void computer(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("reactor_computer", "The Reactor Computer");
        scene.scaleSceneView(0.85f);
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos computer = util.grid().at(1, 3, 2), controller = util.grid().at(1, 4, 3);
        Vec3 computerFace = util.vector().blockSurface(computer, Direction.WEST);
        Vec3 controllerFace = util.vector().blockSurface(controller, Direction.WEST);
        scene.world().showSection(util.select().fromTo(1, 1, 1, 5, 6, 5).substract(util.select().position(computer)), Direction.DOWN);
        scene.idle(15);
        scene.world().showSection(util.select().position(computer), Direction.EAST);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("A Reactor Computer is part of the vessel wall. It moves control rods for you and trips the reactor when something goes wrong.")
                .pointAt(computerFace).placeNearTarget().attachKeyFrame();
        scene.idle(100);

        scene.overlay().showControls(controllerFace, Pointing.DOWN, 60).rightClick();
        scene.overlay().showText(110)
                .text("On the controller's panel, click a rod column on the map to hand its drive to the computer. Click it again to take it back.")
                .pointAt(controllerFace).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(120)
                .text("The panel's three modes: Shutdown drives the other rods in and parks the computer's halfway. Startup pulls the computer's rods out to bring the reactor up. Running moves them to hold k at 1.")
                .pointAt(controllerFace).placeNearTarget();
        scene.idle(130);

        scene.overlay().showControls(computerFace, Pointing.DOWN, 60).rightClick();
        scene.overlay().showText(110)
                .text("Right-click the computer for its settings: automatic rod control, and the automatic SCRAM with its limits for fuel temperature, water and pressure.")
                .pointAt(computerFace).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(110)
                .text("Past a limit, or if the reaction runs away, it SCRAMs: every rod drops all the way in, even if the computer is lost meanwhile, and the reactor goes to Shutdown. Reset it on the computer once it is safe.")
                .colored(PonderPalette.RED).pointAt(computerFace).placeNearTarget();
        scene.idle(120);
    }

    // ── Gauges ───────────────────────────────────────────────────────────────

    /** One dial as the panel's block entity stores it, already showing a value. */
    private static net.minecraft.nbt.CompoundTag dial(int index, boolean rod, int reading, String title, String value,
                                                     float fraction, boolean green, boolean red, int face) {
        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        tag.putInt("Index", index);
        tag.putBoolean("Rod", rod);
        tag.putInt("Reading", reading);
        tag.putInt("State", ReactorGauge.OK);
        tag.putString("Title", title);
        tag.putString("Value", value);
        tag.putFloat("Fraction", fraction);
        tag.putBoolean("Green", green);
        tag.putBoolean("Red", red);
        tag.putBoolean("Auto", false);
        tag.putInt("Face", face);
        return tag;
    }

    private static void setDials(CreateSceneBuilder scene, Selection panel, net.minecraft.nbt.CompoundTag... dials) {
        scene.world().modifyBlockEntityNBT(panel, ReactorGauge.PanelBlockEntity.class, nbt -> {
            net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
            for (net.minecraft.nbt.CompoundTag d : dials) list.add(d.copy());
            nbt.put("Gauges", list);
        });
    }

    public static void gauges(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("reactor_gauges", "Control-Room Gauges");
        scene.scaleSceneView(0.8f);
        scene.configureBasePlate(0, 0, 9);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos computer = util.grid().at(4, 2, 2), drive = util.grid().at(6, 6, 3);
        BlockPos left = util.grid().at(1, 2, 3), right = util.grid().at(2, 2, 3);
        Selection leftPanel = util.select().position(left), rightPanel = util.select().position(right);
        Vec3 computerFace = util.vector().blockSurface(computer, Direction.WEST);
        Vec3 driveTop = util.vector().blockSurface(drive, Direction.UP);
        Vec3 leftFace = util.vector().blockSurface(left, Direction.NORTH).add(0, 0, 0.4);
        Vec3 rightFace = util.vector().blockSurface(right, Direction.NORTH).add(0, 0, 0.4);
        ItemStack reactorGauge = new ItemStack(Criticality.REACTOR_GAUGE_ITEM.get());
        ItemStack rodGauge = new ItemStack(Criticality.ROD_GAUGE_ITEM.get());

        scene.world().showSection(util.select().fromTo(4, 1, 1, 8, 6, 5), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("Gauges show a reactor's readings anywhere, like a real control room. They get them from the reactor's computer, so the reactor needs one.")
                .pointAt(computerFace).placeNearTarget().attachKeyFrame();
        scene.idle(100);

        scene.overlay().showControls(computerFace, Pointing.DOWN, 70).rightClick().whileSneaking().withItem(reactorGauge);
        scene.overlay().showText(80)
                .text("Sneak and right-click the Reactor Computer with a Reactor Gauge to link it to that reactor.")
                .pointAt(computerFace).placeNearTarget().attachKeyFrame();
        scene.idle(90);

        scene.world().showSection(util.select().fromTo(0, 1, 3, 2, 3, 4), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showControls(leftFace, Pointing.DOWN, 40).rightClick().withItem(reactorGauge);
        scene.idle(10);
        net.minecraft.nbt.CompoundTag heat = dial(0, false, 0, "HEAT", "7580 HU/t", 0.55f, false, false, 0);
        setDials(scene, leftPanel, heat);
        scene.idle(20);
        scene.overlay().showText(90)
                .text("Then place it on a wall, a desk or a ceiling. It goes on the quarter of the face you aim at.")
                .pointAt(leftFace).placeNearTarget();
        scene.idle(100);

        net.minecraft.nbt.CompoundTag steam = dial(1, false, 1, "STEAM", "6050 mB/t", 0.5f, false, false, 0);
        net.minecraft.nbt.CompoundTag pressure = dial(2, false, 6, "PRESS", "31%", 0.25f, false, false, 0);
        net.minecraft.nbt.CompoundTag state = dial(3, false, 9, "STATE", "Running", -1f, false, false, 0xFF84D670);
        setDials(scene, leftPanel, heat, steam);
        scene.idle(8);
        setDials(scene, leftPanel, heat, steam, pressure);
        scene.idle(8);
        setDials(scene, leftPanel, heat, steam, pressure, state);
        scene.idle(10);
        scene.overlay().showText(90)
                .text("Four gauges fit on one block face. Aim at an empty quarter to add the next one.")
                .pointAt(leftFace).placeNearTarget().attachKeyFrame();
        scene.idle(100);

        scene.overlay().showControls(leftFace, Pointing.DOWN, 60).rightClick();
        scene.idle(10);
        setDials(scene, leftPanel, dial(0, false, 3, "FUEL", "447\u00b0C", 0.37f, false, false, 0), steam, pressure, state);
        scene.overlay().showText(100)
                .text("Right-click a gauge to change what it shows: heat, steam, k, fuel or water temperature, water level, pressure, xenon, rods or the reactor's state. Sneak to go back.")
                .pointAt(leftFace).placeNearTarget();
        scene.idle(110);

        scene.overlay().showControls(driveTop, Pointing.DOWN, 70).rightClick().whileSneaking().withItem(rodGauge);
        scene.overlay().showText(90)
                .text("A Rod Gauge follows one control rod. Sneak and right-click that rod's Control Rod Drive to link it.")
                .pointAt(driveTop).placeNearTarget().attachKeyFrame();
        scene.idle(100);

        setDials(scene, rightPanel, dial(0, true, 0, "ROD C2", "0%", 0f, false, true, 0));
        scene.idle(15);
        scene.overlay().showText(90)
                .text("Its red lamp lights when the rod is fully out, 5 percent or less...")
                .colored(PonderPalette.RED).pointAt(rightFace).placeNearTarget().attachKeyFrame();
        scene.idle(60);
        setDials(scene, rightPanel, dial(0, true, 0, "ROD C2", "50%", 0.5f, false, false, 0));
        scene.idle(50);
        setDials(scene, rightPanel, dial(0, true, 0, "ROD C2", "100%", 1f, true, false, 0));
        scene.overlay().showText(80)
                .text("...and its green lamp when it is fully in, 95 percent or more. In between, neither is lit.")
                .colored(PonderPalette.GREEN).pointAt(rightFace).placeNearTarget();
        scene.idle(90);

        scene.overlay().showControls(rightFace, Pointing.DOWN, 60).rightClick();
        scene.overlay().showText(100)
                .text("Right-click a Rod Gauge to see the reactor's map with its rod blinking, so you know which one it is. Fill a wall with them to watch every rod.")
                .pointAt(rightFace).placeNearTarget();
        scene.idle(110);

        net.minecraft.nbt.CompoundTag moving = dial(0, true, 0, "ROD C2", "64%", 0.64f, false, false, 0);
        moving.putBoolean("Moving", true);
        setDials(scene, rightPanel, moving);
        scene.overlay().showText(80)
                .text("While its rod is moving, a cyan lamp blinks in the gauge's top left corner.")
                .colored(PonderPalette.BLUE).pointAt(rightFace).placeNearTarget().attachKeyFrame();
        scene.idle(90);

        scene.overlay().showControls(rightFace, Pointing.DOWN, 50).rightClick()
                .withItem(new ItemStack(net.minecraft.world.item.Items.LIME_DYE));
        scene.idle(10);
        moving.putInt("Paint", net.minecraft.world.item.DyeColor.LIME.getId());
        setDials(scene, rightPanel, moving);
        scene.overlay().showText(100)
                .text("Right-click any gauge with a dye to paint its plate, to tell groups of rods apart. A sponge wipes the paint off.")
                .pointAt(rightFace).placeNearTarget().attachKeyFrame();
        scene.idle(110);
    }

    /** What a display's top left block holds for its whole screen. */
    private static void setHeat(CreateSceneBuilder scene, Selection origin, int columns, int rows, int... temps) {
        scene.world().modifyBlockEntityNBT(origin, HeatDisplay.DisplayBlockEntity.class, nbt -> {
                    nbt.putInt("State", HeatDisplay.OK);
                    nbt.putInt("Columns", columns);
                    nbt.putInt("Rows", rows);
                    nbt.putIntArray("Temps", temps);
                });
    }

    public static void heatDisplay(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("core_heat_display", "The Core Heat Display");
        scene.scaleSceneView(0.8f);
        scene.configureBasePlate(0, 0, 9);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos computer = util.grid().at(4, 2, 2);
        Vec3 computerFace = util.vector().blockSurface(computer, Direction.WEST);
        BlockState screen = Criticality.HEAT_DISPLAY.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock.FACE,
                        net.minecraft.world.level.block.state.properties.AttachFace.WALL)
                .setValue(net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock.FACING, Direction.NORTH);
        // Facing north, the screen's right is west: its top left block is the east one on top
        BlockPos topLeft = util.grid().at(2, 2, 1);
        Vec3 face = util.vector().blockSurface(topLeft, Direction.NORTH);
        ItemStack display = new ItemStack(Criticality.HEAT_DISPLAY_ITEM.get());

        scene.world().showSection(util.select().fromTo(4, 1, 1, 8, 6, 5), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("The Core Heat Display shows the core from above, split into regions coloured by how hot their fuel is, to spot hot spots at a glance.")
                .pointAt(computerFace).placeNearTarget().attachKeyFrame();
        scene.idle(100);

        scene.overlay().showControls(computerFace, Pointing.DOWN, 60).rightClick().whileSneaking().withItem(display);
        scene.overlay().showText(70)
                .text("Like the gauges it gets its numbers from the reactor's computer: sneak and right-click it to link.")
                .pointAt(computerFace).placeNearTarget().attachKeyFrame();
        scene.idle(80);

        scene.world().setBlock(topLeft, screen, false);
        setHeat(scene, util.select().position(topLeft), 2, 2, 236, 251, 244, 228);
        scene.world().showSection(util.select().position(topLeft), Direction.SOUTH);
        scene.idle(15);
        scene.overlay().showText(80)
                .text("Placed on a wall, floor or ceiling, one display shows the core in four regions. North is at the top.")
                .pointAt(face).placeNearTarget().attachKeyFrame();
        scene.idle(90);

        for (BlockPos p : new BlockPos[]{util.grid().at(1, 2, 1), util.grid().at(2, 1, 1), util.grid().at(1, 1, 1)})
            scene.world().setBlock(p, screen, false);
        setHeat(scene, util.select().position(topLeft), 4, 4,
                -1, 231, 238, -1,
                229, 262, 270, 240,
                233, 268, 281, 244,
                -1, 236, 242, -1);
        scene.world().showSection(util.select().fromTo(1, 1, 1, 2, 2, 1).substract(util.select().position(topLeft)), Direction.SOUTH);
        scene.idle(15);
        scene.overlay().showText(100)
                .text("Displays placed next to it, facing the same way, join its screen without linking. Each block adds two by two regions, up to one for every column of the core.")
                .pointAt(util.vector().blockSurface(util.grid().at(1, 1, 1), Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        setHeat(scene, util.select().position(topLeft), 4, 4,
                -1, 238, 252, -1,
                233, 291, 342, 251,
                236, 312, 418, 266,
                -1, 244, 259, -1);
        scene.overlay().showText(90)
                .text("A region running hot turns yellow, orange, then red. Dark regions have no fuel.")
                .colored(PonderPalette.RED).pointAt(face).placeNearTarget().attachKeyFrame();
        scene.idle(100);
    }

    /** A Machine Gauge dial, as the panel's NBT holds it. */
    private static net.minecraft.nbt.CompoundTag machineDial(int index, String title, String value, float fraction,
                                                            Metered.Scale scale) {
        net.minecraft.nbt.CompoundTag tag = dial(index, false, 0, title, value, fraction, false, false, 0);
        tag.putBoolean("Machine", true);
        tag.putInt("Scale", scale.ordinal());
        return tag;
    }

    private static void keypad(CreateSceneBuilder scene, Selection keypad, int actual, int target, String entry, int status) {
        scene.world().modifyBlockEntityNBT(keypad, SetpointKeypad.KeypadBlockEntity.class, nbt -> {
            nbt.putInt("State", ReactorGauge.OK);
            nbt.putInt("Actual", actual);
            nbt.putInt("Target", target);
            nbt.putString("Entry", entry);
            nbt.putInt("Status", status);
            nbt.putInt("Pressed", -1);
        });
    }

    public static void plantGauges(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("plant_gauges", "Machine Gauges and the Setpoint Keypad");
        scene.scaleSceneView(0.85f);
        scene.configureBasePlate(0, 0, 9);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos condenser = util.grid().at(5, 2, 2), panel = util.grid().at(1, 2, 4), keypadPos = util.grid().at(2, 2, 4);
        Selection panelSel = util.select().position(panel), keypadSel = util.select().position(keypadPos);
        Vec3 condenserFace = util.vector().blockSurface(condenser, Direction.NORTH);
        Vec3 panelFace = util.vector().blockSurface(panel, Direction.NORTH).add(0, 0, 0.4);
        Vec3 keypadFace = util.vector().blockSurface(keypadPos, Direction.NORTH).add(0, 0, 0.4);
        ItemStack gauge = new ItemStack(Criticality.MACHINE_GAUGE_ITEM.get());

        scene.world().showSection(util.select().fromTo(4, 1, 2, 6, 2, 3), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("Machine Gauges read the plant's machines: Condensers, pumps and their motors, Turbine Bearings, cooling towers, Steam Vents and valves.")
                .pointAt(condenserFace).placeNearTarget().attachKeyFrame();
        scene.idle(100);

        scene.overlay().showControls(condenserFace, Pointing.DOWN, 70).rightClick().whileSneaking().withItem(gauge);
        scene.overlay().showText(80)
                .text("Sneak and right-click a machine with a Machine Gauge to link it. On a Condenser, it reads the whole group.")
                .pointAt(condenserFace).placeNearTarget().attachKeyFrame();
        scene.idle(90);

        scene.world().showSection(util.select().fromTo(0, 1, 4, 3, 3, 5), Direction.DOWN);
        scene.idle(15);
        net.minecraft.nbt.CompoundTag steamIn = machineDial(0, "STEAM", "5200 mB/t", 0.65f, Metered.Scale.LOAD);
        setDials(scene, panelSel, steamIn);
        scene.idle(10);
        scene.overlay().showBigLine(PonderPalette.WHITE, util.vector().topOf(4, 1, 2), util.vector().topOf(1, 1, 4), 120);
        scene.overlay().showText(110)
                .text("Like the other gauges, it reads over Signal Cables: string one from the machine to a Cable Hub, on the reactor's network or on a network of its own.")
                .pointAt(util.vector().topOf(4, 1, 2)).placeNearTarget().attachKeyFrame();
        scene.idle(120);

        scene.overlay().showControls(panelFace, Pointing.DOWN, 60).rightClick();
        scene.idle(10);
        setDials(scene, panelSel, machineDial(0, "COND", "5200 mB/t", 0.65f, Metered.Scale.LOAD));
        scene.idle(20);
        setDials(scene, panelSel, machineDial(0, "COLD", "82%", 0.82f, Metered.Scale.SUPPLY));
        scene.overlay().showText(110)
                .text("Right-click it to step through what the machine shows. A Condenser has steam coming in and condensed, cooling water, warm water, condensed water and steam waiting.")
                .pointAt(panelFace).placeNearTarget();
        scene.idle(60);
        setDials(scene, panelSel, machineDial(0, "WARM", "35%", 0.35f, Metered.Scale.BUILDUP));
        scene.idle(60);

        keypad(scene, keypadSel, 4210, 0, "", SetpointKeypad.HOLDING);
        scene.overlay().showText(100)
                .text("The Setpoint Keypad sets the reactor's steam target from the control room. It reaches the reactor like a Reactor Gauge does.")
                .pointAt(keypadFace).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        scene.overlay().showControls(keypadFace.add(0.15, -0.05, 0), Pointing.DOWN, 40).rightClick();
        keypad(scene, keypadSel, 4210, 0, "5", SetpointKeypad.HOLDING);
        scene.idle(12);
        keypad(scene, keypadSel, 4210, 0, "5000", SetpointKeypad.HOLDING);
        scene.overlay().showText(90)
                .text("The top readouts show the steam made and the target. Type a number on the keys: 000 adds three zeros, and the arrow takes back a digit.")
                .pointAt(keypadFace).placeNearTarget();
        scene.idle(100);

        scene.overlay().showControls(keypadFace.add(-0.3, -0.2, 0), Pointing.DOWN, 40).rightClick();
        keypad(scene, keypadSel, 4210, 5000, "", SetpointKeypad.TRACKING);
        scene.idle(30);
        keypad(scene, keypadSel, 4600, 5000, "", SetpointKeypad.TRACKING);
        scene.overlay().showText(100)
                .text("Press SET to make it the target. While the reactor is Running, the auto rods bring the steam to it, slowly.")
                .colored(PonderPalette.GREEN).pointAt(keypadFace).placeNearTarget().attachKeyFrame();
        scene.idle(50);
        keypad(scene, keypadSel, 4980, 5000, "", SetpointKeypad.TRACKING);
        scene.idle(60);

        scene.overlay().showText(90)
                .text("SET with nothing typed holds the power where it is. RESET clears what you typed.")
                .pointAt(keypadFace).placeNearTarget();
        scene.idle(100);

        scene.overlay().showControls(keypadFace.add(-0.3, -0.2, 0), Pointing.DOWN, 40).rightClick().whileSneaking();
        scene.overlay().showText(110)
                .text("The steam settles within 1 percent of the target. For more precision, type a tolerance in mB/t, down to 10, and sneak-press SET.")
                .pointAt(keypadFace).placeNearTarget().attachKeyFrame();
        scene.idle(120);
    }

    public static void tankLevel(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("tank_level", "Tanks and Copper Pumps");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos tank = util.grid().at(5, 1, 3), transmitter = util.grid().at(5, 2, 2), hub = util.grid().at(3, 1, 1);
        BlockPos board = util.grid().at(1, 2, 4), pump = util.grid().at(3, 1, 3);
        Selection tankSel = util.select().fromTo(5, 1, 3, 5, 3, 3), pumpSel = util.select().fromTo(3, 1, 3, 4, 1, 4), boardSel = util.select().position(board);
        Vec3 face = util.vector().of(5.5, 2.5, 2.7), drawing = util.vector().blockSurface(board, Direction.NORTH).add(0, 0, 0.6);
        tankFill(scene, tank, 0.6f);
        scene.world().showSection(tankSel, Direction.DOWN);
        scene.idle(15);
        scene.world().showSection(util.select().position(transmitter), Direction.SOUTH);
        scene.overlay().showText(100)
                .text("A plain tank has no signals to send. A Level Transmitter reads it for the control room: place it on any side of the tank.")
                .pointAt(face).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        scene.world().showSection(util.select().position(hub), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showBigLine(PonderPalette.WHITE, face, util.vector().centerOf(hub), 90);
        scene.overlay().showText(90)
                .text("It works on anything that holds fluid, from any mod. Run a Signal Cable from it to a Cable Hub.")
                .pointAt(util.vector().topOf(hub)).placeNearTarget();
        scene.idle(100);

        scene.overlay().showControls(face, Pointing.DOWN, 100).rightClick().whileSneaking().withItem(new ItemStack(Criticality.MACHINE_GAUGE_ITEM.get()));
        scene.overlay().showText(130)
                .text("Sneak and right-click the transmitter with a Machine Gauge to link it, or with a Trace Pen for a Mimic Board symbol. It shows the level, the amount and what is inside.")
                .pointAt(face).placeNearTarget().attachKeyFrame();
        scene.idle(140);

        tankSymbol(scene, boardSel, 60);
        scene.world().showSection(util.select().fromTo(0, 1, 4, 2, 3, 5), Direction.DOWN);
        scene.idle(20);
        scene.overlay().showText(110)
                .text("A Tank symbol on a Mimic Board fills and empties with the tank it is linked to.")
                .pointAt(drawing).placeNearTarget().attachKeyFrame();
        for (int full = 55; full >= 20; full -= 5) {
            tankFill(scene, tank, full / 100f);
            tankSymbol(scene, boardSel, full);
            scene.idle(8);
        }
        scene.idle(56);

        scene.world().setKineticSpeed(pumpSel, 64);
        scene.world().showSection(pumpSel, Direction.WEST);
        scene.idle(15);
        scene.overlay().showBigLine(PonderPalette.WHITE, util.vector().topOf(pump), util.vector().centerOf(hub), 100);
        scene.overlay().showText(100)
                .text("Create's Mechanical Pumps need no instrument: string a Signal Cable straight to the pump and link it the same way.")
                .pointAt(util.vector().topOf(pump)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
    }

    private static void tankFill(CreateSceneBuilder scene, BlockPos tank, float full) {
        scene.world().modifyBlockEntity(tank, com.simibubi.create.content.fluids.tank.FluidTankBlockEntity.class, be -> {
            var inside = be.getTankInventory();
            inside.setFluid(new net.neoforged.neoforge.fluids.FluidStack(net.minecraft.world.level.material.Fluids.WATER, Math.round(inside.getCapacity() * full)));
        });
    }

    private static void tankSymbol(CreateSceneBuilder scene, Selection board, int percent) {
        scene.world().modifyBlockEntityNBT(board, MimicBoard.BoardBlockEntity.class, nbt -> {
            MimicBoard.Mark mark = new MimicBoard.Mark(3, 3, MimicBoard.Symbol.TANK, 3);
            mark.link(java.util.List.of(new BlockPos(5, 2, 2)));
            mark.status = MimicLive.ON;
            mark.needle = percent * MimicBoard.Mark.DIAL / 100;
            net.minecraft.nbt.ListTag marks = new net.minecraft.nbt.ListTag(), live = new net.minecraft.nbt.ListTag();
            marks.add(mark.save());
            live.add(mark.saveLive());
            nbt.put("Marks", marks);
            nbt.put("Live", live);
        });
    }

    public static void signalNetwork(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("signal_network", "Wiring the Plant");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos hubA = util.grid().at(1, 1, 3), lever = util.grid().at(1, 2, 3);
        BlockPos hubB = util.grid().at(5, 1, 3), computer = util.grid().at(5, 1, 4);
        scene.world().showSection(util.select().position(hubA), Direction.DOWN);
        scene.world().showSection(util.select().position(hubB), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(100)
                .text("The plant's instruments talk over Signal Cables. Rod Levers reach their drives, and gauges, displays, alarms and Black Boxes read the reactor's computer, only through them.")
                .pointAt(util.vector().topOf(hubA)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(100)
                .text("Every cable runs to a Cable Hub. With a cable in hand, click a hub, then an instrument or another hub: up to 24 blocks a span, one cable per 4 blocks.")
                .pointAt(util.vector().topOf(hubB)).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        scene.world().showSection(util.select().position(lever), Direction.DOWN);
        scene.world().showSection(util.select().position(computer), Direction.NORTH);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("An instrument fixed onto a hub, or next to one, is connected without a cable. Hubs side by side join.")
                .pointAt(util.vector().blockSurface(lever, Direction.WEST)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.overlay().showText(90)
                .text("A reactor joins through the Reactor Data Port in its wall: cables plug straight into it. Levers reach all its drives through it, and unlinked gauges and displays read the reactor they reach. All the Data Ports of one reactor are on the same network.")
                .pointAt(util.vector().topOf(computer)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(80)
                .text("Everything joined is one network, however far it runs: put hubs along the way.")
                .colored(PonderPalette.BLUE).pointAt(util.vector().topOf(hubB)).placeNearTarget();
        scene.idle(90);
        scene.overlay().showText(80)
                .text("Sneak-click a block with a cable to cut every cable from it.")
                .pointAt(util.vector().topOf(hubB)).placeNearTarget();
        scene.idle(90);
    }

    public static void controlRoom(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("control_room", "Controls for the Control Room");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.world().showSection(util.select().fromTo(0, 1, 6, 6, 3, 6), Direction.DOWN);
        scene.world().showSection(util.select().position(6, 1, 5), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("These controls act on the one reactor their Signal Cables reach: wire them to a Cable Hub, or place them on or next to one.")
                .pointAt(util.vector().topOf(6, 1, 5)).placeNearTarget().attachKeyFrame();
        scene.idle(100);

        BlockPos button = util.grid().at(5, 2, 5), panel = util.grid().at(3, 2, 5), terminal = util.grid().at(1, 2, 5), plotter = util.grid().at(3, 1, 2);
        scene.world().showSection(util.select().position(button), Direction.SOUTH);
        scene.idle(15);
        scene.overlay().showText(100)
                .text("The SCRAM Button trips a SCRAM that stands until it is reset. Sneak-right-click to lift its cover, then right-click to press it.")
                .pointAt(util.vector().blockSurface(button, Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(80);
        scene.world().modifyBlock(button, s -> s.setValue(ControlRoom.COVER_OPEN, true), false);
        scene.idle(30);

        BlockPos modes = util.grid().at(3, 3, 5);
        scene.world().showSection(util.select().position(modes), Direction.SOUTH);
        scene.idle(15);
        scene.overlay().showText(100)
                .text("The Mode Panel's buttons select the computer's mode: Shutdown, Startup or Running. The selected one stays in, with its lamp lit.")
                .pointAt(util.vector().blockSurface(modes, Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.world().showSection(util.select().position(panel), Direction.SOUTH);
        scene.idle(15);
        scene.overlay().showText(110)
                .text("The Switch Panel turns automatic rod control and automatic SCRAM on and off, and resets a SCRAM. Look at a control to see what it does.")
                .pointAt(util.vector().blockSurface(panel, Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(120);

        BlockPos annunciator = util.grid().at(5, 3, 5);
        scene.world().showSection(util.select().position(annunciator), Direction.SOUTH);
        scene.idle(15);
        scene.overlay().showText(110)
                .text("An Annunciator Panel names what is wrong. A window that comes on flashes and sounds its own tone until you right-click to acknowledge it.")
                .pointAt(util.vector().blockSurface(annunciator, Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(100)
                .text("Red windows are trips, amber warnings, white status. Panels placed side by side in a rectangle join into one bigger panel, its windows spread out to fit, so they read from across the room. With Create: Power Grid they also watch pump motors and essential breakers.")
                .pointAt(util.vector().blockSurface(annunciator, Direction.NORTH)).placeNearTarget();
        scene.idle(110);
        scene.world().modifyBlock(annunciator, s -> s.setValue(Annunciator.GROUP, Annunciator.Group.REACTOR), false);
        scene.overlay().showControls(util.vector().blockSurface(annunciator, Direction.NORTH), Pointing.DOWN, 90).withItem(com.simibubi.create.AllItems.WRENCH.asStack());
        scene.overlay().showText(110)
                .text("Use a wrench on the name along its top to show one group only: reactor, coolant, or turbine and grid. Panels of different groups stand side by side, and one cable does for all that touch.")
                .pointAt(util.vector().blockSurface(annunciator, Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        BlockPos desk = util.grid().at(5, 1, 3);
        scene.world().showSection(util.select().position(desk), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(110)
                .text("Hang the panel high and work it from Annunciator Controls on the desk: Acknowledge, Master Reset and Silence, for every panel on the same reactor.")
                .pointAt(util.vector().topOf(desk)).placeNearTarget().attachKeyFrame();
        scene.idle(120);

        scene.world().showSection(util.select().position(terminal), Direction.SOUTH);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("Behind the door of a Computer Terminal are all the computer's settings. Right-click to open it, sneak to close it.")
                .pointAt(util.vector().blockSurface(terminal, Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(60);
        scene.world().modifyBlock(terminal, s -> s.setValue(ControlRoom.OPEN, true), false);
        scene.idle(40);

        scene.world().showSection(util.select().position(plotter), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(100)
                .text("A Plotter draws two readings on a creeping paper strip. Right-click picks the red pen's reading, sneak-right-click the blue one's.")
                .pointAt(util.vector().topOf(plotter)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
    }

    /** A made-up core for the panel in the scene: 21 rods, one on automatic, with some selected. */
    private static void rodKeys(CreateSceneBuilder scene, BlockPos panel, int in, int... selected) {
        java.util.List<Integer> columns = new java.util.ArrayList<>();
        for (int x = 0; x < 5; x++)
            for (int z = 0; z < 5; z++) if (x % 4 != 0 || z % 4 != 0) columns.add((x * 2 + 1) * 11 + z * 2 + 1);
        int n = columns.size();
        byte[] inserted = new byte[n], flags = new byte[n];
        for (int i = 0; i < n; i++) inserted[i] = (byte) (i % 5 == 2 ? 0 : 100);
        flags[10] = RodSelect.AUTO;
        inserted[10] = 45;
        for (int i : selected) {
            flags[i] = RodSelect.SELECTED;
            inserted[i] = (byte) in;
        }
        scene.world().modifyBlockEntity(panel, RodSelect.PanelBlockEntity.class, be -> {
            be.keys.reached = be.keys.computer = true;
            be.keys.show(11, columns.stream().mapToInt(i -> i).toArray(), inserted, flags);
        });
    }

    public static void mimicBoard(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("mimic_board", "Drawing the Plant on Mimic Boards");
        scene.scaleSceneView(0.9f);
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(10);
        // The boards face north, so their top left corner is the east one
        BlockPos corner = util.grid().at(5, 3, 4);
        net.minecraft.world.phys.Vec3 middle = util.vector().blockSurface(util.grid().at(3, 2, 4), Direction.NORTH);
        scene.world().showSection(util.select().fromTo(1, 1, 4, 5, 3, 4), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("Place Mimic Boards side by side, all facing the same way: together they are one surface to draw your plant on.")
                .pointAt(middle).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.overlay().showText(80)
                .text("Right-click the air with a Trace Pen to choose what it draws and in which colour.")
                .independent(40).attachKeyFrame();
        scene.idle(90);

        ItemStack pen = new ItemStack(Criticality.TRACE_PEN.get());
        scene.overlay().showControls(mimicPoint(corner, 6, 14), Pointing.DOWN, 20).rightClick().withItem(pen);
        scene.idle(25);
        scene.overlay().showControls(mimicPoint(corner, 20, 6), Pointing.DOWN, 20).rightClick().withItem(pen);
        mimicTrace(scene, corner, net.minecraft.world.item.DyeColor.YELLOW, 6, 14, 6, 6, 20, 6);
        scene.idle(5);
        scene.overlay().showText(110)
                .text("Click one point and then another to draw a trace between them. Each click carries on from the last; click the same point again to let go.")
                .pointAt(mimicPoint(corner, 13, 6)).placeNearTarget().attachKeyFrame();
        scene.idle(60);
        mimicTrace(scene, corner, net.minecraft.world.item.DyeColor.LIGHT_BLUE, 20, 6, 20, 20, 6, 20, 6, 14);
        scene.idle(20);
        mimicTrace(scene, corner, net.minecraft.world.item.DyeColor.RED, 20, 6, 37, 6, 37, 20);
        scene.idle(40);

        mimicSymbol(scene, corner, 6, 14, MimicBoard.Symbol.REACTOR, net.minecraft.world.item.DyeColor.ORANGE, "");
        scene.idle(5);
        mimicSymbol(scene, corner, 13, 6, MimicBoard.Symbol.VALVE, net.minecraft.world.item.DyeColor.YELLOW, "");
        mimicSymbol(scene, corner, 20, 6, MimicBoard.Symbol.TURBINE, net.minecraft.world.item.DyeColor.YELLOW, "");
        scene.idle(5);
        mimicSymbol(scene, corner, 20, 14, MimicBoard.Symbol.CONDENSER, net.minecraft.world.item.DyeColor.LIGHT_BLUE, "");
        mimicSymbol(scene, corner, 13, 20, MimicBoard.Symbol.PUMP, net.minecraft.world.item.DyeColor.LIGHT_BLUE, "");
        scene.idle(5);
        mimicSymbol(scene, corner, 25, 6, MimicBoard.Symbol.GENERATOR, net.minecraft.world.item.DyeColor.RED, "");
        mimicSymbol(scene, corner, 34, 6, MimicBoard.Symbol.BREAKER, net.minecraft.world.item.DyeColor.RED, "");
        mimicSymbol(scene, corner, 37, 13, MimicBoard.Symbol.TRANSFORMER, net.minecraft.world.item.DyeColor.RED, "");
        mimicSymbol(scene, corner, 37, 20, MimicBoard.Symbol.LOAD, net.minecraft.world.item.DyeColor.RED, "");
        scene.overlay().showText(100)
                .text("Symbols stand for the machines. Put them on the traces, and turn one with a wrench.")
                .pointAt(mimicPoint(corner, 25, 6)).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        mimicSymbol(scene, corner, 28, 18, MimicBoard.Symbol.LABEL, net.minecraft.world.item.DyeColor.WHITE, "UNIT 1");
        mimicSymbol(scene, corner, 6, 14, MimicBoard.Symbol.REACTOR, net.minecraft.world.item.DyeColor.ORANGE, "REACTOR");
        scene.overlay().showText(90)
                .text("A label writes a few words on the board, or under the symbol you click.")
                .pointAt(mimicPoint(corner, 28, 18)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.overlay().showControls(mimicPoint(corner, 29, 6), Pointing.DOWN, 30).rightClick()
                .withItem(new ItemStack(Criticality.SWITCH_LEVER_ITEM.get()));
        scene.idle(10);
        scene.addInstruction(s -> {
            if (s.getWorld().getBlockEntity(corner.west(3)) instanceof MimicBoard.BoardBlockEntity board) {
                PanelControls.Slot on = new PanelControls.Slot();
                on.kind = PanelControls.Kind.SWITCH;
                on.position = 1;
                on.state = PanelControls.OK;
                board.controls.slots[3] = on;
            }
            if (s.getWorld().getBlockEntity(corner.west()) instanceof MimicBoard.BoardBlockEntity board) {
                ReactorGauge.Slot dial = new ReactorGauge.Slot();
                dial.reading = ReactorReadings.HEAT;
                dial.state = ReactorGauge.OK;
                dial.title = dial.reading.shortName();
                dial.value = "62%";
                dial.fraction = 0.62f;
                board.gauges.slots[2] = dial;
            }
        });
        scene.overlay().showText(120)
                .text("Gauges, levers, switches, knobs and buttons go right onto the board, four to a block: set a switch or a dial into the line it belongs to.")
                .pointAt(mimicPoint(corner, 29, 6)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        // Every machine linked; the breaker is closed
        mimicLive(scene, corner, MimicLive.ON, 1);
        scene.overlay().showText(110)
                .text("Sneak-right-click a machine with the pen and then right-click its symbol to link them. Signal Cables carry the link, as for a gauge.")
                .pointAt(mimicPoint(corner, 20, 6)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(130)
                .text("A linked machine that runs lights the traces that meet at its symbol. The light goes on along each trace until a machine that stands still, a turbine without steam, a pump that moves nothing, an open breaker or a shut valve.")
                .colored(PonderPalette.GREEN).pointAt(mimicPoint(corner, 13, 6)).placeNearTarget().attachKeyFrame();
        scene.idle(140);
        scene.overlay().showText(90)
                .text("A Load, Motor or Gearbox needs no link: it lights when a live trace reaches it. A River or Sea always has water, so its traces are always live.")
                .colored(PonderPalette.GREEN).pointAt(mimicPoint(corner, 37, 20)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        mimicLive(scene, corner, MimicLive.OFF, 0);
        scene.overlay().showText(110)
                .text("A switch or Speed Lever set to nothing on the board ends it too. Light passes into a trace of another colour only through a linked machine that runs.")
                .colored(PonderPalette.RED).pointAt(mimicPoint(corner, 29, 6)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        mimicLive(scene, corner, MimicLive.ON, 1);
        scene.idle(10);
        scene.addInstruction(s -> {
            for (BlockPos at : BlockPos.betweenClosed(corner, corner.west(4).below(2)))
                if (s.getWorld().getBlockEntity(at) instanceof MimicBoard.BoardBlockEntity board)
                    for (MimicBoard.Mark mark : board.marks) if (mark.symbol == MimicBoard.Symbol.TRANSFORMER) {
                        mark.total = 5;
                        mark.on = 4;
                        board.sync();
                    }
        });
        scene.overlay().showText(130)
                .text("One symbol can stand for a bank: sneak-right-click each machine, then the symbol. Or right-click the symbol with empty hands and tick them. The count turns amber when only some run.")
                .colored(PonderPalette.GREEN).pointAt(mimicPoint(corner, 37, 13)).placeNearTarget().attachKeyFrame();
        scene.idle(140);
        mimicSymbol(scene, corner, METER_X, METER_Y, MimicBoard.Symbol.METER, net.minecraft.world.item.DyeColor.LIGHT_BLUE, "");
        scene.addInstruction(s -> {
            MimicBoard.Spot at = mimicSpot(corner, s.getWorld().getBlockState(corner), METER_X, METER_Y);
            if (s.getWorld().getBlockEntity(at.pos()) instanceof MimicBoard.BoardBlockEntity board && board.at(at.x(), at.y()) instanceof MimicBoard.Mark mark) {
                mark.link(java.util.List.of(corner));
                mark.status = MimicLive.ON;
                mark.lines = java.util.List.of("criticality.meter.speed", "128 RPM");
                mark.needle = MimicBoard.Mark.DIAL / 2;
                board.sync();
            }
        });
        scene.overlay().showText(120)
                .text("A Meter shows one reading of the machine it is linked to, in figures. Link it to a machine, a Speedometer or a Stressometer, and right-click it for the next reading.")
                .pointAt(mimicPoint(corner, METER_X, METER_Y)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        scene.overlay().showControls(mimicPoint(corner, 34, 6), Pointing.DOWN, 40).rightClick().whileSneaking();
        scene.idle(10);
        scene.addInstruction(s -> {
            MimicBoard.Spot at = mimicSpot(corner, s.getWorld().getBlockState(corner), 34, 6);
            if (s.getWorld().getBlockEntity(at.pos()) instanceof MimicBoard.BoardBlockEntity board && board.at(at.x(), at.y()) instanceof MimicBoard.Mark mark) {
                mark.quiet = true;
                board.sync();
            }
        });
        scene.overlay().showText(120)
                .text("Sneak-right-click a linked breaker with empty hands to set it as non-essential: the Annunciator Panel then raises no alarm when it stands open. A pale tag marks it.")
                .pointAt(mimicPoint(corner, 34, 6)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        scene.overlay().showControls(mimicPoint(corner, 13, 20), Pointing.DOWN, 40).rightClick().withItem(pen);
        scene.overlay().showText(120)
                .text("The pen can also move things. Click a symbol, or two corners around a section, then click where it goes: the traces that lead out of it follow.")
                .pointAt(mimicPoint(corner, 13, 18)).placeNearTarget().attachKeyFrame();
        scene.idle(60);
        scene.addInstruction(s -> {
            BlockState state = s.getWorld().getBlockState(corner);
            MimicMove move = MimicMove.plan(s.getWorld(), state, mimicSpot(corner, state, 13, 20), mimicSpot(corner, state, 13, 20), 0, -3);
            if (move != null) move.apply();
        });
        scene.idle(70);
        scene.overlay().showControls(mimicPoint(corner, 37, 8), Pointing.DOWN, 40).rightClick().whileSneaking().withItem(pen);
        scene.idle(10);
        scene.addInstruction(s -> MimicBoard.erase(s.getWorld(), s.getWorld().getBlockState(corner), corner.west(4), mimicPoint(corner, 37, 8)));
        scene.overlay().showText(90)
                .text("Sneak-right-click rubs out a symbol, or a trace up to the next symbol or branch.")
                .pointAt(mimicPoint(corner, 37, 8)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.overlay().showControls(mimicPoint(corner, 25, 6), Pointing.DOWN, 40).rightClick();
        scene.overlay().showText(120)
                .text("Right-click a symbol with empty hands to set from which reading on its machine counts as running, such as a voltage for a Generator. Below that it stays dark.")
                .pointAt(mimicPoint(corner, 25, 6)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        scene.overlay().showControls(mimicPoint(corner, 6, 9), Pointing.DOWN, 40).rightClick().withItem(pen);
        scene.overlay().showText(140)
                .text("Edit traces, in the pen's menu, works on single pieces: click a straight piece and then where it goes, or sneak and hold right-click to rub out step by step. Undo takes back the last change.")
                .pointAt(mimicPoint(corner, 6, 9)).placeNearTarget().attachKeyFrame();
        scene.idle(60);
        scene.addInstruction(s -> {
            BlockState state = s.getWorld().getBlockState(corner);
            MimicEdit piece = MimicEdit.plan(s.getWorld(), state, mimicSpot(corner, state, 6, 8), mimicSpot(corner, state, 6, 9), mimicSpot(corner, state, 3, 9));
            if (piece != null) piece.apply();
        });
        scene.idle(90);
        // A second board in the corner block, against the other wall
        net.minecraft.world.phys.Vec3 turn = util.vector().blockSurface(util.grid().at(1, 2, 4), Direction.WEST);
        scene.overlay().showControls(turn, Pointing.DOWN, 40).rightClick().withItem(new ItemStack(Criticality.MIMIC_BOARD_ITEM.get()));
        scene.idle(10);
        for (int y = 1; y <= 3; y++) scene.world().modifyBlock(util.grid().at(1, y, 4), s -> s.setValue(MimicBoard.BoardBlock.CORNER, MimicBoard.Corner.RIGHT), false);
        scene.overlay().showText(130)
                .text("In an inside corner, place another board against the other wall, in the same block: the board then lines both walls, and traces run on round the corner. Breaking it takes off the face you look at.")
                .pointAt(turn).placeNearTarget().attachKeyFrame();
        scene.idle(140);
    }

    public static void customAnnunciator(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("custom_annunciator", "Alarms of Your Own");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.world().showSection(util.select().fromTo(1, 1, 5, 5, 3, 5), Direction.DOWN);
        scene.idle(15);
        // Seen from the front, the one further west is on the right
        BlockPos left = util.grid().at(4, 3, 4), right = util.grid().at(3, 3, 4), hub = util.grid().at(1, 1, 4), controls = util.grid().at(3, 1, 2);
        // Below the panels, so the words do not cover them
        net.minecraft.world.phys.Vec3 under = util.vector().blockSurface(left.below(), Direction.NORTH);
        scene.world().showSection(util.select().fromTo(right, left), Direction.SOUTH);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("A Custom Annunciator has eight blank windows for alarms of your own. Panels side by side work as one.")
                .pointAt(under).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.world().showSection(util.select().position(hub), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showText(100)
                .text("Run a Signal Cable from it to a Cable Hub of your plant, or put it beside a Mimic Board that has one. Then right-click a blank window to set it up.")
                .pointAt(util.vector().centerOf(hub)).placeNearTarget().attachKeyFrame();
        scene.idle(40);
        scene.overlay().showControls(util.vector().blockSurface(left, Direction.NORTH), Pointing.DOWN, 50).rightClick();
        scene.idle(70);
        customWindow(scene, left, 0, "LIGHTS", "BKR OPEN", 1, false, Annunciator.OFF);
        customWindow(scene, left, 2, "FEED PUMP", "STOPPED", 0, false, Annunciator.OFF);
        customWindow(scene, right, 0, "GEN 1", "RUNNING", 3, true, Annunciator.OFF);
        customWindow(scene, right, 2, "GEN 2", "RUNNING", 3, true, Annunciator.OFF);
        customWindow(scene, right, 4, "TANK", "FULL", 4, true, Annunciator.OFF);
        scene.overlay().showText(120)
                .text("Write its words, pick a colour and a tone, choose what lights it, and tick the machines it watches. They go by the names on your Mimic Board.")
                .pointAt(under).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        customWindow(scene, left, 0, "LIGHTS", "BKR OPEN", 1, false, Annunciator.NEW);
        scene.overlay().showText(120)
                .text("An alarm window flashes and sounds until you right-click the panel. One window can watch several machines, such as every breaker of the lights.")
                .colored(PonderPalette.RED).pointAt(under).placeNearTarget().attachKeyFrame();
        scene.idle(80);
        scene.overlay().showControls(util.vector().blockSurface(left, Direction.NORTH), Pointing.DOWN, 40).rightClick();
        scene.idle(10);
        customWindow(scene, left, 0, "LIGHTS", "BKR OPEN", 1, false, Annunciator.LIT);
        scene.idle(40);
        customWindow(scene, right, 0, "GEN 1", "RUNNING", 3, true, Annunciator.LIT);
        customWindow(scene, right, 2, "GEN 2", "RUNNING", 3, true, Annunciator.LIT);
        scene.overlay().showText(90)
                .text("A status window only lights while its condition holds. It makes no sound and needs no reset.")
                .colored(PonderPalette.GREEN).pointAt(util.vector().blockSurface(right.below(), Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.world().showSection(util.select().position(controls), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showText(100)
                .text("Use a wrench to change a window. Annunciator Controls on the same cables work these panels too.")
                .pointAt(util.vector().topOf(controls)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
    }

    /** Letters a window of a Custom Annunciator in the scene and sets how it stands. */
    private static void customWindow(CreateSceneBuilder scene, BlockPos panel, int index, String top, String bottom, int colour, boolean status, byte state) {
        scene.addInstruction(s -> {
            if (!(s.getWorld().getBlockEntity(panel) instanceof CustomAnnunciator.PanelBlockEntity be)) return;
            CustomAnnunciator.Window w = be.windows[index];
            w.top = top;
            w.bottom = bottom;
            w.colour = colour;
            w.status = status;
            w.state = state;
            w.links = new java.util.ArrayList<>(java.util.List.of(panel));
            be.revision++;
        });
    }

    /** A Chart Recorder and a Drum Gauge on a wall, following a tank that fills past its limit. */
    public static void recorders(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("recorders", "Charts and Drums");
        scene.configureBasePlate(0, 0, 4);
        scene.scaleSceneView(1.3f);
        scene.showBasePlate();
        scene.world().showSection(util.select().fromTo(0, 1, 3, 3, 2, 3), Direction.DOWN);
        scene.idle(15);
        BlockPos chart = util.grid().at(3, 2, 2), drums = util.grid().at(2, 2, 2), hub = util.grid().at(0, 1, 2);
        net.minecraft.world.phys.Vec3 under = util.vector().blockSurface(chart.below(), Direction.NORTH);
        scene.world().showSection(util.select().fromTo(drums, chart), Direction.SOUTH);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("A Chart Recorder draws one reading on moving paper. A Drum Gauge rolls three scales behind their windows.")
                .pointAt(under).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.world().showSection(util.select().position(hub), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showText(90)
                .text("String a Signal Cable from one of them to a Cable Hub of your plant. Those side by side share it, and beside a Mimic Board they use the cable of the board.")
                .pointAt(util.vector().centerOf(hub)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.overlay().showControls(util.vector().blockSurface(chart, Direction.NORTH), Pointing.DOWN, 50).rightClick();
        scene.overlay().showText(110)
                .text("Right-click one, or a single drum, to pick a machine and the reading. You can also write where normal starts and ends.")
                .pointAt(under).placeNearTarget().attachKeyFrame();
        scene.idle(60);
        chartShows(scene, chart, 0);
        drumsShow(scene, drums, 42);
        scene.idle(60);
        scene.overlay().showText(100)
                .text("The normal range is green and all past it red. The scale fits itself to the reading, unless you write its ends.")
                .colored(PonderPalette.GREEN).pointAt(under).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(130)
                .text("Past a limit the pen draws in red and the lamp blinks. The paper shows the last 4 minutes, 16 minutes or hour, as you choose, and is kept when you leave.")
                .colored(PonderPalette.RED).pointAt(under).placeNearTarget().attachKeyFrame();
        for (int i = 1; i <= 26; i++) {
            chartShows(scene, chart, i);
            drumsShow(scene, drums, 42 + i * 2);
            scene.idle(4);
        }
        scene.idle(40);
    }

    public static void logRecorder(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("log_recorder", "Who Did What, and When");
        scene.configureBasePlate(0, 0, 4);
        scene.scaleSceneView(1.3f);
        scene.showBasePlate();
        scene.world().showSection(util.select().fromTo(0, 1, 3, 3, 2, 3), Direction.DOWN);
        scene.idle(15);
        BlockPos log = util.grid().at(3, 2, 2), panel = util.grid().at(1, 2, 2), hub = util.grid().at(0, 1, 2);
        net.minecraft.world.phys.Vec3 under = util.vector().blockSurface(log.below(), Direction.NORTH);
        scene.world().modifyBlockEntity(log, LogRecorder.PanelBlockEntity.class, be -> be.wired = true);
        scene.world().modifyBlockEntity(panel, PanelControls.PanelBlockEntity.class, be -> {
            PanelControls.Slot lever = new PanelControls.Slot();
            lever.kind = PanelControls.Kind.SWITCH;
            be.slots[0] = lever;
        });
        scene.world().showSection(util.select().position(log), Direction.SOUTH);
        scene.world().showSection(util.select().fromTo(hub, panel), Direction.SOUTH);
        scene.idle(15);
        scene.overlay().showText(100)
                .text("A Log Recorder prints what happens in your plant. Connect it by Signal Cable, or set it beside a Mimic Board that has one.")
                .pointAt(under).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showControls(util.vector().blockSurface(panel, Direction.NORTH), Pointing.DOWN, 40).rightClick();
        logShows(scene, log, LogRecorder.Kind.ACTION, "Hall127", "Feed Pump 1", "ON");
        scene.overlay().showText(100)
                .text("Every control a player works is printed in blue, with the time and their name: levers, switches, valves, rods and the settings of the reactor.")
                .colored(PonderPalette.BLUE).pointAt(under).placeNearTarget().attachKeyFrame();
        scene.idle(50);
        logShows(scene, log, LogRecorder.Kind.ACTION, "Hall127", "Reactor mode", "Running");
        scene.idle(60);
        scene.overlay().showText(100)
                .text("Alarms are red, when they come and when they clear. Trips, SCRAMs and breakers are black.")
                .colored(PonderPalette.RED).pointAt(under).placeNearTarget().attachKeyFrame();
        logShows(scene, log, LogRecorder.Kind.ALARM, "", "ALARM", "RX PRESS HIGH");
        scene.idle(30);
        logShows(scene, log, LogRecorder.Kind.EVENT, "", "Reactor", "SCRAM: pressure too high");
        scene.idle(30);
        logShows(scene, log, LogRecorder.Kind.EVENT, "", "Turbine 1", "TRIP: reactor SCRAM");
        scene.idle(50);
        scene.overlay().showControls(util.vector().blockSurface(log, Direction.NORTH), Pointing.DOWN, 60).rightClick();
        scene.overlay().showText(110)
                .text("Right-click it to read the last 500 lines. With a sheet of paper on you, Tear Off gives you a Printout to keep or to show.")
                .pointAt(under).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(100)
                .text("If it is destroyed, it drops a Printout of its last lines, which does not burn.")
                .pointAt(under).placeNearTarget().attachKeyFrame();
        scene.idle(110);
    }

    private static void logShows(CreateSceneBuilder scene, BlockPos at, LogRecorder.Kind kind, String who, String what, String detail) {
        scene.world().modifyBlockEntity(at, LogRecorder.PanelBlockEntity.class, be -> {
            be.lines.add(new LogRecorder.Line(be.count, 8532 + be.count * 9L, kind, who, Component.literal(what), null, Component.literal(detail)));
            be.count++;
            be.revision++;
        });
    }

    /** Draws a made-up tank level on the chart in the scene, moved on by so many samples. */
    private static void chartShows(CreateSceneBuilder scene, BlockPos at, int moved) {
        scene.world().modifyBlockEntity(at, Recorder.PanelBlockEntity.class, be -> {
            for (int i = 0; i < Recorder.SAMPLES; i++) {
                int n = i + moved;
                be.trace[i] = n < 18 ? Float.NaN : Math.min(94f, 46f + 13f * (float) Math.sin(n * 0.11) + Math.max(0, n - 88) * 1.6f);
            }
            be.count = moved;
            Recorder.Channel c = made(at, "Feed Tank", "criticality.meter.tank_level", be.trace[Recorder.SAMPLES - 1], "%", 25, 75);
            c.shown = be.channels[0].shown;
            be.channels[0] = c;
        });
    }

    private static void drumsShow(CreateSceneBuilder scene, BlockPos at, float load) {
        scene.world().modifyBlockEntity(at, Recorder.PanelBlockEntity.class, be -> {
            Recorder.Channel[] all = {made(at, "Pump Speed", "criticality.meter.speed", 128, " RPM", 60, Float.NaN),
                    made(at, "Motor Load", "criticality.meter.motor_load", load, "%", Float.NaN, 85), made(at, "Steam Flow", "criticality.meter.turbine_steam", 3100 + load * 10, " mB/t", 2000, 4500)};
            for (int i = 0; i < all.length; i++) {
                all[i].shown = be.channels[i].shown;
                be.channels[i] = all[i];
            }
        });
    }

    private static Recorder.Channel made(BlockPos link, String name, String meter, float now, String unit, float low, float high) {
        Recorder.Channel c = new Recorder.Channel();
        c.link = link;
        c.name = name;
        c.meter = meter;
        c.now = c.most = now;
        c.value = Math.round(now) + unit;
        c.percent = unit.equals("%");
        c.low = low;
        c.high = high;
        c.signal = true;
        return c;
    }

    public static void controlDesk(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("control_desk", "Working Controls at a Desk");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(10);
        BlockPos left = util.grid().at(4, 1, 3);
        BlockState desk = Criticality.CONTROL_DESK.get().defaultBlockState();
        for (int i = 0; i < 3; i++) {
            scene.world().showSection(util.select().position(left.west(i)), Direction.DOWN);
            scene.idle(5);
        }
        scene.idle(10);
        scene.overlay().showText(100)
                .text("Control Desks stand on the floor and lean their top back, so what is on it faces you. Side by side they are one surface.")
                .pointAt(mimicSpot(left, desk, 12, 4).at(desk)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        PanelControls.Kind[] kinds = {PanelControls.Kind.SPEED_LEVER, PanelControls.Kind.SPEED_LEVER, PanelControls.Kind.SWITCH, PanelControls.Kind.SWITCH,
                PanelControls.Kind.KNOB, PanelControls.Kind.BUTTON};
        scene.overlay().showControls(mimicSpot(left, desk, 2, 5).at(desk), Pointing.DOWN, 50).rightClick()
                .withItem(new ItemStack(Criticality.SPEED_LEVER_ITEM.get()));
        for (int i = 0; i < kinds.length; i++) {
            int n = i;
            scene.idle(6);
            scene.addInstruction(s -> {
                if (!(s.getWorld().getBlockEntity(left.west(n / 2)) instanceof MimicBoard.BoardBlockEntity be)) return;
                PanelControls.Slot control = new PanelControls.Slot();
                control.kind = kinds[n];
                control.position = n == 0 ? 10 : n == 1 ? 5 : n == 2 ? 1 : 0;
                control.state = PanelControls.OK;
                be.controls.slots[2 + n % 2] = control;
            });
        }
        scene.overlay().showText(90)
                .text("Set levers, switches, knobs, buttons and gauges into the top, four to a desk.")
                .pointAt(mimicSpot(left, desk, 10, 5).at(desk)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        mimicTrace(scene, left, net.minecraft.world.item.DyeColor.RED, 2, 1, 10, 1, 10, 5);
        mimicTrace(scene, left, net.minecraft.world.item.DyeColor.YELLOW, 14, 5, 14, 1, 21, 1);
        mimicSymbol(scene, left, 5, 1, MimicBoard.Symbol.GENERATOR, net.minecraft.world.item.DyeColor.RED, "");
        mimicSymbol(scene, left, 18, 1, MimicBoard.Symbol.PUMP, net.minecraft.world.item.DyeColor.YELLOW, "");
        scene.overlay().showControls(mimicSpot(left, desk, 10, 1).at(desk), Pointing.DOWN, 50).rightClick()
                .withItem(new ItemStack(Criticality.TRACE_PEN.get()));
        scene.overlay().showText(100)
                .text("A Trace Pen draws on desks as it does on Mimic Boards: a switch can sit in the line it belongs to.")
                .pointAt(mimicSpot(left, desk, 10, 2).at(desk)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(80)
                .text("One Signal Cable to any desk of the row serves everything on it.")
                .pointAt(mimicSpot(left, desk, 21, 4).at(desk)).placeNearTarget().attachKeyFrame();
        scene.idle(90);
        scene.world().showSection(util.select().fromTo(2, 2, 3, 4, 3, 3), Direction.DOWN);
        scene.idle(20);
        BlockPos top = left.above(2);
        mimicTrace(scene, top, net.minecraft.world.item.DyeColor.CYAN, 4, 6, 12, 6, 12, 19);
        mimicSymbol(scene, top, 4, 6, MimicBoard.Symbol.PUMP, net.minecraft.world.item.DyeColor.CYAN, "");
        scene.overlay().showText(110)
                .text("Right under a wall of Mimic Boards facing the same way, desks join it: traces run on from the board down onto the desk.")
                .pointAt(mimicPoint(top, 12, 13)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        // A second row along the west side, and a desk in the corner where the rows meet
        BlockState side = desk.setValue(ControlDesk.DeskBlock.FACING, Direction.EAST);
        for (int z = 2; z >= 0; z--) {
            scene.world().setBlock(util.grid().at(1, 1, z), side, false);
            scene.world().showSection(util.select().position(1, 1, z), Direction.DOWN);
            scene.idle(4);
        }
        BlockPos turn = util.grid().at(1, 1, 3);
        BlockState corner = desk.setValue(MimicBoard.BoardBlock.CORNER, MimicBoard.Corner.RIGHT);
        scene.world().setBlock(turn, corner, false);
        scene.world().showSection(util.select().position(turn), Direction.DOWN);
        scene.idle(15);
        scene.addInstruction(s -> {
            BlockState first = MimicBoard.plain(s.getWorld().getBlockState(turn)), second = MimicBoard.second(s.getWorld().getBlockState(turn));
            MimicBoard.Round round = MimicBoard.round(s.getWorld(), first, new MimicBoard.Spot(left, 4, 2), second, new MimicBoard.Spot(turn.north(2), 3, 2));
            if (round == null) return;
            MimicBoard.draw(s.getWorld(), round.from(), round.first(), net.minecraft.world.item.DyeColor.ORANGE.getId() + 1);
            MimicBoard.draw(s.getWorld(), round.to(), round.then(), net.minecraft.world.item.DyeColor.ORANGE.getId() + 1);
        });
        scene.idle(10);
        scene.overlay().showText(110)
                .text("A desk put where two rows meet turns the corner: traces run round it, from one row on to the other.")
                .pointAt(Vec3.atCenterOf(turn).add(0, 0.1, 0)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
    }

    public static void deskPanels(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("desk_panels", "Panels on Desks and Boards");
        scene.configureBasePlate(0, 0, 7);
        // The panels are small: come closer to the row of desks
        scene.scaleSceneView(1.7f);
        scene.showBasePlate();
        scene.idle(10);
        BlockPos left = util.grid().at(4, 1, 3);
        BlockState desk = Criticality.CONTROL_DESK.get().defaultBlockState();
        for (int i = 0; i < 3; i++) {
            scene.world().showSection(util.select().position(left.west(i)), Direction.DOWN);
            scene.idle(5);
        }
        scene.idle(10);
        // A whole top: Rod Select Panel
        scene.overlay().showControls(mimicSpot(left, desk, 4, 4).at(desk), Pointing.DOWN, 40).rightClick()
                .withItem(new ItemStack(Criticality.ROD_SELECT_PANEL_ITEM.get()));
        scene.idle(10);
        deskPanel(scene, left, FacePanel.Kind.SELECT, 0);
        scene.overlay().showText(110)
                .text("Rod Motion Controls, a Rod Select Panel, a Setpoint Keypad or a Source Range Monitor can lie over a whole desk top: right-click the desk with one.")
                .pointAt(mimicSpot(left, desk, 4, 4).at(desk)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        // Halves: Mode Panel on top, Annunciator Controls below
        scene.overlay().showControls(mimicSpot(left, desk, 12, 2).at(desk), Pointing.DOWN, 40).rightClick()
                .withItem(new ItemStack(Criticality.MODE_PANEL_ITEM.get()));
        scene.idle(10);
        deskPanel(scene, left.west(), FacePanel.Kind.MODES, 0);
        scene.idle(20);
        scene.overlay().showControls(mimicSpot(left, desk, 12, 6).at(desk), Pointing.DOWN, 40).rightClick()
                .withItem(new ItemStack(Criticality.ANNUNCIATOR_CONTROLS_ITEM.get()));
        scene.idle(10);
        deskPanel(scene, left.west(), FacePanel.Kind.ANNUNCIATOR_CONTROLS, 1);
        scene.overlay().showText(110)
                .text("A Mode Panel, a Switch Panel or Annunciator Controls take half a top: the upper or the lower half, whichever you click.")
                .pointAt(mimicSpot(left, desk, 12, 4).at(desk)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        // Quarters: two Rod Levers beside a switch and a SCRAM Button
        scene.overlay().showControls(mimicSpot(left, desk, 18, 2).at(desk), Pointing.DOWN, 40).rightClick()
                .withItem(new ItemStack(Criticality.ROD_LEVER_ITEM.get()));
        scene.idle(10);
        deskPanel(scene, left.west(2), FacePanel.Kind.ROD_LEVER, 0);
        scene.idle(6);
        deskPanel(scene, left.west(2), FacePanel.Kind.ROD_LEVER, 1);
        scene.idle(6);
        scene.addInstruction(s -> {
            if (!(s.getWorld().getBlockEntity(left.west(2)) instanceof MimicBoard.BoardBlockEntity be)) return;
            PanelControls.Slot sw = new PanelControls.Slot();
            sw.kind = PanelControls.Kind.SWITCH;
            sw.position = 1;
            sw.state = PanelControls.OK;
            be.controls.slots[2] = sw;
            PanelControls.Slot scram = new PanelControls.Slot();
            scram.kind = PanelControls.Kind.SCRAM;
            scram.state = PanelControls.OK;
            be.controls.slots[3] = scram;
        });
        scene.overlay().showText(110)
                .text("A Rod Lever takes one quarter, so up to four fit on a top, beside levers, switches, buttons and gauges.")
                .pointAt(mimicSpot(left, desk, 18, 2).at(desk)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(100)
                .text("Each works as it does as a block of its own, over the Signal Cable of the desk or of any desk in its row. Mimic Boards take them all the same way.")
                .pointAt(mimicSpot(left, desk, 12, 4).at(desk)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        // Taking one off
        scene.overlay().showControls(mimicSpot(left, desk, 12, 6).at(desk), Pointing.DOWN, 40).leftClick();
        scene.idle(10);
        scene.addInstruction(s -> {
            if (s.getWorld().getBlockEntity(left.west()) instanceof MimicBoard.BoardBlockEntity be) be.halves[1] = null;
        });
        scene.overlay().showText(100)
                .text("Breaking a desk while looking at something on it takes off only that, as an item. The desk stays.")
                .pointAt(mimicSpot(left, desk, 12, 6).at(desk)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
    }

    /** Lays a panel of this kind on a desk: over the whole top, a half (0 top, 1 bottom) or a quarter. */
    private static void deskPanel(CreateSceneBuilder scene, BlockPos at, FacePanel.Kind kind, int where) {
        scene.addInstruction(s -> {
            if (!(s.getWorld().getBlockEntity(at) instanceof MimicBoard.BoardBlockEntity be)) return;
            FacePanel panel = kind.create();
            if (kind.half()) {
                panel.row = where;
                be.halves[where] = panel;
            } else if (kind.quarter()) {
                panel.quarter = where;
                be.quarters[where] = panel;
            } else be.panel = panel;
        });
    }

    /** A point of the scene's boards, counted right and down from the top left one. */
    private static MimicBoard.Spot mimicSpot(BlockPos corner, BlockState state, int x, int y) {
        return new MimicBoard.Spot(corner, 0, 0).move(state, x, y);
    }

    private static net.minecraft.world.phys.Vec3 mimicPoint(BlockPos corner, int x, int y) {
        BlockState state = Criticality.MIMIC_BOARD.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock.FACE, net.minecraft.world.level.block.state.properties.AttachFace.WALL)
                .setValue(net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock.FACING, Direction.NORTH);
        return mimicSpot(corner, state, x, y).at(state);
    }

    /** Draws a trace through the points given as x, y, x, y and so on. */
    private static void mimicTrace(CreateSceneBuilder scene, BlockPos corner, net.minecraft.world.item.DyeColor colour, int... points) {
        scene.addInstruction(s -> {
            BlockState state = s.getWorld().getBlockState(corner);
            for (int i = 0; i + 3 < points.length; i += 2) {
                java.util.List<MimicBoard.Stretch> route = MimicBoard.route(s.getWorld(), state, mimicSpot(corner, state, points[i], points[i + 1]),
                        mimicSpot(corner, state, points[i + 2], points[i + 3]));
                if (route != null) MimicBoard.draw(s.getWorld(), state, route, colour.getId() + 1);
            }
        });
    }

    private static final int METER_X = 29, METER_Y = 12;

    /** Links the scene's symbols to machines that run, the transformer's as given, and sets its switch. */
    private static void mimicLive(CreateSceneBuilder scene, BlockPos corner, byte transformer, int switched) {
        scene.addInstruction(s -> {
            for (BlockPos at : BlockPos.betweenClosed(corner, corner.west(4).below(2)))
                if (s.getWorld().getBlockEntity(at) instanceof MimicBoard.BoardBlockEntity board) {
                    for (MimicBoard.Mark mark : board.marks) {
                        if (mark.symbol == MimicBoard.Symbol.LABEL || mark.symbol.driven) continue;
                        mark.link = corner;
                        mark.status = mark.symbol == MimicBoard.Symbol.TRANSFORMER ? transformer : MimicLive.ON;
                    }
                    for (PanelControls.Slot slot : board.controls.slots) if (slot != null) slot.position = switched;
                    board.sync();
                }
        });
    }

    private static void mimicSymbol(CreateSceneBuilder scene, BlockPos corner, int x, int y, MimicBoard.Symbol symbol,
                                    net.minecraft.world.item.DyeColor colour, String text) {
        scene.addInstruction(s -> {
            BlockState state = s.getWorld().getBlockState(corner);
            MimicBoard.place(s.getWorld(), state, mimicSpot(corner, state, x, y), symbol, colour.getId(), text, null);
        });
    }

    public static void rodSelect(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("rod_select", "Selecting and Moving Single Rods");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.world().showSection(util.select().fromTo(1, 1, 3, 5, 1, 5), Direction.DOWN);
        scene.idle(10);
        // The top left block of the panel, as seen by someone at the desk
        BlockPos first = util.grid().at(3, 2, 4), controls = util.grid().at(4, 2, 3);
        net.minecraft.world.phys.Vec3 middle = util.vector().of(2.5, 2.25, 4);
        rodKeys(scene, first, 100);
        scene.world().showSection(util.select().fromTo(1, 2, 3, 3, 2, 4), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(110)
                .text("A Rod Select Panel has a key for every control rod of the reactor its Signal Cables reach, laid out like the core. The reactor needs a Reactor Computer.")
                .pointAt(middle).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.overlay().showText(90)
                .text("Panels placed side by side in a rectangle join into one, with bigger keys. Use more of them for a bigger core.")
                .pointAt(middle).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.overlay().showText(110)
                .text("The lamp over a key is green with the rod all the way in, red all the way out, and amber in between. Rods the computer drives have a red key and cannot be selected.")
                .pointAt(middle).placeNearTarget();
        scene.idle(120);
        rodKeys(scene, first, 100, 5);
        scene.idle(10);
        rodKeys(scene, first, 100, 5, 15);
        scene.overlay().showText(90)
                .text("Right-click a key to select its rod, and again to let it go. Up to four can be selected at once.")
                .colored(PonderPalette.GREEN).pointAt(middle).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.world().showSection(util.select().position(controls), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(100)
                .text("Rod Motion Controls move the selected rods. Hold right-click on Raise or Lower to keep them moving, or tap to nudge them.")
                .pointAt(util.vector().topOf(controls)).placeNearTarget().attachKeyFrame();
        scene.idle(30);
        scene.world().modifyBlockEntity(controls, RodSelect.MotionBlockEntity.class, be -> be.motion.pressed = 0);
        for (int in = 95; in >= 40; in -= 5) {
            rodKeys(scene, first, in, 5, 15);
            scene.idle(5);
        }
        scene.world().modifyBlockEntity(controls, RodSelect.MotionBlockEntity.class, be -> be.motion.pressed = -1);
        scene.idle(20);
        scene.overlay().showText(110)
                .text("The drives still need their Hold signal, and a SCRAM drops every rod as usual. Keep Control Rod Levers for moving many rods together.")
                .colored(PonderPalette.RED).pointAt(util.vector().topOf(controls)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
    }

    public static void tripBreaker(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("trip_breaker", "The Reactor Trip Breaker");
        scene.scaleSceneView(0.8f);
        scene.configureBasePlate(0, 0, 9);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos drive = util.grid().at(6, 6, 3), breaker = util.grid().at(1, 2, 3);
        Vec3 driveTop = util.vector().blockSurface(drive, Direction.UP);
        Vec3 face = util.vector().blockSurface(breaker, Direction.NORTH).add(0, 0, 0.4);
        BlockState open = Criticality.TRIP_BREAKER.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock.FACE,
                        net.minecraft.world.level.block.state.properties.AttachFace.WALL)
                .setValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING, Direction.NORTH);
        scene.world().setBlock(breaker, open, false);
        scene.world().setBlock(util.grid().at(2, 2, 3), Blocks.AIR.defaultBlockState(), false);

        scene.world().showSection(util.select().fromTo(4, 1, 1, 8, 6, 5), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("A Control Rod Drive holds its rods only while it gets a Hold signal. Lose it, and they fall in: a SCRAM.")
                .pointAt(driveTop).placeNearTarget().attachKeyFrame();
        scene.idle(100);

        scene.world().showSection(util.select().fromTo(0, 1, 3, 2, 3, 4), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(100)
                .text("In a real plant the rods' electromagnets are fed through trip breakers. Wire a Reactor Trip Breaker by Signal Cable to the reactor's Data Port: it holds every drive of that reactor directly, however far, with no frequency.")
                .pointAt(face).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(90)
                .text("Breakers are wired in series. While a reactor has any, its rods hold only while all of them are closed, whatever hold signal the drives get.")
                .pointAt(face).placeNearTarget();
        scene.idle(100);

        scene.overlay().showControls(face, Pointing.DOWN, 40).rightClick();
        scene.idle(30);
        scene.world().modifyBlock(breaker, st -> st.setValue(TripBreaker.CLOSED, true), false);
        scene.overlay().showText(90)
                .text("Right-click to close it: it winds its spring for a second, then slams shut. The green lamp shows it holding the rods.")
                .pointAt(face).placeNearTarget().attachKeyFrame();
        scene.idle(100);

        scene.world().modifyBlock(breaker, st -> st.setValue(TripBreaker.CLOSED, false), false);
        scene.overlay().showText(110)
                .text("Any SCRAM on the reactor its cables reach trips it open at once: the SCRAM Button, the computer's automatic SCRAM, anything. A redstone pulse or a sneak-right-click trips it, and a SCRAM with it.")
                .pointAt(face).placeNearTarget().attachKeyFrame().colored(PonderPalette.RED);
        scene.idle(120);
        scene.overlay().showText(100)
                .text("Open, it stays open. It can only be closed again once the SCRAM is reset. While it stands open, an annunciator shows TRIP BKR OPEN.")
                .pointAt(face).placeNearTarget();
        scene.idle(110);
    }

    public static void panelControls(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("panel_controls", "Panel Controls");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos hubA = util.grid().at(1, 1, 3), panel = util.grid().at(1, 1, 2);
        BlockPos hubB = util.grid().at(5, 1, 3), relay = util.grid().at(5, 1, 2), lamp = util.grid().at(6, 1, 2);
        scene.world().setBlock(util.grid().at(1, 2, 3), Blocks.AIR.defaultBlockState(), false);
        scene.world().setBlock(util.grid().at(5, 1, 4), Blocks.AIR.defaultBlockState(), false);
        scene.world().setBlock(panel, Criticality.CONTROL_PANEL.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock.FACE,
                        net.minecraft.world.level.block.state.properties.AttachFace.WALL)
                .setValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING, Direction.NORTH), false);
        scene.world().setBlock(relay, Criticality.PANEL_RELAY.get().defaultBlockState(), false);
        scene.world().setBlock(lamp, Blocks.REDSTONE_LAMP.defaultBlockState(), false);
        java.util.function.IntConsumer controls = on -> scene.world().modifyBlockEntityNBT(util.select().position(panel),
                PanelControls.PanelBlockEntity.class, nbt -> {
                    net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
                    int[][] slots = {{0, 2, -1}, {1, on, -1}, {2, 0, -1}, {3, 0, 14}};
                    for (int i = 0; i < 4; i++) {
                        net.minecraft.nbt.CompoundTag one = new net.minecraft.nbt.CompoundTag();
                        one.putInt("Index", i);
                        one.putInt("Kind", slots[i][0]);
                        one.putInt("Position", slots[i][1]);
                        one.putInt("Paint", slots[i][2]);
                        one.putInt("State", PanelControls.OK);
                        list.add(one);
                    }
                    nbt.put("Controls", list);
                });
        controls.accept(0);

        scene.world().showSection(util.select().position(hubA), Direction.DOWN);
        scene.world().showSection(util.select().position(panel), Direction.SOUTH);
        scene.idle(15);
        Vec3 face = util.vector().blockSurface(panel, Direction.NORTH).add(0, 0, 0.4);
        scene.overlay().showText(100)
                .text("Panel controls work the plant from the control room: a Speed Lever, a Switch Lever, a Control Knob and a Push Button. Four fit on one block face, like gauges.")
                .pointAt(face).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        scene.world().showSection(util.select().position(hubB), Direction.DOWN);
        scene.world().showSection(util.select().fromTo(relay, lamp), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(110)
                .text("Sneak-right-click what it should work with the control in hand: Industrial Valves, pumps, Steam Vents or Panel Relays, as many as you like up to 32. Then place it anywhere a Signal Cable network joins them.")
                .pointAt(util.vector().topOf(relay)).placeNearTarget().attachKeyFrame();
        scene.idle(120);

        Vec3 switchAt = face.add(-0.25, 0.25, 0);
        scene.overlay().showControls(switchAt, Pointing.DOWN, 30).rightClick();
        scene.idle(10);
        controls.accept(1);
        scene.world().modifyBlock(relay, st -> st.setValue(PanelRelay.POWERED, true), false);
        scene.world().modifyBlock(lamp, st -> st.setValue(net.minecraft.world.level.block.RedstoneLampBlock.LIT, true), false);
        scene.overlay().showText(110)
                .text("The Panel Relay turns a control into redstone on every side, to work anything: clutches, gearshifts, doors. A wrench gives it a Create link frequency too.")
                .pointAt(util.vector().topOf(relay)).placeNearTarget().attachKeyFrame();
        scene.idle(120);

        scene.overlay().showText(120)
                .text("Speed Lever: right-click up a notch, sneak down; 0 to 100 percent. Switch: on or off. Knob: a step up or down, springing back. Button: one pulse. A wrench names a control and ticks what it works.")
                .pointAt(face).placeNearTarget().attachKeyFrame();
        scene.idle(130);

        scene.overlay().showText(130)
                .text("The lamp of a Switch Lever blinks while a machine does not do what it says, like a pump without power. A Breaker Control has a button each way, and its lamps show how the machines stand.")
                .pointAt(face).placeNearTarget().attachKeyFrame();
        scene.idle(140);

        scene.overlay().showText(120)
                .text("They also work the high voltage breakers of Create: Power Grid. With a wrench you can set a control as Emergency only: it turns red, under a cover that you lift by sneak-right-clicking.")
                .pointAt(face).placeNearTarget().attachKeyFrame();
        scene.idle(130);
    }

    public static void pressurisedReactor(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("pwr", "Pressurised Water Reactors");
        scene.scaleSceneView(0.7f);
        scene.configureBasePlate(0, 0, 13);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos heater = util.grid().at(1, 1, 2), relief = util.grid().at(1, 5, 3), pump = util.grid().at(8, 1, 4);
        Vec3 vessel = util.vector().blockSurface(util.grid().at(5, 3, 2), Direction.NORTH), tall = util.vector().topOf(1, 4, 3),
                tubes = util.vector().blockSurface(util.grid().at(10, 3, 2), Direction.NORTH);
        Selection loop = util.select().fromTo(7, 1, 2, 9, 1, 2), back = util.select().fromTo(7, 1, 4, 10, 1, 4).add(util.select().fromTo(8, 1, 5, 8, 1, 6)),
                heating = util.select().fromTo(0, 1, 2, 1, 1, 2);
        scene.world().showSection(util.select().fromTo(4, 1, 2, 6, 4, 4), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(100)
                .text("A reactor normally boils its own water, and its steam carries radioactivity to the turbines. Under enough pressure the water cannot boil, and only carries the heat.")
                .pointAt(vessel).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        scene.world().showSection(util.select().fromTo(1, 1, 3, 3, 4, 3), Direction.EAST);
        scene.idle(15);
        scene.overlay().showText(120)
                .text("The pressure comes from a Pressurizer: a solid box, 3 to 16 blocks tall, half full of water with steam over it. Its bottom layer is piped to a High-Flow Reactor Port. About a tenth of the reactor's size is enough.")
                .pointAt(vessel).placeNearTarget().attachKeyFrame();
        scene.idle(130);

        scene.world().setKineticSpeed(heating, 128);
        scene.world().showSection(heating, Direction.SOUTH);
        scene.idle(15);
        scene.overlay().showText(110)
                .text("Pressurizer Heaters against the bottom layer boil a little of its water to raise the pressure. They stop by themselves at 90 percent, where water boils at 345 degrees.")
                .pointAt(tall).placeNearTarget().attachKeyFrame();
        scene.idle(120);

        scene.world().showSection(util.select().fromTo(1, 1, 4, 1, 4, 4), Direction.NORTH);
        scene.idle(15);
        scene.overlay().showText(110)
                .text("Cold water pumped into the top layer sprays through the steam and lowers the pressure. The spray opens by itself when it is needed, but its pump has to run.")
                .pointAt(util.vector().blockSurface(util.grid().at(1, 4, 3), Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(120);

        scene.world().showSection(util.select().fromTo(10, 1, 2, 11, 5, 3), Direction.DOWN);
        scene.idle(5);
        scene.world().showSection(loop, Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(110)
                .text("The heat goes to a Steam Generator, also a solid box as big as you need. The reactor's water comes in at the bottom layer and runs through its tubes.")
                .pointAt(util.vector().blockSurface(util.grid().at(10, 1, 2), Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(120);

        scene.world().setKineticSpeed(util.select().fromTo(8, 1, 4, 8, 1, 6), 128);
        scene.world().showSection(back, Direction.NORTH);
        scene.idle(15);
        scene.overlay().showText(110)
                .text("A second pipe on the bottom layer takes it back to another port, through an Industrial Pump. If the pump stops, a little water still drifts round: enough after a SCRAM, not at full power.")
                .pointAt(util.vector().topOf(pump)).placeNearTarget().attachKeyFrame();
        scene.idle(120);

        scene.world().showSection(util.select().fromTo(12, 1, 2, 12, 3, 2), Direction.WEST);
        scene.idle(5);
        scene.world().showSection(util.select().fromTo(10, 6, 1, 10, 6, 2), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(110)
                .text("Feed water goes in between, and clean steam leaves at the top layer. The turbines and condensers behind it stay clean too, and give back plain water.")
                .pointAt(tubes).placeNearTarget().attachKeyFrame();
        scene.idle(120);

        scene.overlay().showText(120)
                .text("Never let the feed water run out: hot, dry tubes crack, and reactor water gets into the clean steam. Right-click with Copper Sheets to plug them.")
                .colored(PonderPalette.RED).pointAt(tubes).placeNearTarget().attachKeyFrame();
        scene.idle(130);

        scene.world().showSection(util.select().position(relief), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(100)
                .text("A Relief Valve on top of the Pressurizer lets steam out at 105 percent and shuts again at 98.")
                .pointAt(util.vector().centerOf(relief)).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        scene.overlay().showText(140)
                .text("If steam keeps leaving there, the pressure falls and the reactor boils after all. The bubble pushes water into the Pressurizer: its level goes up while the fuel runs dry. Watch the pressure, not only the level.")
                .colored(PonderPalette.RED).pointAt(tall).placeNearTarget().attachKeyFrame();
        scene.idle(150);
        scene.markAsFinished();
    }

    public static void pressureTank(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("pressure_tank", "Pressure Tanks and Emergency Cooling");
        scene.scaleSceneView(0.85f);
        scene.configureBasePlate(0, 0, 9);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos valve = util.grid().at(3, 1, 4), check = util.grid().at(2, 1, 4), port = util.grid().at(0, 1, 4), relief = util.grid().at(6, 4, 4);
        Vec3 side = util.vector().blockSurface(util.grid().at(6, 2, 3), Direction.NORTH), wall = util.vector().blockSurface(port, Direction.EAST);
        Selection pump = util.select().fromTo(6, 1, 0, 6, 1, 2), cog = util.select().position(5, 1, 1), nitrogen = util.select().fromTo(7, 1, 2, 8, 1, 2);
        scene.world().showSection(util.select().fromTo(5, 1, 3, 7, 3, 5), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(110)
                .text("A Pressure Tank is a tank like any other at first: water fills it to the top, without any pressure. Tanks placed together join into one, and Industrial Pipes go on any side.")
                .pointAt(side).placeNearTarget().attachKeyFrame();
        scene.idle(120);

        scene.world().setKineticSpeed(util.select().fromTo(5, 1, 1, 6, 1, 1), 128);
        scene.world().showSection(pump.add(cog), Direction.SOUTH);
        scene.idle(15);
        scene.idle(30);
        scene.world().setKineticSpeed(nitrogen, 128);
        scene.world().showSection(nitrogen, Direction.SOUTH);
        scene.idle(15);
        scene.overlay().showText(130)
                .text("So leave some room, and pump nitrogen in over the water. A Nitrogen Generator makes it out of the air. The more nitrogen in the less room, the higher the pressure.")
                .pointAt(util.vector().topOf(7, 1, 2)).placeNearTarget().attachKeyFrame();
        scene.idle(140);

        scene.overlay().showText(130)
                .text("Half water and half nitrogen works well. With hardly any room left, most of the nitrogen goes into the water, and the first bit of water let out takes the pressure with it.")
                .pointAt(side).placeNearTarget();
        scene.idle(140);

        scene.world().showSection(util.select().fromTo(0, 1, 2, 0, 3, 6), Direction.EAST);
        scene.idle(10);
        scene.world().showSection(util.select().fromTo(1, 1, 4, 4, 1, 4), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(100)
                .text("Now the tank pushes by itself, with no pump and no power. Shut the valve, and open it when the reactor needs water.")
                .pointAt(util.vector().topOf(valve)).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        scene.world().modifyBlock(valve, s -> s.setValue(IndustrialValve.OPEN, true), false);
        scene.effects().indicateSuccess(valve);
        scene.overlay().showText(110)
                .text("Water goes in while the tank has more pressure than the reactor: fast at first, then slower and slower, until both are equal.")
                .pointAt(wall).placeNearTarget().attachKeyFrame();
        scene.idle(120);

        scene.overlay().showOutline(PonderPalette.BLUE, check, util.select().position(check), 100);
        scene.overlay().showText(110)
                .text("If the reactor has more, it pushes its own water back into the tank. A Check Valve lets fluid through one way only.")
                .pointAt(util.vector().topOf(check)).placeNearTarget().attachKeyFrame();
        scene.idle(120);

        scene.overlay().showText(100)
                .text("So let the reactor's steam out first, through a Steam Vent: its pressure falls, and the tank can give it all its water.")
                .pointAt(wall).placeNearTarget();
        scene.idle(110);

        scene.world().showSection(util.select().position(relief), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(100)
                .text("At 200 percent the tank bursts: pumping in more water squeezes the nitrogen. A Relief Valve lets gas out at 170 percent and shuts again at 160.")
                .pointAt(util.vector().centerOf(relief)).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        scene.overlay().showText(80)
                .text("Steam can be stored too. It needs no nitrogen: the more steam, the higher the pressure.")
                .pointAt(side).placeNearTarget();
        scene.idle(90);

        scene.overlay().showText(100)
                .text("Reactor pressure pushes back on pumps as well: above half of full pressure, only Industrial Pumps can feed it.")
                .pointAt(wall).placeNearTarget().attachKeyFrame();
        scene.idle(110);
    }

    public static void valveAndVent(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("valve_and_vent", "Valves and Steam Vents");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos tank = util.grid().at(0, 1, 1), valve = util.grid().at(3, 1, 1), vent = util.grid().at(5, 1, 1);
        BlockPos hub = util.grid().at(3, 1, 4), panel = util.grid().at(3, 1, 3);
        for (BlockPos clear : java.util.List.of(util.grid().at(1, 1, 3), util.grid().at(1, 2, 3), util.grid().at(5, 1, 3), util.grid().at(5, 1, 4)))
            scene.world().setBlock(clear, Blocks.AIR.defaultBlockState(), false);
        scene.world().setBlock(tank, com.simibubi.create.AllBlocks.FLUID_TANK.getDefaultState(), false);
        BlockState pipe = Criticality.INDUSTRIAL_PIPE.get().defaultBlockState()
                .setValue(IndustrialPipeBlock.EAST, true).setValue(IndustrialPipeBlock.WEST, true);
        for (int x : new int[]{1, 2, 4}) scene.world().setBlock(util.grid().at(x, 1, 1), pipe, false);
        BlockState shut = Criticality.INDUSTRIAL_VALVE.get().defaultBlockState()
                .setValue(IndustrialValve.AXIS, Direction.Axis.X).setValue(IndustrialValve.OPEN, false);
        scene.world().setBlock(valve, shut, false);
        scene.world().setBlock(vent, Criticality.STEAM_VENT.get().defaultBlockState(), false);
        scene.world().setBlock(hub, Criticality.CABLE_HUB.get().defaultBlockState(), false);
        scene.world().setBlock(panel, Criticality.CONTROL_PANEL.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock.FACE,
                        net.minecraft.world.level.block.state.properties.AttachFace.WALL)
                .setValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING, Direction.NORTH), false);
        java.util.function.IntConsumer switchTo = on -> scene.world().modifyBlockEntityNBT(util.select().position(panel),
                PanelControls.PanelBlockEntity.class, nbt -> {
                    net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
                    net.minecraft.nbt.CompoundTag one = new net.minecraft.nbt.CompoundTag();
                    one.putInt("Index", 0);
                    one.putInt("Kind", PanelControls.Kind.SWITCH.ordinal());
                    one.putInt("Position", on);
                    one.putInt("Paint", -1);
                    one.putInt("State", PanelControls.OK);
                    list.add(one);
                    nbt.put("Controls", list);
                });
        switchTo.accept(0);

        scene.world().showSection(util.select().fromTo(tank, util.grid().at(2, 1, 1)), Direction.DOWN);
        scene.idle(10);
        scene.world().showSection(util.select().position(valve), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(100)
                .text("The Industrial Valve sits in Industrial Pipes. What is pushed into one end comes out of the other, up to its opening's share of the full flow.")
                .pointAt(util.vector().topOf(valve)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(90)
                .text("Its motor strokes it from shut to open in five seconds, and the stem rises as it opens. Right-click the handwheel to turn it a tenth by hand, at once; sneak to shut it a tenth.")
                .pointAt(util.vector().topOf(valve)).placeNearTarget();
        scene.idle(100);

        scene.world().showSection(util.select().fromTo(util.grid().at(4, 1, 1), vent), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(100)
                .text("A Steam Vent lets steam go to the sky. Behind a valve on a reactor's steam line it makes a relief system: open the valve and the pressure falls.")
                .pointAt(util.vector().topOf(vent)).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        scene.world().showSection(util.select().fromTo(panel, hub), Direction.DOWN);
        scene.idle(15);
        Vec3 sw = util.vector().blockSurface(panel, Direction.NORTH).add(-0.25, 0.25, 0.4);
        scene.overlay().showText(90)
                .text("Link a panel control to the valve, the vent or an Industrial Pump, and work it from the control room over Signal Cables.")
                .pointAt(sw).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.overlay().showControls(sw, Pointing.DOWN, 30).rightClick();
        scene.idle(10);
        switchTo.accept(1);
        scene.idle(20);
        scene.world().modifyBlock(valve, st -> st.setValue(IndustrialValve.OPEN, true), false);
        scene.effects().emitParticles(util.vector().topOf(vent).add(0, 0.1, 0),
                scene.effects().simpleParticleEmitter(net.minecraft.core.particles.ParticleTypes.CLOUD, new Vec3(0, 0.35, 0)), 3, 120);
        scene.overlay().showText(110)
                .text("A Speed Lever sets how far it opens, a Switch opens or shuts it, a Knob moves it a tenth, a Button toggles it. Redstone opens a valve at least as far as its strength.")
                .pointAt(util.vector().topOf(valve)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
    }

    public static void sourceRange(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("source_range", "The Source Range Monitor");
        scene.scaleSceneView(0.8f);
        scene.configureBasePlate(0, 0, 9);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos monitor = util.grid().at(1, 2, 3);
        Vec3 face = util.vector().blockSurface(monitor, Direction.NORTH).add(0, 0, 0.4);
        scene.world().setBlock(monitor, Criticality.SOURCE_RANGE.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock.FACE,
                        net.minecraft.world.level.block.state.properties.AttachFace.WALL)
                .setValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING, Direction.NORTH), false);
        scene.world().setBlock(util.grid().at(2, 2, 3), Blocks.AIR.defaultBlockState(), false);
        java.util.function.BiConsumer<Float, Float> read = (cps, dpm) -> scene.world().modifyBlockEntityNBT(util.select().position(monitor),
                SourceRange.MonitorBlockEntity.class, nbt -> {
                    nbt.putBoolean("Reached", true);
                    nbt.putFloat("Cps", cps);
                    nbt.putFloat("Dpm", dpm);
                });
        read.accept(2f, 0f);

        scene.world().showSection(util.select().fromTo(4, 1, 1, 8, 6, 5), Direction.DOWN);
        scene.idle(10);
        scene.world().showSection(util.select().fromTo(0, 1, 3, 2, 3, 4), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(100)
                .text("Wired to the reactor's Data Port, the Source Range Monitor counts the few neutrons a shut-down core still gives off: a couple a second with the rods in. Its speaker clicks every count.")
                .pointAt(face).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        read.accept(40f, 1.2f);
        scene.overlay().showText(100)
                .text("Pull rods and the count climbs, and the clicks come faster: each step closer to critical multiplies it. The CPS meter reads on a log scale.")
                .pointAt(face.add(0, 0.15, 0)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        read.accept(900f, 1.0f);
        scene.overlay().showText(110)
                .text("The DPM meter shows how many decades a minute the count climbs. Held steady above zero, the core is supercritical: keep it near 1 for a calm startup.")
                .pointAt(face).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        read.accept(2e5f, 0.8f);
        scene.overlay().showText(90)
                .text("Past 5 percent of full power its detectors cut out: ABOVE RANGE, and it falls silent. From there, read the gauges.")
                .colored(PonderPalette.OUTPUT).pointAt(face).placeNearTarget().attachKeyFrame();
        scene.idle(100);
    }

    public static void radio(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("radio", "Sending Signals by Radio");
        scene.configureBasePlate(0, 0, 5);
        scene.showBasePlate();
        BlockPos base = util.grid().at(2, 1, 2);
        scene.world().showSection(util.select().position(base), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("A Radio Base joins its signal network to every other Radio Base on its channel within range, and broadcasts it to Reactor Alarms on that channel.")
                .pointAt(util.vector().topOf(base)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.world().showSection(util.select().fromTo(2, 2, 2, 2, 3, 2), Direction.DOWN);
        scene.idle(10);
        scene.world().showSection(util.select().position(2, 4, 2), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(100)
                .text("Crown it with a Radio Antenna under open sky. Each Radio Mast section below the antenna adds range; two masts link when each is within the other's range, and linked masts form a mesh that relays further.")
                .pointAt(util.vector().topOf(2, 4, 2)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.world().showSection(util.select().fromTo(0, 1, 2, 1, 1, 2), Direction.EAST);
        scene.world().setKineticSpeed(util.select().fromTo(0, 1, 2, 2, 1, 2), 32);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("It needs 16 RPM to send at all, and 6 RPM more for each section it drives; a taller mast is also heavier to turn. A thunderstorm halves its range.")
                .pointAt(util.vector().centerOf(1, 1, 2)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.world().showSection(util.select().position(4, 1, 2), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(100)
                .text("Plug Signal Cables into it as into a Cable Hub. Right-click it, or an alarm, with a dye to set the channel. Walls near a receiver weaken the signal: a Radio Detector shows how strong it is where you stand.")
                .pointAt(util.vector().topOf(base)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
    }

    public static void plantAnchor(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("plant_anchor", "Keeping a Plant Running");
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos anchor = util.grid().at(3, 1, 3), motor = util.grid().at(3, 2, 3);
        Vec3 side = util.vector().blockSurface(anchor, Direction.WEST);
        scene.overlay().showText(110)
                .text("Machines only run near a player, within the simulation distance. Further away they stay loaded but stand still: a cooling tower takes warm water and never cools it.")
                .pointAt(util.vector().topOf(3, 0, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(120);

        scene.world().showSection(util.select().position(anchor), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(80)
                .text("A Plant Anchor keeps the chunks around it running, as if a player stood there.")
                .pointAt(side).placeNearTarget().attachKeyFrame();
        scene.idle(90);

        scene.world().showSection(util.select().position(motor), Direction.DOWN);
        scene.world().setKineticSpeed(util.select().position(anchor), 32);
        scene.world().setKineticSpeed(util.select().position(motor), 32);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("It only does so while it turns, and it is heavy on stress. Its shaft goes in on the face it was placed against.")
                .pointAt(util.vector().blockSurface(motor, Direction.WEST)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.overlay().showText(90)
                .text("It holds 3 by 3 chunks around its own. Stopped for five seconds, it lets them go.")
                .pointAt(side).placeNearTarget();
        scene.idle(100);
        scene.overlay().showText(90)
                .text("Pumps and high-flow ports warn on the goggles when the pipes reach blocks that are not running.")
                .colored(PonderPalette.BLUE).pointAt(side).placeNearTarget();
        scene.idle(100);
    }

    public static void alarm(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("reactor_alarm", "The Reactor Alarm");
        scene.scaleSceneView(0.8f);
        scene.configureBasePlate(0, 0, 9);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos computer = util.grid().at(4, 2, 2), alarm = util.grid().at(1, 2, 3);
        Vec3 computerFace = util.vector().blockSurface(computer, Direction.WEST);
        Vec3 alarmFace = util.vector().blockSurface(alarm, Direction.NORTH).add(0, 0, 0.3);
        BlockState off = Criticality.REACTOR_ALARM.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock.FACE,
                        net.minecraft.world.level.block.state.properties.AttachFace.WALL)
                .setValue(net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock.FACING, Direction.NORTH);
        BlockState on = off.setValue(ReactorAlarm.LIT, true);
        ItemStack item = new ItemStack(Criticality.REACTOR_ALARM_ITEM.get());

        scene.world().showSection(util.select().fromTo(4, 1, 1, 8, 6, 5), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showControls(computerFace, Pointing.DOWN, 70).rightClick().whileSneaking().withItem(item);
        scene.overlay().showText(90)
                .text("A Reactor Alarm sounds while something is wrong with a reactor. Sneak and right-click the reactor's computer with it to link them.")
                .pointAt(computerFace).placeNearTarget().attachKeyFrame();
        scene.idle(100);

        scene.world().showSection(util.select().fromTo(0, 1, 4, 2, 3, 4), Direction.DOWN);
        scene.world().setBlock(alarm, off, false);
        scene.world().showSection(util.select().position(alarm), Direction.SOUTH);
        scene.idle(15);
        scene.overlay().showControls(alarmFace, Pointing.DOWN, 60).rightClick();
        scene.overlay().showText(110)
                .text("Right-click it to choose what it watches (low water, high pressure, hot fuel, a SCRAM, the reactor being destroyed, or any of them) and which of five sounds it plays.")
                .pointAt(alarmFace).placeNearTarget().attachKeyFrame();
        scene.idle(120);

        scene.world().setBlock(alarm, on, false);
        scene.overlay().showText(100)
                .text("It goes off a little before the computer's SCRAM limits, and keeps sounding until things are back in range or someone presses Silence.")
                .colored(PonderPalette.RED).pointAt(alarmFace).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(90)
                .text("If the reactor blows apart, an alarm watching for it latches on, and stays on until silenced.")
                .colored(PonderPalette.RED).pointAt(alarmFace).placeNearTarget();
        scene.idle(100);

        scene.world().setBlock(alarm, off, false);
        scene.overlay().showText(100)
                .text("An alarm with no link sounds on redstone instead: a signal next to it, or the redstone link frequency set in its screen.")
                .pointAt(alarmFace).placeNearTarget().attachKeyFrame();
        scene.idle(110);
    }

    public static void blackBox(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("black_box", "The Reactor Black Box");
        scene.scaleSceneView(0.8f);
        scene.configureBasePlate(0, 0, 9);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos box = util.grid().at(3, 3, 3);
        Vec3 boxFace = util.vector().blockSurface(box, Direction.WEST);
        BlockState state = Criticality.BLACK_BOX.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock.FACE,
                        net.minecraft.world.level.block.state.properties.AttachFace.WALL)
                .setValue(net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock.FACING, Direction.WEST);

        scene.world().showSection(util.select().fromTo(4, 1, 1, 8, 6, 5), Direction.DOWN);
        scene.idle(15);
        scene.world().setBlock(box, state, false);
        scene.world().showSection(util.select().position(box), Direction.EAST);
        scene.idle(10);
        scene.overlay().showText(90)
                .text("Fix a Reactor Black Box to the outside of a reactor wall. It records the last six minutes of readings and a log of what happened.")
                .pointAt(boxFace).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.overlay().showControls(boxFace, Pointing.DOWN, 50).rightClick();
        scene.overlay().showText(70)
                .text("Right-click it to see the recording so far. Click a legend entry to hide or show its line.")
                .pointAt(boxFace).placeNearTarget();
        scene.idle(80);

        scene.overlay().showText(100)
                .text("If the reactor is destroyed, the box is torn off and thrown out of the wreck, far away and unbroken.")
                .colored(PonderPalette.RED).pointAt(boxFace).placeNearTarget().attachKeyFrame();
        scene.idle(30);
        scene.world().setBlock(box, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), true);
        scene.world().createItemEntity(util.vector().centerOf(6, 7, 3), new Vec3(-0.35, 0.6, 0.1),
                new ItemStack(Criticality.BLACK_BOX_ITEM.get()));
        scene.idle(80);

        ItemStack locator = new ItemStack(Criticality.BLACK_BOX_LOCATOR.get());
        scene.overlay().showControls(util.vector().topOf(util.grid().at(1, 0, 3)), Pointing.DOWN, 80).withItem(locator);
        scene.overlay().showText(100)
                .text("Hold a Black Box Locator to find it: it beeps faster and higher the closer you get, up to 256 blocks away.")
                .pointAt(util.vector().topOf(util.grid().at(1, 0, 3))).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(100)
                .text("Right-click the recovered box to read why the reactor was destroyed: the cause, what led to it, the last readings and the log.")
                .pointAt(util.vector().topOf(util.grid().at(1, 0, 3))).placeNearTarget();
        scene.idle(110);
    }

    public static void round(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("round_reactor", "Building a Round Reactor");
        scene.scaleSceneView(0.7f);
        scene.configureBasePlate(0, 0, 11);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos controller = util.grid().at(1, 4, 5), drive = util.grid().at(5, 7, 5);
        scene.world().showSection(util.select().layer(1), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(100)
                .text("A reactor vessel can also be round: any floor plan, like this circle, as long as it is the same on every layer.")
                .pointAt(util.vector().topOf(5, 1, 5)).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        for (int y = 2; y <= 6; y++) {
            scene.world().showSection(util.select().layer(y).substract(util.select().position(controller)), Direction.DOWN);
            scene.idle(8);
        }
        scene.idle(10);
        scene.overlay().showText(100)
                .text("Every block beside the inside needs a wall: casing, glass, a port, a pump or the computer. Wall blocks at the outer corners of the steps are optional.")
                .pointAt(util.vector().blockSurface(util.grid().at(3, 5, 2), Direction.NORTH)).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        scene.world().showSection(util.select().position(controller), Direction.EAST);
        scene.idle(15);
        scene.overlay().showText(80)
                .text("The controller goes in a side wall facing out, as on a box. It finds the round shape by itself.")
                .pointAt(util.vector().blockSurface(controller, Direction.WEST)).placeNearTarget().attachKeyFrame();
        scene.idle(90);

        scene.world().showSection(util.select().layer(7), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(90)
                .text("The floor and the lid stay flat. Control rod drives go in the lid over the inside, as usual.")
                .pointAt(util.vector().topOf(drive)).placeNearTarget().attachKeyFrame();
        scene.idle(100);
        scene.overlay().showText(90)
                .text("Its water and steam room follow the real shape, and the panel map shows only the inside.")
                .pointAt(util.vector().blockSurface(controller, Direction.WEST)).placeNearTarget();
        scene.idle(100);
    }
}
