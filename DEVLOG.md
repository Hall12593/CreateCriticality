# Create Nuclear Industrys — Dev Tracking

---

## ✅ Completed

- **Uranium Ore** — generates in the world; also a 5% chance from crushing redstone. Mixing turns ore into enriched uranium nuggets, 9 nuggets craft enriched uranium
- **Uranium Fuel Rod** — placeable rod block that emits radiation particles, heats up when hit by them, glows and shifts color with temperature
- **Meltdowns** — at 1000°C a rod melts into a lava block and explodes (power 7–20, scaling with nearby rods), flings surrounding blocks (never the rods themselves) and dumps heat into rods within 5 blocks so big reactors cascade
- **Boron Control Rod** — absorbs 60% of radiation particles that hit it
- **Heat Pipe** — block that equalizes heat with all 6 neighbors
- **Heat Gauge** — right-click readout, goggle tooltip, Create Display Link source, comparator output 0–15 over 0–1000°C
- **Radiation particles** — travel through the world, bounce off solid blocks, get absorbed by dense materials, heat up rods they hit
- **Radiation dose and sickness** — rate from nearby particles, walls shield; body dose in Sv (1 real s = 1 min of exposure). Sick at 1, burns from 2.5 (½ heart per 2 s, growing to 4 hearts at 6) with vomiting, no recovery past 6; recovers 5 mSv/s; milk removes 1 Sv; nausea at once above 1 Sv/h
- **Steam** — fluid, bucket, rising steam particles
- **Boiler** — takes water by pipe, turns it into steam when at 100°C+, pulls heat out while it has water
- **Steam Turbine** — steam in the back, spins at 16 RPM, uses 10% of the steam and passes all of it out the other faces as Exhaust Steam. Capacity follows the steam flow averaged over the last 5 s: boiler heat × 10 SU (e.g. 287.6°C → ~2,876 SU), up to 10,000 SU at full flow (100 mB steam/tick)
- **Condenser** — 10 mB of steam or exhaust back into 1 mB of water, 100 mB steam/tick, no loss (closed loop)
- **Geiger Counter** — held, shows dose rate (mSv/h, Sv/h) with a moving needle and crackle that becomes a hiss
- **Dosimeter** — totals the dose around the carrier (outside the suit); sneak + right-click resets
- **Hazmat suit** — keeps out up to 98% of dose (config), all radiation alike; falls off once half worn; 1 durability per 25 mSv stopped
- **Corium** — meltdowns leave green radioactive lava (per block 900 Sv/h touching, 150 at 10, 50 at 20, 3 at 100, each solid block in between halves it; 15000 Sv/h submerged, which also strips a hazmat suit in ~12 s). Water boils off: flowing corium vanishes with it, a source solidifies only after ~20 s of steady stream. Four buckets poured on it within 10 s make a steam explosion that breaks terrain
- **Item radiation** — uranium items (a full suit stops it) and corium buckets (only partly), carried or dropped; dropped ones never despawn
- **Background radiation** — Geiger clicks now and then, slightly more with height
- **Control Rod Drive** — pulley for boron rods only. Shaft on top. Redstone or the Hold frequency holds them, losing both drops them (SCRAM); Raise/Lower frequencies move them at shaft speed. Comparator gives blocks lowered
- **Control Rod Lever** — up / stop / down (right-click, sneak for down), wrench sets frequencies; works on Create's redstone link network
- **Reactor vessel (stage 1)** — casing/glass box (3-7 wide, 4-10 high inside) with a controller in a side wall and drives in the lid; controller reports problems. Shell blocks stop all radiation. Water, heat model and exchanger still to come
- **Reactor simulation (stage 2)** — the controller runs a boiling water reactor: one-group neutron diffusion over the vessel gives k (fuel needs water beside it; boron absorbs; walls reflect half), point kinetics with a prompt-critical jump, decay heat (6%, ~60 s), fuel and water temperatures, boiling at 100-285°C with steam pressure, void and density feedback, Doppler. Ports take water and give steam. Meltdown at 1200°C fuel turns the core to corium; steam over 125% capacity ruptures the vessel. Comparator on the controller gives fuel temperature. Vessels go up to 19 wide and 16 high inside. Water is drawn inside, glowing blue with power. Drives hold rods at any depth (they stay a moving structure until the end of their travel), and the core counts the share of a rod inside each block. Steam in the vessel condenses on cooler water, so pressure falls after shutdown. The water render writes no depth, so particles inside stay visible. Boiling and condensing settle in one step (no more flip-flopping steam figures). Right-clicking the controller opens a panel: the core seen from above with every rod's insertion and every fuel column's temperature (hover for details), k, heat, boiling, gauges for fuel temperature, water and pressure, and a graph of heat and fuel temperature over the last two minutes. Fuel claimed by a reactor stays claimed while the controller's chunk is unloaded (and across saves), so a vessel spanning two chunks can no longer have its fuel fall back to the old rules. Those old rules are gone anyway: radiation particles no longer heat anything and loose uranium never melts down; only a reactor heats fuel. Retuned the core after a 17x17 vessel went prompt-critical from a few rods: fuel and water now absorb more (0.8 each, boron 6) and fission yields 2.2, so an infinite lattice sits near k 1.4 instead of 4. Fully withdrawn the 17x17 test layout reaches k 1.34 (was 2.8), the rod that tips it critical is worth about 0.03 (was 0.16), and the smallest checkerboard vessel that can go critical is 7x7. Added the Reactor Circulation Pump, a wall block driven by Create rotation (4 SU per RPM). One pump at 256 RPM serves 256 wet fuel blocks; the share of the core it covers (0 to 1) multiplies fuel-to-water heat transfer by up to 2.5 and the bubble sweep by up to 4, so more flow means cooler fuel and a little less void. Flow coasts down over a few seconds when a pump stops. Gametest on a 7x6x7 core: fuel 100°C with the pump against 125°C without at slightly higher power, and 156°C to 177°C after a pump trip. The panel and goggles show the flow and how many pumps run. Added Ponder scenes (hold W): building the vessel, laying out the core, moving control rods, circulation pumps, the steam cycle, and radiation and protection. The structures come from tools/ponder_schematics.py and the scene text is copied into en_us.json by tools/ponder_lang.py; all six were opened in a dev client and checked from screenshots. With fine rod control the delayed response felt far too slow (k 1.005 took 8 minutes per e-fold), so the delayed gain went from 0.02 to 0.15: about a minute at k 1.005 and 3 minutes at 1.002, while the prompt-critical jump above 1.0065 is unchanged. Added the Reactor Control Computer, a wall block. With one in the walls, clicking a driven rod on the panel hands it to the computer (red frame), up to one drive in eight. Every k update the controller lowers those rods while k is above 1 and raises them while it is below, in pulses of 1 to 10 ticks sized to how far k is off, and leaves them alone within 0.0001. The computer only replaces the raise and lower signals: auto rods still need Hold, so a SCRAM drops them too. Gametest: one auto rod in a 9x10x9 core went from fully in to 24% in about 8 seconds and held k at 1.0000 with no overshoot. The panel graph now also plots pressure (scaled to the burst point) and the water level (scaled to a full vessel), with a coloured legend. Added the big steam turbine, a multiblock: a box of Turbine Casing (Reactor Glass allowed) 5x5 to 9x9 across and 5 to 16 long, a Turbine Bearing in the middle of one end, a Turbine Rotor Shaft line from it to the far end, Steam Inlets at one end and Exhausts at the other. Each slice across the shaft is a ring of Rotor Blades (joined to the shaft) or Stator Blades (joined to the casing). Each rotor ring is a stage whose work is a stator factor (1 with a stator ring at least half its size just upstream, else 0.3) times an expansion factor (1 when it has 1.2 to 1.8 times the blades of the previous rotor ring, 0.7 when equal, less when it shrinks); efficiency is the summed work over 7, capped at 1, and gives up to 250 SU per mB/t. The biggest rotor ring sets the intake at 50 mB/t per blade. The rotor spins up over 45 s to 256 RPM (full speed from a quarter of its steam, slower below) and runs down over 30 s, with the output stepped every 8 RPM; the steam average rises over 5 s and falls over 15 s. Gametests on a 9x9x16: expanding rings 10 to 48 score 100% (600,000 SU from 2400 mB/t), uniform rings with stators 74%, rotors only 43%; a loose blade and a missing exhaust are reported. The old turbine is now the Small Steam Turbine. Two Ponder scenes for it on a 7x7x16 turbine: building it (bearing, shaft, rings, walls, inlet and exhaust, then the rotor spinning up with the shaft outside), and laying out the blades (cut away: rotor and stator rings, the uniform Advanced layout, then the rotor rings regrown to 5, 7, 9, 11, 14, 18 and 24 blades for Expert). Checked from screenshots in a dev client. A % in Ponder or tooltip text breaks the format, so those lines say percent
- **Creative Heat Source** — holds a set temperature for testing
- **Cleanup and new look (2026-12-09)** — removed the Heat Pipe, Boiler, Heat Gauge (with its Display Link source) and Creative Heat Source: the reactor makes steam itself, and nothing else used that heat network. Steam per water moved to SteamFluid. Fixed z-fighting: the reactor water is drawn a hair inside the walls, and kinetic blocks (turbine bearing, pump, small turbine) draw Create's half shaft instead of a whole one poking through their far face; the bearing's face is open in the middle for it. New Create-style textures from tools/textures.py: reactor casing, reactor glass and turbine casing are Create's railway, framed glass and andesite casings recoloured, with connected textures through Create's CT models so walls join into one surface; every other block is drawn over those casings (controller screen, computer terminal, port, pump, rod drive with hazard band, bearing, inlet, exhaust, blades, condenser, small turbine, fuel and control rods, rod lever). The turbine shaft uses Create's axle texture. Checked from screenshots in a dev client.
- **Industrial pipes (2026-12-09)** — measured Create's pipes in a gametest: one pumped line moves about 118 mB/t at 256 RPM whatever its length or pump count, so a 2000 mB/t reactor needed around 17 separate lines. Added the Industrial Pipe (no pump; joins other industrial pipes and any fluid-holding block) and the High-Flow Reactor Port, a wall port that pushes up to 4000 mB/t of steam into the pipes and shares it evenly between every outlet that takes it, with goggle readout. The port's push follows the reactor's pressure (square root, so 4000 mB/t at 100%, 2000 at 25%, nothing at 0). Added the Industrial Pump: a Create kinetic block (8 SU per RPM, twice a mechanical pump) that moves 4000 mB/t at 256 RPM from whatever the pipes behind it reach into whatever the pipes in front reach — steam at low pressure, turbine exhaust, condenser water back to the reactor. Gametested: 4000 / 2000 / 0 mB/t at 256 / 128 / 0 RPM. Also tested the idea that SCRAMmed rods break the vessel floor by rounding into it: they don't, so that change was dropped.
- **Recipes** — fuel rod, control rod, heat pipe, heat gauge, enriched uranium, boiler, steam turbine
- **Create-style shift tooltips** on the mod's blocks

