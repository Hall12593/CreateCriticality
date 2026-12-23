"""Writes the structure files the Ponder scenes are built on.

Run from the repository root: python3 tools/ponder_schematics.py
Each scene is a dict of (x, y, z) -> block state string, e.g. "minecraft:water" or
"criticality:reactor_pump[facing=east]". Layer y = 0 is the base plate.
"""
import gzip
import os
import struct

M = "criticality:"
OUT = "src/main/resources/assets/criticality/ponder"


def _s(x):
    b = x.encode()
    return struct.pack('>H', len(b)) + b


def _payload(t, v):
    if t == 3:
        return struct.pack('>i', v)
    if t == 8:
        return _s(v)
    if t == 9:
        kind, items = v
        return bytes([kind]) + struct.pack('>i', len(items)) + b''.join(_payload(kind, i) for i in items)
    if t == 1:
        return struct.pack('>b', v)
    if t == 11:
        return struct.pack('>i', len(v)) + b''.join(struct.pack('>i', i) for i in v)
    if t == 10:
        return b''.join(bytes([ct]) + _s(n) + _payload(ct, cv) for n, (ct, cv) in v.items()) + b'\0'
    raise ValueError(t)


def write(name, blocks, data=None):
    """data: (x, y, z) -> the block entity's tag, for blocks that need one."""
    xs, ys, zs = zip(*blocks)
    size = (max(xs) + 1, max(ys) + 1, max(zs) + 1)
    palette, index, entries = [], {}, []
    for pos, state in sorted(blocks.items()):
        if state not in index:
            index[state] = len(palette)
            block, _, props = state.partition('[')
            tag = {'Name': (8, block)}
            if props:
                tag['Properties'] = (10, {k: (8, v) for k, v in (p.split('=') for p in props.rstrip(']').split(','))})
            palette.append(tag)
        entries.append({'pos': (9, (3, list(pos))), 'state': (3, index[state]), **({'nbt': (10, data[pos])} if data and pos in data else {})})
    root = {'DataVersion': (3, 3955), 'size': (9, (3, list(size))), 'palette': (9, (10, palette)),
            'blocks': (9, (10, entries)), 'entities': (9, (10, []))}
    path = os.path.join(OUT, name + '.nbt')
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'wb') as f:
        f.write(gzip.compress(bytes([10]) + _s('') + _payload(10, root), mtime=0))
    print(path, size, len(entries), 'blocks')


def plate(blocks, w, d, block='minecraft:smooth_stone'):
    for x in range(w):
        for z in range(d):
            blocks[(x, 0, z)] = block


def box(blocks, x0, y0, z0, x1, y1, z1, wall=M + 'reactor_casing'):
    for x in range(x0, x1 + 1):
        for y in range(y0, y1 + 1):
            for z in range(z0, z1 + 1):
                if x in (x0, x1) or y in (y0, y1) or z in (z0, z1):
                    blocks[(x, y, z)] = wall


# Ponder looks from the north-west: windows and parts to see go on the north (z = 1) and
# west (x = 1) sides.
def vessel():
    b = {}
    plate(b, 7, 7)
    box(b, 1, 1, 1, 5, 6, 5)
    for y in range(2, 6):
        for x in range(2, 5):
            b[(x, y, 1)] = M + 'reactor_glass'
            for z in range(2, 5):
                b[(x, y, z)] = M + 'uranium_fuel_rod' if (x, z) == (3, 3) else 'minecraft:water'
    b[(1, 4, 3)] = M + 'reactor_controller[facing=west]'
    b[(1, 2, 4)] = M + 'reactor_port'
    write('reactor/vessel', b)


def core():
    b = {}
    plate(b, 9, 9)
    for x in range(1, 8):
        for z in range(1, 8):
            ix, iz = x - 1, z - 1
            if (ix + iz) % 2 == 1:
                b[(x, 1, z)] = M + 'uranium_fuel_rod'
            elif ix % 2 == 1:
                b[(x, 1, z)] = M + 'boron_control_rod'
            else:
                b[(x, 1, z)] = 'minecraft:water'
    write('reactor/core', b)


