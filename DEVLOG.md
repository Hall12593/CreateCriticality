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
- **Creative Heat Source** — holds a set temperature for testing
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