### Fixed 2026-09-17 – 18
- **#1** Rods moved by pistons, Create contraptions, falling blocks or /setblock keep radiating from their new spot (heat carries over from the rod's glow level)
- **#2** Heat starts at and cools toward the biome's ambient temperature instead of 0°C — plains 20°C, desert ~57°C, snowy plains ~-5°C
- **#3** Creative and spectator players are immune to radiation; particles pass through them
- **#12** Display Link source name uses the correct lang key (`createnuclearindustrys.display_source.heat_gauge_temperature`)
- **#11 (part)** Water is a moderator and a coolant: particles that pass through water transfer 2x heat to the next rod they hit (0.5x if they never do), and a submerged rod sheds heat 3x faster. Submerged rods that are actively emitting give off a Cherenkov glow: soft camera-facing light blended additively (a near-white core, electric blue, and a wide wash that turns the pool blue, plus an upright layer running along the rod) that brightens with heat, and hot submerged rods light the pool more. Hidden behind walls via raycasts; drawn after water so the surface doesn't hide it
- **Steam Turbine orientation** — the model was flipped for up/down, so a turbine facing up looked like it faced down and wrenching it to look right put the shaft connection on the wrong side. The shaft opening now shows on the side that actually connects
- **Steam Turbine reload** — reopening a world could break the shaft and gearbox on a turbine. The turbine forgot it was running, loaded at 0 RPM against the saved 16, and Create tore the network down and rebuilt it; around a Rotation Speed Controller that rebuild popped blocks. It now saves its steam history and running state, and older saves assume a turbine that was spinning still is
- **Boiler** — with its steam tank full it kept using water and throwing the steam away, and it kept cooling the reactor while not boiling. It now boils only what the steam tank has room for, and only cools the reactor while actually boiling
- **Steam Turbine exhaust** — it no longer destroys steam when the exhaust is backed up; it takes in only what the exhaust has room for, and stops when the exhaust is full
- **#11 (part)** Fuel rods and control rods are waterloggable. Create contraptions leave the water behind when they pick a rod up and set waterlogging from wherever it lands, so a pulley hauling rods out of a reactor pool does not carry water up with it