def rods():
    b = {}
    plate(b, 7, 5)
    # A slice of a vessel, open towards the viewer: floor, far wall and lid, fuel and a rod column in water
    for x in range(1, 6):
        for z in range(1, 4):
            b[(x, 1, z)] = M + 'reactor_casing'
            b[(x, 9, z)] = M + 'reactor_casing'
        for y in range(1, 10):
            b[(x, y, 3)] = M + 'reactor_casing'
    for x in range(2, 5):
        for y in range(2, 9):
            for z in range(1, 3):
                b[(x, y, z)] = 'minecraft:water'
    for y in range(2, 6):
        b[(2, y, 1)] = M + 'uranium_fuel_rod'
        b[(4, y, 1)] = M + 'uranium_fuel_rod'
        b[(3, y, 1)] = M + 'boron_control_rod'
    b[(3, 9, 1)] = M + 'control_rod_drive[horizontal_axis=x]'
    b[(3, 10, 1)] = 'create:shaft[axis=y]'
    b[(3, 11, 1)] = 'create:creative_motor[facing=down]'
    b[(0, 1, 1)] = M + 'rod_lever[face=floor,facing=west,position=1]'
    write('reactor/rods', b)


def steam():
    b = {}
    plate(b, 11, 5)
    for y in range(1, 4):
        for z in range(1, 4):
            b[(1, y, z)] = M + 'reactor_casing'
    b[(1, 2, 2)] = M + 'reactor_port'
    b[(5, 1, 2)] = M + 'steam_turbine[facing=north]'
    b[(5, 1, 1)] = 'create:shaft[axis=z]'
    b[(8, 1, 2)] = M + 'condenser'
    write('reactor/steam', b)


def radiation():
    b = {}
    plate(b, 7, 5)
    b[(3, 1, 2)] = M + 'uranium_ore_block'
    for z in range(1, 4):
        for y in range(1, 3):
            b[(5, y, z)] = M + 'reactor_casing'
    write('radiation/basics', b)


def spent_fuel():
    """A small spent fuel pool: three racks on the floor under three blocks of water, glass on
    the north side to look in through."""
    b = {}
    plate(b, 7, 5)
    for x in range(7):
        for y in range(1, 4):
            for z in range(5):
                if x in (0, 6) or z in (0, 4):
                    b[(x, y, z)] = 'minecraft:glass' if z == 0 and 0 < x < 6 else 'minecraft:gray_concrete'
                else:
                    b[(x, y, z)] = 'minecraft:water[level=0]'
    for x in (2, 3, 4):
        b[(x, 1, 2)] = M + 'spent_fuel_rack[waterlogged=true]'
    write('fuel/spent_fuel_pool', b)


def refuelling():
    """A small reactor with glass on the north and west sides to look in: four fuel columns, a
    Refuelling Hatch in the lid over the water column in the middle, the machine on it."""
    b = {}
    plate(b, 7, 7)
    box(b, 0, 1, 0, 6, 6, 6)
    for x in range(1, 6):
        for y in range(2, 6):
            b[(x, y, 0)] = M + 'reactor_glass'
    for z in range(1, 6):
        for y in range(2, 6):
            b[(0, y, z)] = M + 'reactor_glass'
    for x, z in ((2, 2), (4, 2), (2, 4), (4, 4)):
        for y in range(2, 5):
            b[(x, y, z)] = M + 'uranium_fuel_rod'
    b[(3, 6, 3)] = M + 'refuelling_hatch'
    b[(3, 7, 3)] = M + 'fuel_handling_machine[facing=up]'
    write('fuel/refuelling', b)


def transfer_tube():
    """A Fuel Transfer Tube along x between two ports, on a 9x5 plate."""
    b = {}
    plate(b, 9, 5)
    b[(1, 1, 2)] = M + 'fuel_transfer_port[facing=east]'
    for x in range(2, 7):
        b[(x, 1, 2)] = M + 'fuel_transfer_tube[axis=x]'
    b[(7, 1, 2)] = M + 'fuel_transfer_port[facing=west]'
    write('fuel/transfer_tube', b)


