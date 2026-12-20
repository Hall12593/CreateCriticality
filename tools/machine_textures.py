"""Draws the machines' textures the way Create builds its own: a dark outline, a bright rim with
breaks in it, a deep inset, and a fill streaked in several shades of one material. Everything here is
drawn from scratch, always the same for the same name. A brass ring always marks where a shaft goes in.

    python3 tools/machine_textures.py    # from the repository root

`finish` is for older flat textures: it streaks their single-colour areas and leaves their shapes.
Run it once on a newly drawn texture, not again on one it has been over."""
import math
import random
from PIL import Image

OUT = 'src/main/resources/assets/criticality/textures/block/'

# Materials, dark to light
ANDESITE = ['#3d4244', '#555b5a', '#6d7471', '#87908b', '#9fa8a2', '#b4beb6', '#cbd4cb']
BRASS = ['#55301a', '#8a5a2c', '#b98446', '#d9a957', '#f0c76c', '#ffe694', '#fff6c4']
COPPER = ['#54261d', '#7f3c2c', '#a4533b', '#c26b4d', '#d78462', '#ea9f80', '#f7c0a4']
BLUED = ['#1d2631', '#2b3847', '#3a4b5e', '#4d6177', '#647b93', '#8199b2', '#a6bbd0']
IRON = ['#17181b', '#24262a', '#32353a', '#42464c', '#555a61', '#6d737a', '#8f959b']
GREEN = ['#1e2b25', '#2e4036', '#3d5346', '#4e6757', '#617c6a', '#7c9683', '#a0b6a3']
PALE = ['#5f6058', '#7d7f75', '#989a8f', '#b0b2a6', '#c5c7ba', '#d7d9cd', '#eaebe1']
CREAM = ['#6b5a3c', '#92805a', '#b3a17a', '#cbbb94', '#dccfab', '#eae0c3', '#f7f1dd']
WOOD = ['#35230f', '#4a3219', '#5d4122', '#70512d', '#836036', '#96713f', '#a98250']
OBSIDIAN = ['#0f0c18', '#1a1528', '#261e39', '#33294a', '#41355c', '#52446f', '#6a5a88']
RED, AMBER, LIME = ['#4d0f0c', '#c8281e', '#ff8a70'], ['#5a3508', '#f0a52a', '#ffe08a'], ['#123d18', '#4fd65a', '#c4ffc0']


def rgba(c):
    return tuple(int(c[i:i + 2], 16) for i in (1, 3, 5)) + (255,)


