"""Draws the machines' textures the way Create builds its own: a dark outline, a bright rim with
breaks in it, a deep inset, and a fill streaked in several shades of one material. Everything here is
drawn from scratch, always the same for the same name. A brass ring always marks where a shaft goes in.

    python3 tools/machine_textures.py    # from the repository root

`finish` is for older flat textures: it streaks their single-colour areas and leaves their shapes.
Run it once on a newly drawn texture, not again on one it has been over."""
import math
import os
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


def tone(m, s):
    """A shade between two steps of a material: Create's surfaces stay within about two steps."""
    s = max(0, min(6, s))
    i = min(5, int(s)); k = s - i
    a, b = rgba(m[i]), rgba(m[i + 1])
    return '#%02x%02x%02x' % tuple(round(p + (q - p) * k) for p, q in zip(a[:3], b[:3]))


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
        r, mid, wide = self.rnd, (lo + hi) / 2, (hi - lo) * .32 + .12
        if grain == 'd':
            start = r.random() * 4
            for y in range(y0, y1):
                for x in range(x0, x1):
                    self.set(x, y, tone(m, mid + wide * math.sin((x + y) * .42 + start) + (.22 if (x + y) % 11 == 0 else 0)))
            return self
        # Boards two or three pixels wide: a light edge, its own shade, a dark seam; a worn patch here and there
        i, hi_, last = (x0, x1, None) if grain == 'v' else (y0, y1, None)
        span = (y0, y1) if grain == 'v' else (x0, x1)
        while i < hi_:
            n = min(r.choice((2, 3, 3)), hi_ - i)
            own = r.choice([k for k in (-1, -.4, .3, .9) if k != last]); last = own
            worn, at = r.randint(2, 4), r.randint(span[0], max(span[0], span[1] - 3))
            for k in range(n):
                for j in range(*span):
                    s = mid + wide * own + (.28 if k == 0 else 0) - (.75 if k == n - 1 and i + n < hi_ else 0)
                    if at <= j < at + worn and k < n - 1 + (n == 1): s += .4 if own < 0 else -.35
                    x, y = (i + k, j) if grain == 'v' else (j, i + k)
                    self.set(x, y, tone(m, s))
            i += n
        return self

    def panel(self, rim, m, box=(0, 0, 16, 16), grain='v', lo=2, hi=4, round_=False):
        """A framed plate: a dark edge, a lit rim in runs of one shade, and the surface set in with the rim's shadow on it."""
        x0, y0, x1, y1 = box
        r = self.rnd
        run = [r.choice((-.45, -.15, .15, .4)) for _ in range(64)]
        for y in range(y0, y1):
            for x in range(x0, x1):
                e = min(x - x0, y - y0, x1 - 1 - x, y1 - 1 - y)
                if e > 1: continue
                low = y == y1 - 1 - e or x == x1 - 1 - e
                along = (x if y in (y0 + e, y1 - 1 - e) else y + 9) // 3 + e * 16 + (32 if low else 0)
                self.set(x, y, tone(rim, ((1.1 if low else 2.3) if e == 0 else (3.3 if low else 5)) + run[along]))
        for x, y in ((x0 + 1, y0 + 1),):
            self.set(x, y, rim[6])
        self.fill(x0 + 2, y0 + 2, x1 - 2, y1 - 2, m, grain, lo, hi)
        base = (lo + hi) / 2
        for i in range(y0 + 2, y1 - 2):
            self.set(x0 + 2, i, tone(m, base - 1.5)); self.set(x1 - 3, i, tone(m, base - 1.1))
        for i in range(x0 + 2, x1 - 2):
            self.set(i, y0 + 2, tone(m, base - 1.7)); self.set(i, y1 - 3, tone(m, base - .9))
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
                    self.set(x, y, tone(m, 2.1 + lit * 1.2 if d > r1 - 1 else 3.9 + lit * 1.8))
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
                    self.set(x, y, tone(m, 4.4 - (x - x0) * 1.2 / (x1 - x0)))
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
    a = tile('steam_vent_side')
    for x in range(3, 13):
        s = [.9, 2.4, 4.2, 5.2, 4.6, 3.8, 3.2, 2.6, 1.8, .8][x - 3]
        for y in range(10): a.set(x, y, tone(ANDESITE, s - (.9 if y in (3, 9) else 0) - (.5 if y == 5 and x % 3 else 0)))
        for y in (1, 2, 7, 8): a.set(x, y, tone(COPPER, s + (.5 if y in (1, 7) else -.7)))
    a.rivets(COPPER, (5, 1), (10, 1), (5, 7), (10, 7))
    a = tile('steam_vent_top').panel(ANDESITE, IRON, (3, 3, 13, 13)); a.rect(5, 5, 11, 11, '#0b0c0e')
    for x in (6, 8, 10): a.rect(x, 5, x + 1, 11, IRON[4]); a.set(x, 5, IRON[6])

    # ── Nitrogen Generator ──
    tile('nitrogen_generator_side').fill(0, 0, 16, 16, BLUED, 'h', 1, 3).panel(BLUED, BLUED, (2, 4, 14, 13), grain='h', lo=2, hi=4).louvres(5, 7, 11, 10, IRON)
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
    tile('industrial_pump_end').panel(BLUED, BLUED, (2, 2, 14, 14), grain='h', lo=1, hi=3).ring(ANDESITE, 3, 4.4, IRON).rivets(BLUED, (5, 5), (10, 5), (5, 10), (10, 10))
    a = tile('valve_body').panel(BLUED, BLUED, (1, 2, 15, 14), grain='h', lo=2, hi=4)
    a.hazard(3, 10, 13, 12).rivets(ANDESITE, (3, 4), (12, 4), (3, 8), (12, 8))
    a.rect(5, 5, 11, 9, BRASS[1]); a.rect(5, 5, 11, 8, BRASS[3]); a.rect(5, 5, 10, 6, BRASS[5]); a.rect(6, 6, 10, 7, BRASS[0]); a.rect(6, 8, 9, 9, BRASS[0])
    tile('check_valve').fill(0, 0, 16, 16, BLUED, 'h', 1, 3).panel(BLUED, BLUED, (3, 3, 13, 13), grain='h', lo=2, hi=3)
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
                a.set(x, y, tone(GREEN, [.6, 4.6, 3.5, 1.4][x % 4] + .5 * math.sin(y * .5 + x // 4) - (y == 15)))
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


ITEMS = 'src/main/resources/assets/criticality/textures/item/'
# Item icons drawn in flat colours: the suit, and the instruments
FLAT_ITEMS = ['hazmat_helmet', 'hazmat_chestplate', 'hazmat_leggings', 'hazmat_boots', 'geiger_side', 'annunciator_controls', 'mode_panel',
              'switch_panel', 'scram_button', 'rod_select_panel', 'incomplete_rod_select_panel', 'rod_motion_controls', 'setpoint_keypad', 'trip_breaker',
              'source_range_monitor', 'radio_detector', 'black_box_locator', 'machine_gauge', 'reactor_gauge', 'rod_gauge', 'annunciator_panel',
              'custom_annunciator', 'paint_roller']


def model(names):
    """Gives each flat area of an icon a lit top left edge, a shaded bottom right one and a fall-off in
    between; a suit gets a dark outline too. Once for each drawing, like `finish`."""
    for name in names:
        im = Image.open(ITEMS + name + '.png').convert('RGBA')
        src, px, (w, h), seen = im.copy().load(), im.load(), im.size, set()
        for sy in range(h):
            for sx in range(w):
                if (sx, sy) in seen or src[sx, sy][3] < 255: continue
                area, c = [(sx, sy)], src[sx, sy]; seen.add((sx, sy))
                for x, y in area:
                    for p in ((x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1)):
                        if 0 <= p[0] < w and 0 <= p[1] < h and p not in seen and src[p] == c: seen.add(p); area.append(p)
                if len(area) < 4: continue
                inside, top = set(area), min(y for _, y in area)
                tall = max(1, max(y for _, y in area) - top)
                for x, y in area:
                    k = .07 - .14 * (y - top) / tall
                    if (x, y - 1) not in inside or (x - 1, y) not in inside: k += .13
                    if (x, y + 1) not in inside or (x + 1, y) not in inside: k -= .17
                    if name.startswith('hazmat') and any(not (0 <= a < w and 0 <= b < h) or src[a, b][3] == 0 for a, b in ((x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1))):
                        k = -.42 if (x, y + 1) not in inside or (x + 1, y) not in inside else -.24
                    px[x, y] = tuple(max(0, min(255, round(v + (255 - v) * k * .9 if k > 0 else v * (1 + k * t)))) for v, t in zip(c[:3], (.9, 1.05, 1.15))) + (255,)
        im.save(ITEMS + name + '.png')


def controls():
    """Icons of the two levers, as they sit on a panel. The knob's and the button's are older and kept."""
    def plate(name):
        a = Tile(name)
        for y in range(1, 15):
            for x in range(1, 15):
                e = min(x - 1, y - 1, 14 - x, 14 - y)
                low = x == 14 - e or y == 14 - e
                a.set(x, y, tone(IRON, (.6 if low else 2) if e == 0 else (2 if low else 4.4) if e == 1 else 2.7 + .25 * ((y * 5) % 3 - 1)))
        return a
    def handle(a, cells, tip):
        for x, y in cells: a.set(x, y, '#1e1f22')
        for x, y in cells:
            if (x, y - 1) not in cells: a.set(x, y, '#45474c')
        a.set(*tip, '#e8e4d6')

    a = plate('speed_lever')
    for x, y in ((3, 8), (4, 5), (7, 3), (8, 3), (12, 8)): a.set(x, y, '#e8e4d6')
    a.set(11, 5, '#ffd060')
    a.rect(6, 9, 10, 13, '#5a6068')
    handle(a, [(x, y) for x, y in ((7, 10), (8, 10), (7, 11), (8, 11), (8, 9), (9, 9), (9, 10), (9, 8), (10, 8), (10, 9), (10, 7), (11, 7))], (10, 7))
    out = [a]
    a = plate('switch_lever')
    for x, c, on in ((4, LIME, True), (10, RED, False)):
        a.rect(x, 4, x + 2, 6, c[1] if on else c[0]); a.set(x, 4, c[2] if on else '#7a2a22')
    for x, y in ((5, 8), (6, 7), (7, 7), (8, 7), (9, 7), (10, 8)): a.set(x, y, '#e8e4d6')
    a.rect(6, 9, 10, 13, '#5a6068')
    handle(a, [(7, 10), (8, 10), (7, 11), (8, 11), (7, 9), (6, 9), (6, 10), (5, 8), (6, 8), (5, 9)], (5, 8))
    out.append(a)
    a = plate('breaker_control')
    for x, c, on in ((4, LIME, True), (10, RED, False)):
        a.rect(x, 4, x + 2, 6, c[1] if on else c[0]); a.set(x, 4, c[2] if on else '#7a2a22')
    for x, c in ((3, ['#1f4d2b', '#2f7040', '#4f9a62']), (9, ['#6a1c17', '#9a2c24', '#c8503f'])):
        a.rect(x, 7, x + 4, 12, '#1b1c1f'); a.rect(x, 7, x + 4, 11, c[1]); a.rect(x, 7, x + 4, 8, c[2]); a.rect(x, 10, x + 4, 11, c[0])
    a.set(4, 8, '#e8e4d6'); a.set(4, 9, '#e8e4d6'); a.rect(10, 8, 12, 10, '#e8e4d6')
    out.append(a)
    for a in out: a.im.save(ITEMS + a.name + '.png')


def recorders():
    """Icons of the Chart Recorder and the Drum Gauge, as they hang on a wall."""
    def plate(name):
        a = Tile(name)
        for y in range(16):
            for x in range(16):
                low = y == 15 or x == 15 and y > 0
                a.set(x, y, tone(IRON, 1 if low else 4.6 if x == 0 or y == 0 else 2.6 + .25 * ((y * 5) % 3 - 1)))
        return a
    a = plate('chart_recorder')
    a.rect(2, 1, 14, 3, CREAM[5]); a.rect(4, 2, 11, 3, '#6b6454'); a.rect(1, 4, 15, 12, '#17181b')
    a.rect(2, 5, 11, 11, CREAM[6]); a.rect(2, 7, 11, 10, '#d3e2b4'); a.rect(2, 6, 11, 7, '#d8564a'); a.rect(12, 5, 14, 11, CREAM[4])
    a.rect(12, 5, 13, 7, '#c2301f'); a.rect(12, 7, 13, 11, '#4e9a3c')
    for x, y in ((2, 9), (3, 9), (4, 8), (5, 8), (6, 7), (7, 8), (8, 9), (9, 8), (10, 8)): a.set(x, y, '#27407e')
    a.set(11, 8, '#2c3036')
    a.rect(2, 13, 11, 15, '#15181a'); a.rect(6, 13, 10, 14, '#ffc860'); a.rect(12, 13, 14, 15, '#c8281e'); a.set(12, 13, '#ff8a70')
    out = [a]
    a = plate('drum_gauge')
    for x, at in ((1, 8), (6, 6), (11, 9)):
        a.rect(x, 1, x + 4, 3, CREAM[5]); a.rect(x, 4, x + 4, 12, '#17181b')
        for y in range(5, 11):
            k = (3.1, 4.6, 5.8, 5.8, 4.6, 3.1)[y - 5]
            a.rect(x + 1, y, x + 4, y + 1, tone(CREAM, k))
            a.set(x, y, '#c2301f' if y < at - 2 else '#4e9a3c')
            if (y + at) % 3 == 0: a.rect(x + 2, y, x + 4, y + 1, '#3a3630')
        a.rect(x + 1, 8, x + 4, 9, '#c2301f')
        a.rect(x, 13, x + 4, 15, '#15181a'); a.rect(x, 13, x + 2, 14, '#ffc860'); a.set(x + 3, 13, '#c8281e')
    out.append(a)
    for a in out: a.im.save(ITEMS + a.name + '.png')


def log_recorder():
    """Icons of the Log Recorder, as it hangs on a wall, and of the paper torn off it."""
    a = Tile('log_recorder')
    for y in range(16):
        for x in range(16):
            low = y == 15 or x == 15 and y > 0
            a.set(x, y, tone(IRON, 1 if low else 4.6 if x == 0 or y == 0 else 2.6 + .25 * ((y * 5) % 3 - 1)))
    a.rect(1, 2, 15, 11, '#17181b'); a.rect(2, 3, 14, 10, CREAM[6])
    for y, runs, c in ((3, ((3, 8), (9, 12)), '#27407e'), (5, ((3, 6), (7, 13)), '#b3241a'), (7, ((3, 9), (10, 12)), '#27407e'), (9, ((3, 7),), '#1c1c1c')):
        for x0, x1 in runs: a.rect(x0, y, x1, y + 1, c)
    a.rect(1, 10, 15, 13, '#1e1f22'); a.rect(2, 11, 14, 12, '#8a9096'); a.rect(7, 10, 10, 13, '#2c3036'); a.rect(7, 10, 10, 11, '#b3241a')
    a.rect(2, 13, 4, 15, '#17181b'); a.set(2, 13, '#7be05a'); a.rect(12, 13, 14, 15, '#5a6068')
    a.im.save(ITEMS + a.name + '.png')
    a = Tile('log_printout')
    for y in range(1, 15):
        x0 = 3
        for x in range(x0, 13): a.set(x, y, tone(CREAM, 5.6 if y % 4 in (1, 2) else 5) if x not in (3, 12) else CREAM[4])
        if y % 2: a.set(3, y, '#6b6454'); a.set(12, y, '#6b6454')
    # Torn along the top and bottom
    for x in range(3, 13):
        if x % 2: a.px[x, 1] = (0, 0, 0, 0)
        elif x % 4: a.px[x, 14] = (0, 0, 0, 0)
    for y, runs, c in ((3, ((5, 8), (9, 11)), '#27407e'), (5, ((5, 7), (8, 11)), '#b3241a'), (7, ((5, 9),), '#27407e'), (9, ((5, 7), (8, 10)), '#1c1c1c'), (11, ((5, 10),), '#b3241a')):
        for x0, x1 in runs: a.rect(x0, y, x1, y + 1, c)
    a.im.save(ITEMS + a.name + '.png')


def grey_rods():
    """The fuel rods as they are in a real plant, for the resource pack the greyFuelRods setting puts on: a bundle of thin
    metal tubes in spacer grids. MOX has an orange ring, spent fuel is stained from its time in the core."""
    out = 'src/main/resources/resourcepacks/grey_fuel_rods/assets/criticality/textures/'
    os.makedirs(out + 'block', exist_ok=True); os.makedirs(out + 'item', exist_ok=True)
    clean = ('#c3c9ce', '#8d959c', '#6a7178', '#dfe4e7', '#4b5157')
    stained = ('#7b7670', '#57524d', '#3f3b38', '#8c867e', '#2b2826')
    for name, (lit, shade, dark, edge, gap) in (('uranium_fuel_rod', clean), ('mox_fuel_rod', clean), ('spent_fuel_rod', stained)):
        a = Tile(name)
        for y in range(16):
            for x in range(4, 12):
                # Four tubes side by side, each with a lit side and one in shadow, the last one turning away
                a.set(x, y, (lit if x < 10 else shade) if x % 2 == 0 else (shade if x < 11 else dark))
            if y % 8 == 3:
                for x in range(4, 12): a.set(x, y, edge if x < 11 else shade)
            if y % 8 == 4:
                for x in range(4, 12): a.set(x, y, dark if x % 2 else shade)
            if y % 8 == 5:
                for x in range(4, 12): a.set(x, y, gap if x % 2 else dark)
        if name == 'mox_fuel_rod':
            for x in range(4, 12): a.set(x, 1, '#e8922a' if x < 10 else '#b86a18')
        if name == 'spent_fuel_rod':
            for x, y, c in ((4, 1, '#5d4a38'), (6, 7, '#5d4a38'), (6, 8, '#4d3d30'), (8, 0, '#4d3d30'), (8, 14, '#5d4a38'), (10, 9, '#3d322a'), (4, 10, '#4d3d30'), (4, 15, '#5d4a38'), (10, 1, '#3d322a')): a.set(x, y, c)
        a.im.save(out + 'block/' + name + '.png')
    # The unfinished MOX rod: its orange turned grey, all but a ring of it
    a = Tile('incomplete_mox_fuel_rod', Image.open(ITEMS + 'incomplete_mox_fuel_rod.png').convert('RGBA'))
    grey = Image.open(ITEMS + 'incomplete_uranium_fuel_rod.png').convert('RGBA').load()
    orange = [(x, y) for y in range(16) for x in range(16) if a.px[x, y][3] and a.px[x, y][0] > a.px[x, y][2] + 60]
    for x, y in orange:
        if y != min(q for _, q in orange) + 1: a.px[x, y] = grey[x, y]
    a.im.save(out + 'item/incomplete_mox_fuel_rod.png')


def booths():
    """The contamination monitor and the decontamination shower."""
    out = []
    a = Tile('monitor_side').panel(IRON, PALE); a.rivets(IRON, (4, 3), (11, 3), (4, 12), (11, 12)); a.rect(5, 6, 11, 10, IRON[1])
    for y in (7, 8):
        for x in range(6, 10): a.set(x, y, '#e8b92e' if (x + y) % 2 else '#1b1a19')
    out.append(a)
    # The detectors: thin foil behind a wire guard
    a = Tile('monitor_detector').panel(IRON, IRON, lo=1, hi=2)
    for x0, y0 in ((3, 2), (3, 9)):
        a.rect(x0, y0, 13, y0 + 5, '#4a4438')
        for y in range(y0, y0 + 5):
            for x in range(x0, 13): a.set(x, y, tone(BRASS, 3.4 - (y - y0) * .3) if (x - x0) % 3 and (y - y0) % 2 == 0 else tone(IRON, 2.2))
    out.append(a)
    a = Tile('monitor_edge').fill(0, 0, 16, 16, ANDESITE, 'v', 3, 4); a.rect(0, 0, 16, 1, ANDESITE[1]); a.rect(0, 15, 16, 16, ANDESITE[1]); out.append(a)
    # Where to put one's feet
    a = Tile('monitor_floor').panel(IRON, ANDESITE, grain='h', lo=2, hi=3)
    for x in (4, 9):
        a.rect(x, 4, x + 3, 9, '#e8b92e'); a.rect(x, 10, x + 3, 12, '#c08f1d'); a.set(x if x == 4 else x + 2, 4, a_hex(a.px[2, 4]))
    out.append(a)
    a = Tile('monitor_roof').panel(IRON, PALE, grain='h'); a.bolts(IRON, (3, 3), (11, 3), (3, 11), (11, 11)); out.append(a)
    a = Tile('monitor_lamps')
    for x, y, c in ((0, 0, ['#26282b', '#3a3d41', '#5a5e63']), (8, 0, AMBER), (0, 8, LIME), (8, 8, RED)):
        a.rect(x, y, x + 8, y + 8, c[1]); a.rect(x, y, x + 8, y + 2, c[2]); a.rect(x, y + 7, x + 8, y + 8, c[0])
    out.append(a)
    a = Tile('shower_side').panel(COPPER, BLUED, lo=3, hi=5); a.rivets(COPPER, (4, 3), (11, 3), (4, 12), (11, 12)); out.append(a)
    # Tiles inside
    a = Tile('shower_tiles')
    for y in range(16):
        for x in range(16):
            k = (x // 4 * 7 + y // 4 * 5) % 4
            a.set(x, y, tone(PALE, 2.6) if x % 4 == 3 or y % 4 == 3 else tone(BLUED, 5.4 + .15 * k + (.4 if x % 4 == 0 or y % 4 == 0 else 0)))
    out.append(a)
    a = Tile('shower_edge').fill(0, 0, 16, 16, COPPER, 'v', 3, 4); a.rect(0, 0, 16, 1, COPPER[1]); a.rect(0, 15, 16, 16, COPPER[1]); out.append(a)
    a = Tile('shower_grate').panel(COPPER, IRON, lo=1, hi=2)
    for y in range(3, 13):
        for x in range(3, 13): a.set(x, y, tone(IRON, 4.6 - (y % 3) * .4) if x % 3 == 0 or y % 3 == 0 else '#101316')
    out.append(a)
    a = Tile('shower_head').panel(COPPER, COPPER, lo=2, hi=3)
    for y in range(3, 13, 2):
        for x in range(3, 13, 2): a.set(x + (y // 2) % 2, y, '#1c1210')
    out.append(a)
    a = Tile('shower_roof').panel(COPPER, BLUED, grain='h', lo=3, hi=5); a.ring(COPPER, 2.4, 4.6, inside=IRON); out.append(a)
    for a in out: a.save()


def steam_dump():
    """The Steam Dump Valve: a copper body with its way on it, and the diaphragm that opens it."""
    a = Tile('steam_dump_valve').fill(0, 0, 16, 16, COPPER, 'h', 1, 3).panel(COPPER, COPPER, (3, 3, 13, 13), grain='h', lo=2, hi=3)
    a.word(ARROW, 4, 6, COPPER[0]).word(ARROW, 4, 5, PALE[6]); a.rivets(COPPER, (4, 4), (11, 4), (4, 11), (11, 11)); a.save()
    paint = ['#3a0f0d', '#5c1713', '#7f211a', '#a02d22', '#bb4030', '#d25a45', '#e88a72']
    a = Tile('steam_dump_actuator').fill(0, 0, 16, 16, paint, 'h', 2, 4)
    a.ring(paint, 3.4, 5, inside=IRON)
    for x in range(1, 16, 3): a.bolts(ANDESITE, (x, 1))
    a.rect(0, 2, 16, 3, paint[0]); a.save()


HOT, FEED, STEAM, SPRAY, HEAT = (['#4a2c12', '#754719', '#9c6424', '#bd8132', '#d09746', '#e0b268', '#f2d6a0'],
                                 ['#182c46', '#244264', '#325a85', '#4473a3', '#5b8ab8', '#7ea7ce', '#b0cde4'],
                                 ['#77797a', '#94979a', '#b0b3b4', '#c8cbcb', '#dadcdb', '#e9eae8', '#fafaf7'],
                                 ['#2f5d74', '#467f99', '#639fb8', '#82bbd0', '#9dcfe0', '#bae0ec', '#def3f8'],
                                 ['#48190f', '#6c2817', '#8f3b20', '#af4f2c', '#c5653f', '#d98863', '#efb698'])


def reactor_vessels():
    """The Pressurizer, the Steam Generator and the Pressurizer Heater. The vessels' sides have no frame: every
    column keeps one shade from top to bottom and the joints fall on the block's edge, so blocks run together."""
    out = []

    def cladding(name, m, columns, rivets):
        a = Tile(name)
        for x in range(16):
            for y in range(16): a.set(x, y, tone(m, columns[x]))
        # A slight wear, kept off the edges
        for _ in range(3):
            x, y, n = a.rnd.choice([k for k in range(1, 15) if abs(columns[k] - columns[k - 1]) < .5]), a.rnd.randint(2, 8), a.rnd.randint(3, 5)
            for k in range(n): a.set(x, y + k, tone(m, columns[x] + .3))
        for x in rivets:
            for y in (3, 11): a.set(x, y, tone(m, 5.6)); a.set(x, y + 1, tone(m, .8))
        return a

    def band(a, m, y0, y1, columns, mid):
        """Paint round the vessel: it takes the cladding's relief, with a lit upper edge and a shadow below."""
        for x in range(16):
            for y in range(y0, y1):
                a.set(x, y, tone(m, 3.6 + (columns[x] - mid) * .8 + (1.1 if y == y0 else -1.3 if y == y1 - 1 else 0)))
        return a

    def plate(name, m, s):
        """The vessel's end: plain plate, one seam on the block's edge."""
        a = Tile(name)
        for y in range(16):
            for x in range(16):
                k = -1.1 if 15 in (x, y) else .5 if 0 in (x, y) else .15 * (y // 3 % 2)
                a.set(x, y, tone(m, s + k))
        for x in (2, 12):
            for y in (2, 12): a.set(x, y, tone(m, s + 1.8)); a.set(x + 1, y + 1, tone(m, s - 1))
        return a

    # Steam Generator: insulated cladding in half-block sheets
    sheet = [3.3, 2.6, 2.4, 2.4, 2.3, 2.3, 2.1, .9]
    cols = sheet + [k + (.12 if 0 < i < 7 else 0) for i, k in enumerate(sheet)]
    for part, m, y0, y1 in (('side', None, 0, 0), ('bottom', HOT, 5, 10), ('middle', FEED, 6, 9), ('top', STEAM, 5, 10)):
        a = cladding('steam_generator_' + part, ANDESITE, cols, (1, 9))
        out.append(band(a, m, y0, y1, cols, 2.4) if m else a)
    out.append(plate('steam_generator_plate', ANDESITE, 2.4))

    # Pressurizer: thick forged shell, one plate to a block, hooped
    cols = [3.7, 3.1, 2.8, 2.8, 2.9, 2.9, 2.9, 2.8, 2.8, 2.7, 2.7, 2.6, 2.6, 2.5, 2.3, .8]
    for part, m, y0, y1 in (('side', None, 0, 0), ('bottom', HEAT, 5, 10), ('middle', None, 0, 0), ('top', SPRAY, 5, 10)):
        a = cladding('pressurizer_' + part, BLUED, cols, (1, 13))
        if m: band(a, m, y0, y1, cols, 2.8)
        if part == 'middle':
            band(a, IRON, 6, 10, cols, 2.4)
            for x in (3, 7, 11): a.set(x, 7, IRON[6]); a.set(x, 8, IRON[1])
        out.append(a)
    out.append(plate('pressurizer_plate', BLUED, 2.8))

    # Heater. Its model shows 12 by 11 of the front, 12 by 9 of the housing, 10 by 8 of the cabinet
    a = Tile('pressurizer_heater_front').panel(IRON, IRON, (2, 2, 14, 13), lo=4, hi=5)
    for x in (3, 7, 11):
        for y in (5, 9):
            a.rect(x, y, x + 2, y + 2, COPPER[3]); a.set(x, y, COPPER[6]); a.set(x + 1, y + 1, COPPER[1])
    for x in (5, 9): a.rivets(ANDESITE, (x, 3), (x, 11))
    out.append(a)
    a = Tile('pressurizer_heater_side').panel(IRON, IRON, (2, 4, 14, 13), grain='h', lo=4, hi=5)
    for x in range(3, 13): a.set(x, 6, HEAT[5]); a.set(x, 7, HEAT[3]); a.set(x, 8, HEAT[1])
    a.rivets(ANDESITE, (4, 10), (11, 10)); out.append(a)
    a = Tile('pressurizer_heater_top').panel(IRON, IRON, (2, 5, 14, 13), grain='h', lo=4, hi=5); out.append(a)
    a = Tile('pressurizer_heater_hub').panel(IRON, IRON, (4, 4, 12, 13), grain='h', lo=4, hi=5); a.rect(5, 5, 11, 11, IRON[0]); out.append(a)
    a = Tile('pressurizer_heater_cabinet').panel(ANDESITE, IRON, (3, 5, 13, 13), lo=3, hi=4).louvres(5, 9, 11, 12, IRON)
    a.set(5, 7, AMBER[1]); a.set(6, 7, AMBER[0]); a.rect(8, 7, 11, 8, BRASS[4]); a.set(10, 7, BRASS[2]); out.append(a)
    # Small parts: copper upright (0, 0) and lying (4, 0), its end (13, 0), and the ceramic of the terminals (0, 10)
    a = Tile('pressurizer_heater_parts').fill(0, 0, 16, 16, COPPER, 'h', 3, 4)
    for i in range(8):
        w = .3 if i % 4 == 1 else 0
        a.set(0, i, tone(COPPER, 5 - w)); a.set(1, i, tone(COPPER, 2.8 - w)); a.set(4 + i, 0, tone(COPPER, 5 - w)); a.set(4 + i, 1, tone(COPPER, 2.8 - w))
    a.rect(13, 0, 15, 2, COPPER[4]); a.set(13, 0, COPPER[6]); a.set(14, 1, COPPER[2])
    a.set(0, 10, PALE[6]); a.set(1, 10, PALE[4]); a.set(0, 11, PALE[3]); a.set(1, 11, PALE[1]); out.append(a)
    for a in out: a.save()
def gas_centrifuge():
    """The Gas Centrifuge: a polished drum held by two hoops, an arrow the way the gas goes, and its cap. Its
    foot, pipe ends and shaft bearings are those of the Nitrogen Generator."""
    a = Tile('gas_centrifuge_drum')
    # The drum is 10 wide on the tile, from 3 to 13, and 9 high, from 3 to 12
    for x in range(16):
        s = [1.6, 2.6, 3.8, 5, 5.4, 4.8, 4.2, 3.6, 2.9, 2.1][min(9, max(0, x - 3))]
        for y in range(16): a.set(x, y, tone(PALE, s - (.5 if y in (3, 6, 12) else 0)))
        for y, k in ((4, .4), (5, -.9), (10, .4), (11, -.9)): a.set(x, y, tone(BLUED, s * .75 + 1 + k))
    a.save()
    b = Tile('gas_centrifuge_side', a.im)
    b.word(['...X..', 'XXXXX.', '...X..'], 6, 7, GREEN[0]); b.save()
    a = Tile('gas_centrifuge_cap').panel(BLUED, BLUED, (3, 3, 13, 13), grain='h', lo=2, hi=4); a.save()


if __name__ == '__main__':
    machines()
    booths()
    steam_dump()
    reactor_vessels()
    gas_centrifuge()
    rod_drive_top()
    controls()
    recorders()