### Fixed 2026-12-08
- **Unloaded chunks** — the heat network no longer reads (and so force-loads) blocks in unloaded chunks; those nodes stay frozen until the chunk returns
- **Particle performance** — one player lookup per tick, one batched packet per nearby player, particles are no longer saved, and a configurable cap
- **Dedicated servers** — the radiation packet is now registered on both sides
- **Turbine chaining** — exhaust is now a separate Exhaust Steam fluid that turbines reject
- **Config** — replaced the NeoForge template with real options (particles, sickness, meltdown, turbine output)

Tested in game 2026-12-08: boiler and turbine run; a turbine on another's exhaust stays still; an open exhaust pipe vents steam; reactor temperature survives a world reload and (as far as observed) leaving the area; sickness applies in survival. Not tested: dedicated server, particle performance.

---

## 🔧 Needs Rework / Technically Works But...

- **Radiation is too strong (#4)** — brief exposure causes sickness, and dry reactors still work without a moderator at 0.5x. A sealed 3x3x3 water chamber with 9 rods and iron walls melts down in under 10 s, which is probably too fast
- **Radiation vs blocks (#5)** — iron reflects "neutrons" completely; plan is separate alpha/beta/gamma/neutron types (see NUCLEAR_RESEARCH.md)
- **Particle colors** — rod particles get a fully random color (#11)
- **Heat dissipation** — flat rate toward ambient; water cools 3x faster, but nothing else (air flow, snow, lava) matters
- **Fuel rod color (#8)** — issue closed, but the promised config option to make rods grey doesn't exist yet

---

## 📋 Todo

- [ ] Publish a build with the #1/#2/#3/#12 fixes (promised on #3 and #12)
- [ ] Water cooling — water next to a rod pulls heat down
- [ ] Sound design — hum, crackle near meltdown
- [ ] Active cooling (#6) — coolant (water, molten salt) piped through the reactor, heat exchanger
- [ ] Multi-block turbine (#7) — plus a condenser / cooling tower, biome affects efficiency
- [ ] Cherenkov light in water (#9) — submerged active rods glow now; not yet tied to specific radiation types
- [ ] Harder recipes, higher power output (#11)
- [ ] Lingering radiation after an explosion, ~30 min, configurable (#11)

---

## 💡 Ideas / Future

- **Radiation sickness tiers** — cumulative dose with escalating effects
- **Control rod regulation** — redstone-controlled insertion, SCRAM
- **Shielding blocks** — lead/concrete with better absorption than vanilla
- **Fuel depletion** — rods wear out and need replacing
- **Reactor multiblock** — structured build requirement for full efficiency
- **Cooling tower** — multiblock that actively dissipates heat
- **Molten core block** — proper meltdown hazard instead of plain lava
