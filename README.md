# Create: Criticality

A Minecraft mod for NeoForge 1.21.1 and Create 6 that adds boiling water reactors you design,
build and run from a control room, with steam turbines, cooling, radiation and the accidents that
come when it goes wrong.

Hold **W** over any item in the mod for its Ponder scene, and **Shift** for its tooltip.

## The reactor

- **Your own vessel.** Build a box (or a rounded vessel) of Reactor Casing and Reactor Glass,
  3 to 19 wide and 4 to 16 high inside, with a Reactor Controller in a wall. Lay out Uranium Fuel
  Rods and Boron Control Rods inside. The controller tells you what is wrong with the build.
- **A real simulation.** Neutron diffusion over your layout gives k. On top of that come:
  - point kinetics with delayed neutrons and a prompt-critical jump;
  - decay heat, xenon, Doppler, and void and density feedback;
  - fuel and water temperatures, boiling under pressure, and steam that condenses as the core
    cools.
- **Control rods.** Control Rod Drives in the lid move boron rods at shaft speed. They hold the
  rods only while they get a hold signal, so losing it drops them: a SCRAM.
- **Reactor Internal Pumps.** An impeller housing in the vessel wall with a big 3x3x2 motor bolted
  on outside, as on a modern boiling water reactor. They cool the fuel faster and sweep steam
  bubbles out of the core; a lever on the motor trims the flow, and with it the power.
- **Ports.** Reactor Ports take feed water. High-Flow Ports push steam into Industrial Pipes
  under the vessel's own pressure.
- **A computer.** The Reactor Control Computer can hold k at 1 with a few rods. It has startup and
  running modes, automatic SCRAM trips, and a panel with the core map, gauges and graphs.

## Fuel

- **From ore to fuel.** Uranium Ore lies deep, in stone and in deepslate. Crush it, wash it into Yellowcake, enrich six Yellowcake over a
  superheated burner into a nugget (leaving Depleted Uranium), compact nine nuggets, and build the
  Uranium Fuel Rod by sequenced assembly.
- **Burnup.** Rods burn with the power they make, and only while their reactor runs. They last
  one Minecraft year at full power by default (config `fuelLifeDays`; 1095 is closer to a real
  reactor). Spent fuel makes the reactor coast down rather than stop. The controller, gauges and
  annunciator show how much is left.
- **Spent fuel.** It leaves the core hot with decay heat and very radioactive: in open air it melts.
  A Spent Fuel Rack under three blocks of water shields and cools it into Cooled Spent Fuel. A
  pool that runs dry is a meltdown of its own.
- **Refuelling.** A Fuel Handling Machine on a Refuelling Hatch in the lid changes the fuel during
  an outage: spent columns or the most burnt third out, fresh rods in, or a whole new core loaded
  from a plan marked on the controller's map, as deep as the control rods reach or as you set it. Mechanical Arms can feed it.
- **Moving fuel.** Rods on belts, in chutes, chests or a Mechanical Arm's hand radiate in full;
  a sealed Fuel Transfer Tube between two ports lets out a twentieth.
- **Lead and dry casks.** Lead ore and lead blocks, the best shield you can build; a hazmat
  suit lined with lead; dry casks to store cooled fuel or vitrified waste out of the pool and carry it away.
- **Reprocessing.** Saw cooled fuel into pellets, dissolve them in nitric acid over a heated
  burner, and let a mixer split the solution into reprocessed uranium, plutonium dioxide and
  high-level waste. Plutonium carried in reprocessed or depleted uranium makes MOX Fuel for MOX
  Fuel Rods: a spent rod comes back as nearly a whole new one. MOX is not quite uranium: it
  has fewer delayed neutrons, so the power answers faster and goes prompt critical sooner, its
  control rods and xenon are worth less, and spent it is hotter and more radioactive. The waste is melted into glass for a
  dry cask. Dissolved fuel is as radioactive as the rods it came from.
- **Spent fuel pool.** Racks under water glow blue while their rods are hot; a crane on rails
  over the pool puts spent rods away and brings cooled ones out. Each rod keeps its own xenon, so new fuel comes in
  clean.

## When it goes wrong

- **Meltdown.** Fuel at 1200°C melts into Corium. Past 1100°C there is a point of no return,
  with steam seeping from the lid as a warning.
- **Rupture.** Steam over the vessel's limit bursts it.
- **The explosion scales with the reactor.** It brings:
  - a crater;
  - the lid thrown into the sky with whatever sat on it;
  - fires that burn for a long time;
  - a steam cloud, and a blue beam rising from the core;
  - sound that reaches far and arrives late with distance.