class Tile:
    def __init__(self, name, base=None):
        self.name, self.rnd = name, random.Random(name)
        self.im = Image.new('RGBA', (16, 16)) if base is None else base.copy()
        self.px = self.im.load()

    def set(self, x, y, c):
        if 0 <= x < 16 and 0 <= y < 16:
            self.px[x, y] = rgba(c)

    def rect(self, x0, y0, x1, y1, c):
        for y in range(y0, y1):
            for x in range(x0, x1):
                self.set(x, y, c)

    def fill(self, x0, y0, x1, y1, m, grain='v', lo=2, hi=4):
        """A material's surface: v and h are boards or brushed plate, d is light running across polished metal."""
        r = self.rnd
        lines = {i: r.randint(lo, hi) for i in range(-16, 33)}
        for i in range(-15, 33):
            if lines[i] == lines[i - 1] and r.random() < .6:
                lines[i] = lo + (lines[i] - lo + 1) % (hi - lo + 1)
        breaks = {(i, j): r.random() for i in range(-16, 33) for j in range(6)}
        for y in range(y0, y1):
            for x in range(x0, x1):
                if grain == 'd':
                    s = lo + round((hi - lo) * (.5 + .5 * math.sin((x + y) * .62 + lines[0])))
                    s += (r.random() < .12) - (r.random() < .12)
                else:
                    i, j = (x, y) if grain == 'v' else (y, x)
                    b = breaks[i, j // 3]
                    s = lines[i] + (b > .8) - (b < .2)
                self.set(x, y, m[max(lo - 1, min(hi + 1, max(0, min(6, s))))])
        return self

    def panel(self, rim, m, box=(0, 0, 16, 16), grain='v', lo=2, hi=4, round_=False):
        x0, y0, x1, y1 = box
        r = self.rnd
        for y in range(y0, y1):
            for x in range(x0, x1):
                e = min(x - x0, y - y0, x1 - 1 - x, y1 - 1 - y)
                if e == 0:
                    dark = x == x1 - 1 or y == y1 - 1
                    self.set(x, y, rim[0 if dark and r.random() < .6 else 1 if r.random() < .75 else 2])
                elif e == 1:
                    lit = (x == x0 + 1 or y == y0 + 1) and not (x == x1 - 2 or y == y1 - 2)
                    self.set(x, y, rim[r.choice((5, 5, 6, 4)) if lit else r.choice((3, 3, 4, 2))])
        self.rect(x0 + 2, y0 + 2, x1 - 2, y1 - 2, m[max(0, lo - 2)])
        self.fill(x0 + 3, y0 + 3, x1 - 3, y1 - 3, m, grain, lo, hi)
        for i in range(y0 + 3, y1 - 2):
            self.set(x1 - 3, i, m[max(0, lo - 1)])
        for i in range(x0 + 3, x1 - 2):
            self.set(i, y1 - 3, m[max(0, lo - 1)])
        if round_:
            for x, y in ((x0 + 2, y0 + 2), (x1 - 3, y0 + 2), (x0 + 2, y1 - 3), (x1 - 3, y1 - 3)):
                self.set(x, y, rim[2])
        return self

    def bolts(self, m, *at):
        for x, y in at:
            self.set(x, y, m[6]); self.set(x + 1, y + 1, m[0])
            self.set(x + 1, y, m[3]); self.set(x, y + 1, m[2])
        return self

    def rivets(self, m, *at):
        for x, y in at:
            self.set(x, y, m[6])
            if y < 15: self.set(x, y + 1, m[0])
        return self

    def ring(self, m, r0, r1, inside=None, cx=7.5, cy=7.5):
        """A turned ring, lit from the top left, around something dark."""
        for y in range(16):
            for x in range(16):
                d = math.hypot(x - cx, y - cy)
                if r0 <= d < r1:
                    lit = -(x - cx + y - cy) / (d * 1.415)
                    if d > r1 - 1: s = 2 + round(lit * 1.4)
                    else: s = 4 + round(lit * 2)
                    self.set(x, y, m[max(0, min(6, s))])
                elif d < r0 and inside:
                    s = 2 if d > r0 - 1 else 1 if d > r0 - 2 else 0
                    self.set(x, y, inside[s])
        return self

    def shaft(self, m=BRASS):
        """The bearing a shaft goes into: a brass ring round the opening the model draws behind it."""
        self.ring(m, 3.4, 5.6)
        for y in range(5, 11):
            for x in range(5, 11):
                self.px[x, y] = (0, 0, 0, 0)
        for i in range(4, 12):
            for x, y in ((i, 4), (i, 11), (4, i), (11, i)):
                if self.px[x, y][3] == 0 or math.hypot(x - 7.5, y - 7.5) < 4.6:
                    self.set(x, y, m[1])
        return self

    def louvres(self, x0, y0, x1, y1, m):
        self.rect(x0, y0, x1, y1, m[0])
        for y in range(y0, y1):
            for x in range(x0 + 1, x1 - 1):
                if (y - y0) % 2:
                    self.set(x, y, m[4 if x < (x0 + x1) // 2 and self.rnd.random() < .8 else 3])
        return self

    def hazard(self, x0, y0, x1, y1):
        for y in range(y0, y1):
            for x in range(x0, x1):
                on = (x + y) // 2 % 2
                self.set(x, y, ('#e8b92e' if y == y0 else '#c08f1d') if on else ('#2b2a28' if y == y0 else '#1b1a19'))
        return self

    def lamp(self, x, y, c, rim=IRON):
        self.rect(x - 1, y - 1, x + 3, y + 3, rim[1])
        self.rect(x, y, x + 2, y + 2, c[1]); self.set(x, y, c[2]); self.set(x + 1, y + 1, c[0])
        return self

    def word(self, rows, x0, y0, c):
        for y, row in enumerate(rows):
            for x, ch in enumerate(row):
                if ch != '.':
                    self.set(x0 + x, y0 + y, c)
        return self

    def save(self):
        self.im.save(OUT + self.name + '.png')


ARROW = ['...XX...', '..XXXX..', '.XX..XX.', '...XX...', '...XX...', '...XX...']
CORNERS = ((1, 1), (14, 1), (1, 14), (14, 14))


def machines():
    t = []

    def tile(name):
        t.append(Tile(name))
        return t[-1]

    # ── Plant Anchor: brass over obsidian, an ender eye in each side ──
    a = tile('plant_anchor_side').panel(BRASS, OBSIDIAN, grain='d', lo=1, hi=3, round_=True)
    a.ring(BRASS, 3, 4.6, ['#03231a', '#0b4434', '#12644c'])
    a.rect(6, 6, 10, 10, '#1f8a68'); a.rect(7, 6, 9, 10, '#4fe0a0'); a.rect(7, 7, 9, 9, '#06231b'); a.set(6, 6, '#c8ffe6'); a.set(7, 6, '#c8ffe6')
    tile('plant_anchor_end').panel(BRASS, OBSIDIAN, grain='d', lo=1, hi=3, round_=True).ring(BRASS, 1.6, 3.2, IRON).rivets(BRASS, (4, 4), (11, 4), (4, 11), (11, 11))
    tile('plant_anchor_port').panel(BRASS, OBSIDIAN, grain='d', lo=1, hi=3, round_=True).shaft()

    # ── Radio Base: an andesite cabinet, copper coil on top ──
    a = tile('radio_base_side').panel(ANDESITE, IRON, grain='h', lo=2, hi=3)
    a.louvres(3, 4, 10, 9, IRON).hazard(3, 11, 13, 13).lamp(11, 5, LIME); a.rect(11, 9, 13, 10, BRASS[4])
    tile('radio_base_port').panel(ANDESITE, IRON, grain='h', lo=2, hi=3).shaft()
    tile('radio_base_top').panel(ANDESITE, IRON, grain='h', lo=2, hi=3).ring(COPPER, 3.6, 5.2).ring(COPPER, 1.6, 2.9, IRON)

    # ── Plotter: a brass instrument on a wooden case. The renderer draws the paper in the top's window ──
    tile('plotter_side').panel(BRASS, WOOD, (0, 4, 16, 16), grain='h', lo=1, hi=3)
    t[-1].rect(0, 0, 16, 4, WOOD[1]); t[-1].louvres(5, 8, 11, 12, WOOD)
    a = tile('plotter_front').panel(BRASS, WOOD, (0, 4, 16, 16), grain='h', lo=1, hi=3)
    a.rect(0, 0, 16, 4, WOOD[1])
    a.rect(2, 6, 14, 9, IRON[0]); a.rect(3, 7, 13, 9, CREAM[6]); a.rect(3, 8, 13, 9, CREAM[5])
    for x in (4, 6, 7, 10, 11): a.set(x, 8 if x % 2 else 7, '#b03a2e' if x < 8 else '#3a62b0')
    a.lamp(4, 11, RED, BRASS).lamp(10, 11, ['#12285c', '#3f74e0', '#b4cdff'], BRASS); a.set(7, 12, LIME[1]); a.set(8, 12, LIME[0])
    a = tile('plotter_top').panel(BRASS, IRON); a.rect(2, 2, 14, 14, '#1c1d20')

    # ── Panel Relay: a coil behind glass over three brass terminals ──
    for on in (False, True):
        a = tile('panel_relay' + ('_on' if on else '')).panel(ANDESITE, WOOD, grain='v', lo=1, hi=3)
        a.rect(4, 3, 12, 9, IRON[0])
        for x in range(5, 11):
            for y in range(4, 8): a.set(x, y, (RED[2] if y == 4 else RED[1]) if on and x % 2 else COPPER[5 if y == 4 else 4] if x % 2 else COPPER[1])
        a.set(5, 4, '#f4fbff'); a.set(11, 3, IRON[3])
        for x in (4, 7, 10): a.bolts(BRASS, (x, 10))
    tile('panel_relay_top').panel(ANDESITE, WOOD, grain='v', lo=1, hi=3).ring(BRASS, 1.2, 2.8, RED[::-1])

    # ── Steam Vent: blued foot, a copper-banded stack, an iron grating ──
    tile('steam_vent_base').panel(BLUED, BLUED, grain='h', lo=2, hi=4)
    for p in ((2, 2), (12, 2), (2, 12), (12, 12)): t[-1].bolts(ANDESITE, p)
    a = tile('steam_vent_side').fill(3, 0, 13, 10, ANDESITE, 'v', 2, 5)
    for y in (1, 7):
        for x in range(3, 13): a.set(x, y, COPPER[5 if 4 < x < 8 else 3]); a.set(x, y + 1, COPPER[2 if x < 11 else 1])
    for x in (4, 8, 11): a.rivets(COPPER, (x, 1), (x, 7))
    for y in range(3, 7):
        for x in (5, 9): a.set(x, y, '#7a4a30')
    for y in range(10): a.set(3, y, ANDESITE[1]); a.set(12, y, ANDESITE[1])
    a = tile('steam_vent_top').panel(ANDESITE, IRON, (3, 3, 13, 13)); a.rect(5, 5, 11, 11, '#0b0c0e')
    for x in (6, 8, 10): a.rect(x, 5, x + 1, 11, IRON[4]); a.set(x, 5, IRON[6])

    # ── Nitrogen Generator ──
    tile('nitrogen_generator_side').panel(BLUED, BLUED, (2, 4, 14, 13), grain='h', lo=2, hi=4).louvres(5, 7, 11, 10, IRON)
    a = tile('nitrogen_generator_top').panel(BLUED, BLUED, (2, 4, 14, 11), grain='h', lo=2, hi=4)
    tile('nitrogen_generator_hub').panel(BLUED, BLUED, (4, 4, 12, 13), grain='h', lo=2, hi=3)
    t[-1].rect(5, 5, 11, 11, IRON[0])
    tile('nitrogen_generator_bearing').panel(BRASS, BRASS, (3, 3, 13, 13), grain='d', lo=3, hi=4).rivets(BRASS, (4, 4), (11, 4), (4, 11), (11, 11))
    # The model shows 5 by 13 of the tower, 5 by 5 of its cap and 4 by 10 of the grille between them
    a = tile('nitrogen_generator_tower')
    for x, s in enumerate([1, 4, 6, 4, 2]):
        for y in range(13):
            m, k = (IRON, s) if 1 <= y < 4 else (BRASS, s) if y in (0, 4, 11) else (PALE, s)
            a.set(x, y, m[max(0, k - self_noise(a, .25) - (y in (5, 12)))])
    for y in (7, 8, 9):
        for x in (1, 2, 3): a.set(x, y, IRON[1] if x != 2 or y == 8 else PALE[6])
    a = tile('nitrogen_generator_cap').panel(IRON, IRON, (0, 0, 5, 5), lo=2, hi=3)
    a.rect(1, 1, 4, 4, BRASS[3]); a.rect(1, 1, 3, 2, BRASS[6]); a.set(1, 2, BRASS[5]); a.set(2, 2, IRON[0]); a.set(3, 3, BRASS[1])
    a = tile('nitrogen_generator_grille').fill(0, 0, 4, 10, ANDESITE, 'v', 3, 4)
    for y in range(1, 9, 2): a.rect(0, y, 4, y + 1, IRON[0]); a.rect(0, y + 1, 4, y + 2, ANDESITE[5 if y < 5 else 4]); a.set(3, y + 1, ANDESITE[2])

    # ── Industrial Pump (its model shows 2 to 14) and the valves ──
    a = tile('industrial_pump_side').panel(BLUED, BLUED, (2, 2, 14, 14), grain='v', lo=1, hi=3)
    a.hazard(5, 12, 11, 13).word(ARROW, 4, 5, BRASS[1]).word(ARROW, 4, 4, BRASS[4]); a.set(7, 4, BRASS[6]); a.set(6, 5, BRASS[6])
    tile('industrial_pump_end').panel(BLUED, IRON, (2, 2, 14, 14), grain='d', lo=2, hi=4).ring(BLUED, 3.2, 4.6, IRON)
    a = tile('valve_body').panel(BLUED, BLUED, (1, 2, 15, 14), grain='h', lo=2, hi=4)
    a.hazard(4, 4, 12, 6).rivets(COPPER, (4, 8), (7, 8), (11, 8))
    for x in (4, 7, 11): a.set(x, 10, '#7a4a30')
    tile('check_valve').panel(BLUED, BLUED, (3, 3, 13, 13), grain='h', lo=2, hi=3)
    t[-1].word(ARROW, 4, 6, BLUED[0]).word(ARROW, 4, 5, PALE[6])
    a = tile('valve_bonnet'); a.fill(0, 0, 16, 16, ANDESITE, 'h', 2, 4); a.panel(ANDESITE, ANDESITE, (5, 5, 11, 11), lo=3, hi=4)
    for x in range(5, 11): a.set(x, 0, ANDESITE[6 if x < 8 else 4]); a.set(x, 2, ANDESITE[1]); a.set(x, 1, ANDESITE[6] if x % 2 else ANDESITE[2])
    a = tile('relief_valve').fill(0, 0, 16, 16, BRASS, 'd', 2, 5); a.panel(BRASS, BRASS, (5, 5, 11, 11), grain='d', lo=3, hi=5)
    for i in range(16):
        a.set(i, 8, RED[1] if 5 <= i < 11 else a_hex(a.px[i, 8]))

    # ── Big pumps ──
    a = tile('pump_casing').panel(BLUED, BLUED, grain='h', lo=1, hi=3)
    a.rect(0, 7, 16, 9, BLUED[0])
    for x in range(1, 16, 3): a.bolts(ANDESITE, (x, 7))
    tile('pump_motor_casing_end').panel(GREEN, GREEN, grain='d', lo=2, hi=4).rivets(ANDESITE, (3, 3), (12, 3), (3, 11), (12, 11)).ring(GREEN, 2.2, 4, IRON)
    tile('pump_motor_drive_front').panel(GREEN, GREEN, grain='d', lo=2, hi=4).rivets(ANDESITE, (2, 12), (13, 12)).shaft()
    side = [1, 5, 4, 0]
    for name in ('pump_motor_casing_side', 'pump_motor_drive_side'):
        a = tile(name)
        for x in range(16):
            for y in range(16):
                a.set(x, y, GREEN[max(0, side[x % 4] - (y == 15) - (x % 4 in (1, 2) and self_noise(a, .18)))])
    a.panel(BRASS, BRASS, (3, 4, 13, 12), grain='d', lo=2, hi=4); a.rect(5, 6, 11, 7, BRASS[0]); a.rect(5, 8, 9, 9, BRASS[0]); a.set(10, 8, RED[1])

    # ── Cabinets, frames and small things ──
    tile('alarm_base').panel(ANDESITE, IRON, (4, 4, 12, 12), lo=2, hi=3)
    a = t[-1]; a.fill(4, 15, 12, 16, ANDESITE, 'h', 3, 4); a.rect(6, 0, 10, 1, ANDESITE[3]); a.rect(6, 6, 10, 10, IRON[2])
    tile('core_heat_display_side').panel(ANDESITE, IRON, grain='h', lo=2, hi=3).louvres(4, 5, 12, 11, IRON).rivets(ANDESITE, (3, 3), (12, 3), (3, 12), (12, 12))
    a = tile('terminal_body').fill(0, 0, 16, 16, CREAM, 'h', 3, 4); a.panel(CREAM, CREAM, (1, 1, 15, 15), grain='h', lo=2, hi=3)
    for x in range(1, 15): a.set(x, 13, CREAM[5]); a.set(x, 15, CREAM[1]); a.set(x, 14, CREAM[3])
    a = tile('terminal_door').panel(CREAM, CREAM, (2, 2, 14, 14), grain='h', lo=3, hi=4).louvres(5, 5, 11, 10, CREAM); a.rect(6, 11, 10, 12, IRON[1]); a.set(9, 11, LIME[1])
    a = tile('cooling_tower_basin_side').fill(0, 0, 16, 16, PALE, 'h', 2, 3)
    for x in range(16):
        a.set(x, 0, BLUED[5 if x % 5 else 4]); a.set(x, 1, BLUED[3]); a.set(x, 2, PALE[0]); a.set(x, 15, PALE[0]); a.set(x, 9, PALE[1])
    for x, l in ((2, 4), (7, 6), (12, 3)): a.rect(x, 3, x + 1, 3 + l, '#7d8a86')
    a.rivets(BLUED, (3, 0), (8, 0), (13, 0))
    tile('dry_cask_bottom').fill(0, 0, 16, 16, IRON, 'd', 2, 4).ring(IRON, 4.5, 6.4)
    a = tile('cable_hub').panel(ANDESITE, IRON, (3, 3, 13, 13), lo=2, hi=3)
    for p in ((5, 5), (9, 5), (5, 9), (9, 9)): a.bolts(BRASS, p)
    a.set(7, 7, '#c8ffe6'); a.set(8, 7, '#2fa070'); a.set(7, 8, '#2fa070'); a.set(8, 8, '#12513b')
    # The inside of a shaft opening: dark towards the back
    a = tile('shaft_port_inner').fill(0, 0, 16, 16, IRON, 'v', 0, 1)
    for x in range(16): a.set(x, 0, BRASS[2 if x % 4 else 1]); a.set(x, 1, IRON[2])

    for a in t:
        a.save()
    return [a.name for a in t]


def self_noise(tile, share):
    return tile.rnd.random() < share


def a_hex(c):
    return '#%02x%02x%02x' % tuple(c[:3])


# Textures whose drawing is right but whose plates are one flat colour
FLAT = ['black_box', 'reactor_data_port', 'industrial_pipe', 'industrial_pipe_flange', 'industrial_pipe_joiner', 'level_transmitter_front',
        'level_transmitter_side', 'crane_rail_top', 'crane_rail_side', 'spent_fuel_rack', 'rod_lever_base', 'rod_lever_handle', 'radio_mast',
        'fuel_transfer_tube', 'dry_cask_side', 'dry_cask_top', 'steam_turbine_side', 'steam_turbine_top', 'pump_nozzle_suction',
        'pump_nozzle_discharge', 'control_rod_drive_bottom', 'core_heat_display', 'reactor_computer', 'cooling_tower_basin_top',
        'crane_girder_side', 'crane_truck_side', 'crane_truck_top', 'crane_trolley_top', 'crane_trolley_flank', 'rod_gripper', 'radio_antenna']


def finish(names):
    """Breaks up single-colour areas with short streaks a shade lighter or darker, lighter towards
    their top left edge and darker towards the bottom right one."""
    for name in names:
        im = Image.open(OUT + name + '.png').convert('RGBA')
        src, px, r = im.copy().load(), im.load(), random.Random(name)
        w, h = im.size
        streak = {}
        for y in range(h):
            for x in range(w):
                c = src[x, y]
                if c[3] < 255:
                    continue
                same = lambda a, b: 0 <= a < w and 0 <= b < h and src[a, b] == c
                n = sum(same(x + i, y + j) for i, j in ((1, 0), (-1, 0), (0, 1), (0, -1)))
                if n < 2:
                    continue
                k = (x // 3 + y * 7, y, c)
                f = streak.setdefault(k, r.choice((-.13, -.07, 0, 0, .07, .13)))
                f += r.choice((-.03, 0, .03))
                if not same(x, y - 1) and y: f += .08
                if not same(x, y + 1) and y < h - 1: f -= .1
                # Lighter is warmer, darker is cooler, as in Create's own ramps
                px[x, y] = tuple(max(0, min(255, round(v * (1 + f * k2) + (6 * f if v > 8 else 0)))) for v, k2 in zip(c[:3], (1.1, 1, .85))) + (255,)
        im.save(OUT + name + '.png')


def rod_drive_top():
    """The reactor machines' top: its steel frame stays, its bearing becomes brass."""
    Tile('control_rod_drive_top', Image.open(OUT + 'reactor_casing.png').convert('RGBA')).shaft().save()


if __name__ == '__main__':
    machines()
    rod_drive_top()