def pool_crane():
    """A spent fuel pool with a crane: walls x 1..8, z 1..5, water and three racks inside, glass in
    the north wall (the side Ponder looks from), rails on the north and south walls, the crane at the west end of the north rail."""
    b = {}
    plate(b, 9, 7)
    for x in range(1, 9):
        for y in range(1, 4):
            for z in range(1, 6):
                if x in (1, 8) or z in (1, 5):
                    b[(x, y, z)] = 'minecraft:glass' if z == 1 and 1 < x < 8 else 'minecraft:gray_concrete'
                else:
                    b[(x, y, z)] = 'minecraft:water[level=0]'
    for x in (3, 5, 7):
        b[(x, 1, 3)] = M + 'spent_fuel_rack[waterlogged=true]'
    for x in range(2, 9):
        b[(x, 4, 1)] = M + 'crane_rail[axis=x]'
        b[(x, 4, 5)] = M + 'crane_rail[axis=x]'
    b[(1, 4, 1)] = M + 'pool_crane[facing=up]'
    write('fuel/pool_crane', b)


def dry_cask():
    """A storage pad: a cask in front, two more behind it, and a lead wall to one side."""
    b = {}
    plate(b, 5, 5)
    b[(2, 1, 1)] = M + 'dry_cask'
    b[(1, 1, 3)] = M + 'dry_cask'
    b[(3, 1, 3)] = M + 'dry_cask'
    for z in range(1, 4):
        for y in (1, 2):
            b[(4, y, z)] = M + 'lead_block'
    write('fuel/dry_cask', b)


def reprocessing():
    """A reprocessing line along z = 2: a saw facing up, the dissolver (heated), the separator
    (unheated, on a casing), the MOX mixer (superheated), and a Dry Cask for the glass."""
    b = {}
    plate(b, 9, 5)
    b[(1, 1, 2)] = 'create:mechanical_saw[axis_along_first=false,facing=up,flipped=false]'
    for x, under in ((3, 'create:blaze_burner[blaze=kindled]'), (5, 'create:andesite_casing'),
                     (7, 'create:blaze_burner[blaze=seething]')):
        b[(x, 1, 2)] = under
        b[(x, 2, 2)] = 'create:basin'
        b[(x, 4, 2)] = 'create:mechanical_mixer'
        # Mixers mesh like cogwheels on their sides: each is driven by the cog to its west
        b[(x - 1, 4, 2)] = 'create:cogwheel[axis=y]'
    b[(7, 1, 4)] = M + 'dry_cask'
    write('fuel/reprocessing', b)


def enrichment():
    """The mixer that makes the gas, a pump, five Gas Centrifuges in a row over cogwheels, flowing west, and a tank."""
    b = {}
    plate(b, 9, 5)
    b[(7, 1, 2)] = 'create:blaze_burner[blaze=kindled]'
    b[(7, 2, 2)] = 'create:basin'
    b[(7, 4, 2)] = 'create:mechanical_mixer'
    b[(8, 4, 2)] = 'create:cogwheel[axis=y]'
    b[(6, 2, 2)] = 'create:mechanical_pump[facing=west,waterlogged=false]'
    b[(6, 2, 3)] = 'create:cogwheel[axis=x,waterlogged=false]'
    for x in range(1, 6):
        b[(x, 1, 2)] = 'create:cogwheel[axis=y]'
        b[(x, 2, 2)] = M + 'gas_centrifuge[facing=west]'
    b[(0, 1, 2)] = 'create:andesite_casing'
    b[(0, 2, 2)] = 'create:fluid_tank[bottom=true,shape=window,top=true]'
    write('fuel/enrichment', b)


# Rotor rings of the expert layout in the turbine scenes, one per odd slice from the bearing on.
# Each has 20 to 80 percent more blades than the one before, so all stages score 100 percent.
EXPERT_RINGS = [5, 7, 9, 11, 14, 18, 24]


def ring_cells(rotor):
    """(dy, dz) around the shaft of a 5x5 interior, in the order blades are added: outwards from
    the shaft for rotors, inwards from the casing for stators, so every prefix holds together."""
    seen = {(0, 0)}
    queue = [(i, j) for i in range(-2, 3) for j in range(-2, 3)
             if (abs(i) + abs(j) == 1 if rotor else max(abs(i), abs(j)) == 2)]
    seen.update(queue)
    out = []
    while queue:
        c = queue.pop(0)
        out.append(c)
        for d in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            n = (c[0] + d[0], c[1] + d[1])
            if max(abs(n[0]), abs(n[1])) <= 2 and n not in seen:
                seen.add(n)
                queue.append(n)
    return out