- **Corium.** Green radioactive lava that boils water, and makes steam explosions if you pour
  too much on it at once.
- **Reactor Black Box.** Records the last minutes of readings and is thrown clear of the wreck,
  with the cause written down.

## Steam and power

- **Steam turbines.**
  - **Multiblock turbine:** Turbine Casing with a Bearing, a Rotor Shaft and rings of Rotor and
    Stator Blades. Its efficiency comes from how you lay out the blades. Up to 250 SU per mB/t.
    Once formed it draws the real rotor turning in place of the blade blocks, each stage's blades as
    many and as long as its ring, and it roars and whines with its steam and speed.
    Rotor blades come in three tiers, for the same steam: Steel (250 SU per mB/t), Machined (x4,
    sequenced assembly) and Precision (x10, clad in Turbine Alloy mixed over a superheated burner).
  - **Small Steam Turbine:** a single block, for small builds.
- **Industrial Pipes** and the **Industrial Pump** for the big flows. Paint pipes with dyes (or a **Paint
  Roller** for a whole line) to mark what they carry: lines of different paint stay apart, and an
  **Industrial Pipe Joiner** joins them.
- **Circulating Water Pump.** A 3x3x3 Pump Casing with suction and discharge nozzles and a 3x3x2
  motor on top: 24,000 mB/t of cooling water at 256 RPM, with a hum to match.
- **Industrial Valve.** A motor-operated valve. **Steam Vent:** lets steam go to the sky.
  Together they make a relief line.
- **Condensers** turn steam back into water. **Cooling towers** (Sprayer, Fill, Basin) cool
  the warm water for them.
- **Plant Anchor.** Keeps a far part of the plant running with no player near.
- **Running unattended.** Out of Shutdown, a reactor keeps its own chunks running, and (by config)
  everything on its Signal Cable networks and along its Industrial Pipe lines.

## The control room

Everything is wired with **Signal Cables** between **Cable Hubs**, joined to a reactor through
its **Reactor Data Port**. A **Radio Base** with masts carries the network over the air.

- **Readings:**
  - Reactor Gauges and Rod Gauges (four to a block face);
  - Machine Gauges, which read condensers, pumps and their motors, turbines, cooling towers, steam vents
    and valves, on the reactor's network or one of their own;
  - the Core Heat Display;
  - a Plotter chart recorder;
  - the Annunciator Panel, with backlit alarm windows, tones, acknowledge and reset;
  - the Source Range Monitor, which clicks every neutron count during startup.
- **Controls:**
  - SCRAM Button, Mode Panel, Switch Panel and Computer Terminal;
  - the Setpoint Keypad, which sets the reactor's steam target with a number pad;
  - Reactor Trip Breakers, which feed the rods' electromagnets;
  - Control Rod Levers.
- **Panel controls.** Speed Lever, Switch Lever, Control Knob and Push Button, four to a face.
  They work Industrial Valves, Steam Vents, Industrial Pumps, and a Panel Relay that turns them
  into redstone for anything else.
- **Reactor Alarms** with looping horns.

## Radiation

- **Particles.** Radiation travels as particles that walls shield.
- **Dose and sickness.** Doses build up, and radiation sickness gets worse with the total.
- **Protection.** The Geiger Counter, the Dosimeter and the Hazmat suit.
- **Radioactive items.** Uranium items and Corium are radioactive; spent fuel much more so, and
  hot spent fuel burns whoever carries it.

## Credits

Built on Create Nuclear Industry by true-king-al, whose first fuel rods, radiation particles and
meltdowns started it. This is a separate mod with its own ID, `criticality`: it does not replace
or convert the original, and the two share no IDs.

Both are under the MIT License; see `LICENSE`. `TEMPLATE_LICENSE.txt` covers the NeoForge MDK
template files.

## Building

```
./gradlew build                  # the jar in build/libs
./gradlew runGameTestServer      # the gametests
```

The textures, sounds and Ponder structures are generated by the scripts in `tools/`:
`instruments.py`, `textures.py` (needs Create's jar), `sounds.py` and `ponder_schematics.py`.
Every sound is synthesised there; none are recorded. `ponder_lang.py` copies the Ponder text into
`en_us.json`.

See `DEVLOG.md` for the history of every feature, and `NUCLEAR_RESEARCH.md` for background.