def turbine():
    """A 7x7x16 big turbine along x, bearing at the west end, glass on the north side."""
    b = {}
    plate(b, 17, 17)
    box(b, 1, 1, 5, 16, 7, 11, M + 'turbine_casing')
    for x in range(2, 16):
        for y in range(2, 7):
            b[(x, y, 5)] = M + 'reactor_glass'
        b[(x, 4, 8)] = M + 'turbine_shaft[axis=x]'
        rotor = (x - 2) % 2 == 1
        count = EXPERT_RINGS[(x - 3) // 2] if rotor else 16
        for dy, dz in ring_cells(rotor)[:count]:
            b[(x, 4 + dy, 8 + dz)] = M + ('turbine_rotor_blade' if rotor else 'turbine_stator_blade')
    b[(1, 4, 8)] = M + 'turbine_bearing[facing=west]'
    b[(0, 4, 8)] = 'create:shaft[axis=x]'
    b[(2, 7, 8)] = M + 'turbine_steam_inlet'
    b[(15, 7, 8)] = M + 'turbine_exhaust'
    write('turbine/big_turbine', b)


def pipe(dirs, paint=None, block='industrial_pipe'):
    props = [f'{d}={"true" if d in dirs else "false"}' for d in ('down', 'east', 'north', 'south', 'up', 'west')]
    if paint: props.append(f'paint={paint}')
    return M + block + '[' + ','.join(props) + ']'


def piping():
    """A reactor wall with a high-flow port piping steam east to a turbine inlet, and below it a pump
    bringing condensed water back from a condenser's green port to a plain port."""
    b = {}
    plate(b, 11, 7)
    for y in range(1, 4):
        for z in range(1, 6):
            b[(1, y, z)] = M + 'reactor_casing'
    b[(1, 2, 2)] = M + 'high_flow_reactor_port'
    for x in range(2, 9):
        b[(x, 2, 2)] = pipe(('east', 'west'))
    b[(9, 2, 2)] = M + 'turbine_steam_inlet'
    b[(1, 2, 4)] = M + 'reactor_port'
    for x in (2, 3, 4, 6, 7, 8):
        b[(x, 2, 4)] = pipe(('east', 'west'))
    b[(5, 2, 4)] = M + 'industrial_pump[axis_along_first=false,facing=west]'
    b[(5, 2, 5)] = 'create:creative_motor[facing=north]'
    b[(9, 2, 4)] = M + 'condenser_port[mode=water_out]'
    for y in (1, 2):
        b[(10, y, 4)] = M + 'condenser'
    write('pipes/industrial', b)


def condensers():
    """A 2x2x2 group of condensers, a fan blowing into its west side, and a Condenser Port for each
    job: exhaust in on the north, cooling water in on top, condensed and warm water out on the east."""
    b = {}
    plate(b, 9, 7)
    for x in (4, 5):
        for y in (1, 2):
            for z in (2, 3):
                b[(x, y, z)] = M + 'condenser'
    b[(2, 1, 2)] = 'create:encased_fan[facing=east]'
    b[(1, 1, 2)] = 'create:creative_motor[facing=east]'
    b[(4, 2, 1)] = M + 'condenser_port[mode=steam_in]'
    b[(5, 3, 3)] = M + 'condenser_port[mode=coolant_in]'
    b[(5, 4, 3)] = pipe(('up', 'down'))
    b[(5, 5, 3)] = pipe(('down', 'east'))
    b[(6, 5, 3)] = pipe(('west',))
    b[(6, 1, 2)] = M + 'condenser_port[mode=water_out]'
    b[(7, 1, 2)] = pipe(('west',))
    b[(6, 2, 3)] = M + 'condenser_port[mode=warm_out]'
    b[(7, 2, 3)] = pipe(('west',))
    write('condenser/group', b)


def cooling_tower():
    """Three columns side by side: basin, four blocks of air, three of fill, sprayer; a back wall."""
    b = {}
    plate(b, 7, 6)
    for x in range(2, 5):
        b[(x, 1, 2)] = M + 'cooling_tower_basin'
        for y in range(6, 9):
            b[(x, y, 2)] = M + 'cooling_tower_fill'
        b[(x, 9, 2)] = M + 'cooling_tower_sprayer'
        b[(x, 10, 2)] = pipe(('down', 'east', 'west') if x == 3 else (('down', 'east') if x == 2 else ('down', 'west')))
    for x in range(1, 6):
        for y in range(1, 11):
            if not (2 <= y <= 5 and 2 <= x <= 4):
                b[(x, y, 3)] = 'minecraft:light_gray_concrete'
    write('cooling_tower/tower', b)


def computer():
    b = {}
    plate(b, 7, 7)
    box(b, 1, 1, 1, 5, 6, 5)
    for y in range(2, 6):
        for x in range(2, 5):
            b[(x, y, 1)] = M + 'reactor_glass'
            for z in range(2, 5):
                b[(x, y, z)] = M + 'uranium_fuel_rod' if (x + z) % 2 == 1 else 'minecraft:water'
    b[(1, 4, 3)] = M + 'reactor_controller[facing=west]'
    b[(1, 3, 2)] = M + 'reactor_computer'
    write('reactor/computer', b)



def gauges():
    """A small reactor with a computer and a rod drive, and a control-room wall with two empty
    gauge panels; the scene fills the panels in."""
    b = {}
    plate(b, 9, 7)
    box(b, 4, 1, 1, 8, 5, 5)
    for y in range(2, 5):
        for x in range(5, 8):
            b[(x, y, 1)] = M + 'reactor_glass'
            for z in range(2, 5):
                b[(x, y, z)] = M + 'uranium_fuel_rod' if (x + z) % 2 == 1 else 'minecraft:water'
    b[(6, 4, 3)] = M + 'boron_control_rod'
    b[(6, 6, 3)] = M + 'control_rod_drive'
    b[(4, 3, 3)] = M + 'reactor_controller[facing=west]'
    b[(4, 2, 2)] = M + 'reactor_computer'
    for x in range(0, 3):
        for y in range(1, 4):
            b[(x, y, 4)] = 'minecraft:white_concrete'
    b[(1, 2, 3)] = M + 'gauge_panel[face=wall,facing=north]'
    b[(2, 2, 3)] = M + 'gauge_panel[face=wall,facing=north]'
    write('reactor/gauges', b)

def plant_gauges():
    """A group of condensers with a Cable Hub against it, and a control-room wall with an empty
    gauge panel over a second hub and a Setpoint Keypad; the scene fills them in."""
    b = {}
    plate(b, 9, 7)
    for x in range(5, 7):
        for y in range(1, 3):
            for z in range(2, 4):
                b[(x, y, z)] = M + 'condenser'
    b[(4, 1, 2)] = M + 'cable_hub'
    for x in range(0, 4):
        for y in range(1, 4):
            b[(x, y, 5)] = 'minecraft:white_concrete'
    b[(1, 2, 4)] = M + 'gauge_panel[face=wall,facing=north]'
    b[(1, 1, 4)] = M + 'cable_hub'
    b[(2, 2, 4)] = M + 'setpoint_keypad[face=wall,facing=north]'
    write('control_room/plant_gauges', b)


def pressure_tank():
    """A Pressure Tank of 27 blocks with a Relief Valve, the Industrial Pump and the Nitrogen Generator that fill it, and the
    line through a valve and a Check Valve to a port in a piece of reactor wall."""
    b = {}
    plate(b, 9, 9)
    for x in range(5, 8):
        for y in range(1, 4):
            for z in range(3, 6):
                b[(x, y, z)] = M + 'pressure_tank'
    b[(6, 4, 4)] = M + 'relief_valve[facing=up]'
    for y in range(1, 4):
        for z in range(2, 7):
            b[(0, y, z)] = M + 'reactor_casing'
    b[(0, 1, 4)] = M + 'reactor_port'
    b[(1, 1, 4)] = pipe(['east', 'west'])
    b[(2, 1, 4)] = M + 'check_valve[facing=west]'
    b[(3, 1, 4)] = M + 'industrial_valve[axis=x,open=false,wheel=north]'
    b[(4, 1, 4)] = pipe(['east', 'west'])
    b[(6, 1, 0)] = pipe(['north', 'south'])
    b[(6, 1, 2)] = pipe(['north', 'south'])
    b[(6, 1, 1)] = M + 'industrial_pump[facing=south,axis_along_first=true]'
    b[(5, 1, 1)] = 'create:shaft[axis=x,waterlogged=false]'
    b[(7, 1, 2)] = M + 'nitrogen_generator[facing=south]'
    b[(8, 1, 2)] = 'create:shaft[axis=x,waterlogged=false]'
    write('pipes/pressure_tank', b)


def pwr():
    """A piece of reactor with a Pressurizer and its heater on one side, and on the other a Steam Generator in a loop
    with an Industrial Pump; above it all a Relief Valve, and the pipes for spray, feed water and steam."""
    b = {}
    plate(b, 13, 7)
    for x in range(4, 7):
        for y in range(1, 5):
            for z in range(2, 5):
                b[(x, y, z)] = M + 'reactor_casing'
    b[(5, 2, 2)] = M + 'reactor_controller[facing=north]'
    for p in ((4, 1, 3), (6, 1, 2), (6, 1, 4)):
        b[p] = M + 'high_flow_reactor_port'
    for y, part in ((1, 'bottom'), (2, 'middle'), (3, 'middle'), (4, 'top')):
        b[(1, y, 3)] = M + 'pressurizer[part=%s]' % part
    b[(2, 1, 3)] = b[(3, 1, 3)] = pipe(['east', 'west'])
    b[(1, 1, 2)] = M + 'pressurizer_heater[facing=south]'
    b[(0, 1, 2)] = 'create:shaft[axis=x,waterlogged=false]'
    b[(1, 5, 3)] = M + 'relief_valve[facing=up]'
    b[(1, 4, 4)] = pipe(['north', 'down'])
    b[(1, 3, 4)] = b[(1, 2, 4)] = pipe(['up', 'down'])
    b[(1, 1, 4)] = pipe(['up', 'south'])
    for x in (10, 11):
        for z in (2, 3):
            for y in range(1, 6):
                b[(x, y, z)] = M + 'steam_generator[part=%s]' % ('bottom' if y == 1 else 'top' if y == 5 else 'middle')
    for x in (7, 8, 9):
        b[(x, 1, 2)] = pipe(['east', 'west'])
    b[(10, 1, 4)] = pipe(['north', 'west'])
    b[(9, 1, 4)] = b[(7, 1, 4)] = pipe(['east', 'west'])
    b[(8, 1, 4)] = M + 'industrial_pump[facing=west,axis_along_first=false]'
    b[(8, 1, 5)] = b[(8, 1, 6)] = 'create:shaft[axis=z,waterlogged=false]'
    b[(12, 3, 2)] = pipe(['west', 'down'])
    b[(12, 2, 2)] = pipe(['up', 'down'])
    b[(12, 1, 2)] = pipe(['up', 'north'])
    b[(10, 6, 2)] = pipe(['down', 'north'])
    b[(10, 6, 1)] = pipe(['south', 'north'])
    write('reactor/pwr', b)


def tank_level():
    """A tank three high with a Level Transmitter on it, a copper pump turned from behind, a Cable
    Hub and a Mimic Board on a wall."""
    b, data = {}, {}
    plate(b, 7, 7)
    for y, (top, bottom) in enumerate(((False, True), (False, False), (True, False)), 1):
        b[(5, y, 3)] = 'create:fluid_tank[bottom=%s,shape=window,top=%s]' % (str(bottom).lower(), str(top).lower())
        data[(5, y, 3)] = {'id': (8, 'create:fluid_tank'), 'LastKnownPos': (11, [5, y, 3]),
                           **({'Window': (1, 1), 'Size': (3, 1), 'Height': (3, 3), 'TankContent': (10, {})} if y == 1
                              else {'Controller': (11, [5, 1, 3])})}
    b[(5, 2, 2)] = M + 'level_transmitter[facing=north]'
    b[(3, 1, 1)] = M + 'cable_hub'
    b[(4, 1, 3)] = 'create:fluid_pipe[east=true,west=true,north=false,south=false,up=false,down=false,waterlogged=false]'
    b[(3, 1, 3)] = 'create:mechanical_pump[facing=east,waterlogged=false]'
    b[(3, 1, 4)] = 'create:cogwheel[axis=x,waterlogged=false]'
    for x in range(0, 3):
        for y in range(1, 4):
            b[(x, y, 5)] = 'minecraft:white_concrete'
    b[(1, 2, 4)] = M + 'mimic_board[face=wall,facing=north]'
    write('control_room/tank_level', b, data)


def round_plan():
    """The floor plan of the round vessel: a circle 7 across, centred on (5, 5)."""
    return {(5 + dx, 5 + dz) for dx in range(-3, 4) for dz in range(-3, 4) if dx * dx + dz * dz <= 10}


def round_vessel():
    """A round reactor: the same circle on every layer, flat floor and lid, fuel inside, a rod
    drive in the lid, glass on the north side and the controller on the west."""
    b = {}
    plate(b, 11, 11)
    plan = round_plan()
    sides = set()
    for (x, z) in plan:
        for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            if (x + dx, z + dz) not in plan:
                sides.add((x + dx, z + dz))
    # The steps' outer corners are not needed, but filled for looks
    corners = set()
    for (x, z) in sides:
        for dx, dz in ((1, 1), (1, -1), (-1, 1), (-1, -1)):
            p = (x + dx, z + dz)
            if p not in plan and p not in sides and (x + dx, z) in sides | plan and (x, z + dz) in sides | plan:
                corners.add(p)
    for (x, z) in plan:
        b[(x, 1, z)] = M + 'reactor_casing'
        b[(x, 7, z)] = M + 'reactor_casing'
        for y in range(2, 7):
            ix, iz = x - 5, z - 5
            if y <= 5 and (ix + iz) % 2 == 1:
                b[(x, y, z)] = M + 'uranium_fuel_rod'
    for (x, z) in sides | corners:
        for y in range(2, 7):
            b[(x, y, z)] = M + ('reactor_glass' if z <= 3 and 3 <= y <= 5 and (x, z) in sides else 'reactor_casing')
    b[(5, 5, 5)] = M + 'boron_control_rod'
    b[(5, 7, 5)] = M + 'control_rod_drive'
    b[(1, 4, 5)] = M + 'reactor_controller[facing=west]'
    write('reactor/round', b)


def motor(b, drive, out):
    """A Pump Motor: a 3x3 two deep behind the drive, which faces out along axis out ('x+', 'x-', 'y+')."""
    axis, sign = out[0], 1 if out[1] == '+' else -1
    dx, dy, dz = drive
    for layer in range(2):
        for a in (-1, 0, 1):
            for c in (-1, 0, 1):
                if axis == 'y':
                    pos = (dx + a, dy - sign * layer, dz + c)
                else:
                    pos = (dx - sign * layer, dy + a, dz + c)
                if layer == 0 and a == 0 and c == 0:
                    continue
                b[pos] = M + f'pump_motor_casing[axis={axis}]'
    facing = {'y+': 'up', 'x-': 'west', 'x+': 'east'}[out]
    b[drive] = M + f'pump_motor_drive[facing={facing}]'


def water_pump():
    b = {}
    plate(b, 9, 9)
    for x in range(3, 6):
        for y in range(1, 4):
            for z in range(3, 6):
                b[(x, y, z)] = M + 'pump_casing'
    b[(3, 2, 4)] = M + 'pump_nozzle[facing=west,mode=suction]'
    b[(5, 2, 4)] = M + 'pump_nozzle[facing=east,mode=discharge]'
    for x in (0, 1, 2):
        b[(x, 2, 4)] = pipe(('east', 'west'))
    for x in (6, 7, 8):
        b[(x, 2, 4)] = pipe(('east', 'west'))
    motor(b, (4, 5, 4), 'y+')
    b[(4, 6, 4)] = 'create:shaft[axis=y]'
    b[(4, 7, 4)] = 'create:creative_motor[facing=down]'
    write('pumps/water_pump', b)


def internal_pump():
    b = {}
    plate(b, 10, 7)
    box(b, 4, 1, 1, 8, 5, 5)
    for x in range(5, 8):
        for y in range(2, 5):
            b[(x, y, 1)] = M + 'reactor_glass'
            for z in range(2, 5):
                b[(x, y, z)] = M + 'uranium_fuel_rod' if (x + z) % 2 == 1 else 'minecraft:water'
    b[(4, 3, 3)] = M + 'reactor_internal_pump'
    motor(b, (2, 3, 3), 'x-')
    b[(1, 3, 3)] = 'create:shaft[axis=x]'
    b[(0, 3, 3)] = 'create:creative_motor[facing=east]'
    write('reactor/internal_pump', b)


def painting():
    b = {}
    plate(b, 9, 7)
    # Two lines side by side, painted apart: they lie together without joining
    for x in range(1, 8):
        ends = ('east', 'west') if 1 < x < 7 else (('east',) if x == 1 else ('west',))
        b[(x, 1, 1)] = pipe(ends, 'yellow')
        b[(x, 1, 2)] = pipe(ends, 'light_blue')
    # A yellow line meeting a blue one through a joiner
    for x in range(1, 8):
        ends = ('east', 'west') if 1 < x < 7 else (('east',) if x == 1 else ('west',))
        if x == 4:
            b[(x, 1, 4)] = pipe(ends, None, 'industrial_pipe_joiner')
        else:
            b[(x, 1, 4)] = pipe(ends, 'yellow' if x < 4 else 'light_blue')
    write('pipes/painting', b)


def rod_select():
    """A control room desk: a 3 by 2 Rod Select Panel with its Rod Motion Controls, and a cable hub behind."""
    b = {}
    plate(b, 7, 7)
    for x in range(1, 6):
        for z in range(3, 5):
            b[(x, 1, z)] = 'create:andesite_casing'
    for x in range(1, 4):
        for z in range(3, 5):
            b[(x, 2, z)] = M + 'rod_select_panel[face=floor,facing=south]'
    b[(4, 2, 3)] = M + 'rod_motion_controls[face=floor,facing=south]'
    b[(2, 1, 5)] = M + 'cable_hub'
    write('control_room/rod_select', b)


def mimic_board():
    """A wall of empty Mimic Boards, 5 by 3; the scene draws on them."""
    b = {}
    plate(b, 7, 7)
    for x in range(1, 6):
        for y in range(1, 4):
            b[(x, y, 4)] = M + 'mimic_board[face=wall,facing=north]'
    write('control_room/mimic_board', b)


def control_desk():
    """Three desks in a row, and the boards that come down over them; the scene sets controls into them."""
    b = {}
    plate(b, 7, 7)
    for x in range(2, 5):
        b[(x, 1, 3)] = M + 'control_desk[facing=north]'
        for y in (2, 3):
            b[(x, y, 3)] = M + 'mimic_board[face=wall,facing=north]'
    write('control_room/control_desk', b)


def custom_annunciator():
    """Two Custom Annunciators on a wall of casing over a Cable Hub, with Annunciator Controls before them; the scene sets the windows."""
    b = {}
    plate(b, 7, 7)
    for x in range(1, 6):
        for y in range(1, 4):
            b[(x, y, 5)] = 'create:brass_casing'
    for x in (3, 4):
        b[(x, 3, 4)] = M + 'custom_annunciator[face=wall,facing=north]'
    b[(1, 1, 4)] = M + 'cable_hub'
    b[(3, 1, 2)] = M + 'annunciator_controls[face=floor,facing=north]'
    write('control_room/custom_annunciator', b)


def recorders():
    """A Chart Recorder and a Drum Gauge on a wall of casing over a Cable Hub; the scene gives them readings."""
    b = {}
    plate(b, 4, 4)
    for x in range(4):
        for y in (1, 2):
            b[(x, y, 3)] = 'create:andesite_casing'
    b[(3, 2, 2)] = M + 'chart_recorder[face=wall,facing=north]'
    b[(2, 2, 2)] = M + 'drum_gauge[face=wall,facing=north]'
    b[(0, 1, 2)] = M + 'cable_hub'
    write('control_room/recorders', b)


def log_recorder():
    """A Log Recorder and a control panel on a wall of casing, with a Cable Hub; the scene gives it lines."""
    b = {}
    plate(b, 4, 4)
    for x in range(4):
        for y in (1, 2):
            b[(x, y, 3)] = 'create:andesite_casing'
    b[(3, 2, 2)] = M + 'log_recorder[face=wall,facing=north]'
    b[(1, 2, 2)] = M + 'control_panel[face=wall,facing=north]'
    b[(0, 1, 2)] = M + 'cable_hub'
    write('control_room/log_recorder', b)


if __name__ == '__main__':
    vessel(); core(); rods(); steam(); radiation(); turbine()
    piping(); condensers(); cooling_tower(); computer(); gauges(); round_vessel()
    water_pump(); internal_pump(); painting(); plant_gauges(); tank_level(); pressure_tank(); pwr(); spent_fuel(); refuelling(); transfer_tube(); pool_crane(); dry_cask(); reprocessing(); rod_select(); mimic_board(); control_desk(); custom_annunciator(); recorders(); log_recorder()
    water_pump(); internal_pump(); painting(); plant_gauges(); tank_level(); pressure_tank(); spent_fuel(); refuelling(); transfer_tube(); pool_crane(); dry_cask(); reprocessing(); enrichment(); rod_select(); mimic_board(); control_desk(); custom_annunciator(); recorders(); log_recorder()
