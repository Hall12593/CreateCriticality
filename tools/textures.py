#!/usr/bin/env python3
"""
Builds the mod's block textures in Create's style.

The casings are Create's own casing textures (and their connected-texture sheets) recoloured:
every colour of a template is put in a group (its saturated accent, such as brass or copper,
or its grey body) and ranked by brightness, and takes the colour of the same rank in our
palette for that group. Create is MIT licensed. The other blocks are drawn on top of those
casings, so they share one look.

    python3 tools/textures.py <create jar>    # writes into src/main/resources
"""
import colorsys
import io
import os
import sys
import zipfile

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, 'src/main/resources/assets/criticality/textures/block')

# Palettes, dark to light
STEEL = ['#23272d', '#363c44', '#4c535c', '#68707a', '#8a939d', '#b0b8c1', '#d3d9df']
LEAD = ['#20252c', '#282e36', '#313840', '#3a424b', '#454e58', '#525c67', '#616c78']
BLUED = ['#1f2833', '#2b3847', '#3a4b5e', '#4d6177', '#647b93', '#8199b2', '#a6bbd0']
PLATE = ['#4e565f', '#59616b', '#636c76', '#6d7680', '#78818b']
GREY = ['#2b2d30', '#3d4044', '#53575c', '#6b7076', '#878c92', '#a5aaaf', '#c4c8cc']
GLASS = ['#9fd8e8', '#c4ecf5', '#e6fbff']

jar = None


def template(name):
    with jar.open(f'assets/create/textures/block/{name}.png') as f:
        return Image.open(io.BytesIO(f.read())).convert('RGBA')


def hex_rgb(h):
    return tuple(int(h[i:i + 2], 16) for i in (1, 3, 5))


def lum(c):
    return 0.299 * c[0] + 0.587 * c[1] + 0.114 * c[2]


def accent(c):
    h, l, s = colorsys.rgb_to_hls(*(v / 255 for v in c[:3]))
    return s > 0.28 and l > 0.12


def recolour(images, accent_palette, body_palette, glass=False):
    """Recolours images that share one template's colours (a texture and its connected sheet)."""
    colours = {}
    for im in images:
        for c in im.getdata():
            if c[3]:
                colours[c] = colours.get(c, 0) + 1
    groups = {True: [], False: []}
    for c in colours:
        groups[accent(c)].append(c)
    mapping = {}
    for is_accent, cs in groups.items():
        palette = [hex_rgb(p) for p in (accent_palette if is_accent else body_palette)]
        cs.sort(key=lum)
        if not cs:
            continue
        lo, hi = lum(cs[0]), lum(cs[-1])
        for c in cs:
            t = 0 if hi == lo else (lum(c) - lo) / (hi - lo)
            mapping[c] = palette[round(t * (len(palette) - 1))] + (c[3],)
    out = []
    for im in images:
        o = Image.new('RGBA', im.size)
        o.putdata([mapping.get(c, c) if c[3] else c for c in im.getdata()])
        out.append(o)
    return out


def save(im, name):
    im.save(os.path.join(OUT, name + '.png'))


def casings():
    base, sheet = recolour([template('railway_casing'), template('railway_casing_connected')], STEEL, LEAD)
    save(base, 'reactor_casing')
    save(sheet, 'reactor_casing_connected')
    # Andesite casing: its planks (the saturated part) become steel plates, its stone frame blued steel
    base, sheet = recolour([template('andesite_casing'), template('andesite_casing_connected')], PLATE, BLUED)
    save(base, 'turbine_casing')
    save(sheet, 'turbine_casing_connected')
    # Framed glass: the frame takes the reactor steel, the glass stays
    glass, sheet = template('palettes/framed_glass'), template('palettes/framed_glass_connected')
    save(steel_frame(glass), 'reactor_glass')
    save(steel_frame(sheet), 'reactor_glass_connected')
    # Condenser: Create's copper casing, so condensers side by side join like tanks, with
    # cooling fins over the middle of every tile
    for name, im in (('condenser', template('copper_casing')),
                     ('condenser_connected', template('copper_casing_connected'))):
        c = Canvas(im)
        for ty in range(0, im.height, 16):
            for tx in range(0, im.width, 16):
                if im.getpixel((tx + 8, ty + 8))[3] == 0:
                    continue
                for x in range(4, 12, 2):
                    c.rect(tx + x, ty + 3, tx + x, ty + 12, COPPER[1])
                    c.set(tx + x, ty + 3, COPPER[4])
        save(c.im, name)
    return base


TANK = ['#9a9d94', '#a9aca2', '#b6b9ae', '#c3c5ba', '#cfd1c6']


def pressure_tank():
    """The reactor casing's template again, in the pale paint of a plant's big tanks."""
    base, sheet = recolour([template('railway_casing'), template('railway_casing_connected')], BLUED, TANK)
    save(base, 'pressure_tank')
    save(sheet, 'pressure_tank_connected')


PAINT = ['#46544d', '#4b5a53', '#4f5f57', '#526259']


def mimic_board():
    """Create's brass casing with its planks painted over as control room panels are: the traces
    drawn on it need a calm ground, so the plate is nearly one colour. The sides keep it darker."""
    base, sheet = template('brass_casing'), template('brass_casing_connected')
    for im, paint, name in ((base, PAINT, 'mimic_board'), (sheet, PAINT, 'mimic_board_connected'),
                            (base, ['#2b322f', '#323a36', '#39423e'], 'mimic_board_side')):
        # Tiles with no edge in the sheet, and the middle of the single casing, are all planks
        bare = (64, 51, 112, 61) if im is sheet else (2, 2, 14, 14)
        planks = sorted(set(im.crop(bare).getdata()), key=lum)
        out = im.copy()
        px = out.load()
        for y in range(im.height):
            for x in range(im.width):
                if px[x, y] in planks:
                    px[x, y] = hex_rgb(paint[planks.index(px[x, y]) * len(paint) // len(planks)]) + (255,)
        save(out, name)


def control_desk():
    """The case of a desk, in the Mimic Board's brass. Its top is the board's own plate and sheet."""
    case = Image.open(os.path.join(OUT, 'mimic_board_side.png')).convert('RGBA')

    def open_sides(im, left, right):
        out = im.copy()
        for x in ([0, 1, 2] if left else []) + ([13, 14, 15] if right else []):  # the frame and its shadow
            out.paste(im.crop((x % 4 + 6, 0, x % 4 + 7, 16)), (x, 0))
        return out

    save(open_sides(case, True, True), 'control_desk_back')

    # The front is seven pixels high, with a dark plinth to stand against; the top edge is its trim
    front = open_sides(case, True, True)
    px = front.load()
    brass = [case.getpixel((7, y)) for y in (0, 1)]
    for x in range(16):
        px[x, 9], px[x, 10] = brass
        for y, c in ((14, '#22262a'), (15, '#1a1d20')):
            px[x, y] = hex_rgb(c) + (255,)
    save(front, 'control_desk_front')

    # The trim along the slope is a strip of the model's own; the frame here is only upright
    side = open_sides(case, True, True)
    for x in (0, 1, 14, 15):
        side.paste(case.crop((x, 4, x + 1, 12)).resize((1, 16), Image.NEAREST), (x, 0))
    px = side.load()
    for x in range(16):
        if x >= 14:
            px[x, 0] = brass[0]
        px[x, 14], px[x, 15] = [hex_rgb(c) + (255,) for c in ('#22262a', '#1a1d20')]
    save(side, 'control_desk_side')


def trace_pen():
    """A drafting pen, brass with a dark grip; its nib is a layer of its own, tinted by the game."""
    pen, nib = blank(), blank()
    p, n = pen.load(), nib.load()
    for i in range(3, 11):  # along the shaft, from the end at the bottom left
        grip = i >= 8
        tones = ('#5c5f5a', '#3a3c39', '#222321') if grip else (BRASS[6], BRASS[4], BRASS[2])
        for d, c in ((-1, tones[0]), (0, tones[1]), (1, tones[2])):
            p[i + (d > 0), 15 - i - 1 + (d < 0) * -1 + (d > 0)] = hex_rgb(c) + (255,)
            p[i + 1, 15 - i - 1] = hex_rgb(tones[1]) + (255,)
    for x, y in ((2, 13), (2, 12), (3, 13)):
        p[x, y] = hex_rgb(BRASS[1]) + (255,)
    for x, y, v in ((11, 3, 255), (12, 3, 225), (11, 2, 255), (12, 2, 255), (13, 2, 225), (13, 1, 255), (12, 4, 190)):
        n[x, y] = (v, v, v, 255)
    for im, name in ((pen, 'trace_pen'), (nib, 'trace_pen_nib')):
        im.save(os.path.join(OUT, '..', 'item', name + '.png'))


def steel_frame(im):
    out = im.copy()
    px = out.load()
    steel = [hex_rgb(p) for p in STEEL]
    for y in range(im.height):
        for x in range(im.width):
            c = px[x, y]
            if c[3] == 255:  # the frame is opaque, the glass is not
                t = lum(c) / 255
                px[x, y] = steel[min(len(steel) - 1, round(t * (len(steel) - 1)) + 1)] + (255,)
    return out


# ── Drawing ─────────────────────────────────────────────────────────────────

COPPER = ['#4f2517', '#743a24', '#9c5133', '#c06a40', '#db8a5a', '#efb084', '#fbd3b4']
BRASS = ['#5a3c19', '#805524', '#a8732f', '#c99540', '#e6b955', '#f6d877', '#fff0b0']
GREEN = ['#0e2a12', '#18521e', '#2a8a2e', '#48c24a', '#86ef6a', '#c8ffb0']
AMBER = ['#3a2408', '#7a4a10', '#d08a20', '#ffc040']
HAZARD = ['#e6b42a', '#1d1f22']


class Canvas:
    def __init__(self, im):
        self.im = im.copy()
        self.px = self.im.load()

    def set(self, x, y, c):
        if 0 <= x < self.im.width and 0 <= y < self.im.height:
            self.px[x, y] = (hex_rgb(c) + (255,)) if isinstance(c, str) else c

    def rect(self, x0, y0, x1, y1, c):
        for y in range(y0, y1 + 1):
            for x in range(x0, x1 + 1):
                self.set(x, y, c)

    def bevel(self, x0, y0, x1, y1, pal, inset=False):
        """A plate with a light top-left edge and a dark bottom-right one (reversed when inset)."""
        light, mid, dark = pal[-2], pal[len(pal) // 2], pal[1]
        if inset:
            light, dark = dark, light
        self.rect(x0, y0, x1, y1, mid)
        self.rect(x0, y0, x1, y0, light)
        self.rect(x0, y0, x0, y1, light)
        self.rect(x0, y1, x1, y1, dark)
        self.rect(x1, y0, x1, y1, dark)

    def ring(self, cx, cy, r_out, r_in, pal):
        """A round rim, lit from the top left, around (cx, cy) in pixel centres."""
        for y in range(16):
            for x in range(16):
                d = ((x + .5 - cx) ** 2 + (y + .5 - cy) ** 2) ** .5
                if r_in <= d <= r_out:
                    shade = (cx - x - .5 + cy - y - .5) / (2 * r_out)  # >0 toward top left
                    # The ends of the palette are kept for edges: a rim in full black and white looks harsh
                    i = max(1, min(len(pal) - 2, round((shade + .5) * (len(pal) - 1))))
                    self.set(x, y, pal[i])

    def disc(self, cx, cy, r, c):
        for y in range(16):
            for x in range(16):
                if ((x + .5 - cx) ** 2 + (y + .5 - cy) ** 2) ** .5 <= r:
                    self.set(x, y, c)

    def clear(self, x0, y0, x1, y1):
        for y in range(y0, y1 + 1):
            for x in range(x0, x1 + 1):
                self.px[x, y] = (0, 0, 0, 0)

    def rivets(self, pal, at=((2, 2), (13, 2), (2, 13), (13, 13))):
        for x, y in at:
            self.set(x, y, pal[-1])
            self.set(x + 1, y + 1, pal[1])


def blank():
    return Image.new('RGBA', (16, 16), (0, 0, 0, 0))


def blocks(reactor, turbine):
    r = lambda: Canvas(reactor)
    t = lambda: Canvas(turbine)

    # Reactor controller: a screen with the core map and a trace, and three lamps
    c = r()
    c.bevel(3, 3, 12, 10, LEAD, inset=True)
    c.rect(4, 4, 11, 9, '#071a0c')
    for x, y in [(4, 8), (5, 7), (6, 7), (7, 5), (8, 6), (9, 4), (10, 6), (11, 5)]:
        c.set(x, y, GREEN[4])
        c.set(x, min(9, y + 1), GREEN[2])
    for x, col in zip((4, 7, 10), ('#d23c3c', '#e6b42a', '#48c24a')):
        c.rect(x, 12, x + 1, 12, col)
        c.set(x, 13, LEAD[1]); c.set(x + 1, 13, LEAD[1])
    save(c.im, 'reactor_controller_front')

    # Computer: amber terminal lines over a vent grille
    c = r()
    c.bevel(3, 3, 12, 9, LEAD, inset=True)
    c.rect(4, 4, 11, 8, '#140c02')
    for y, w in ((4, 6), (6, 4), (8, 7)):
        c.rect(5, y, 4 + w, y, AMBER[3])
    c.set(11, 4, '#ff5040')
    for y in (11, 13):
        c.rect(4, y, 11, y, LEAD[0])
        c.rect(4, y + 1, 11, y + 1, STEEL[4])
    save(c.im, 'reactor_computer')

    # Port: a pipe mouth in the casing
    c = r()
    c.ring(8, 8, 6, 4.2, STEEL)
    c.disc(8, 8, 4.2, LEAD[0])
    c.ring(8, 8, 4.2, 3.2, LEAD[2:])
    save(c.im, 'reactor_port')

    # High-flow port: a wide flanged mouth with bolts and a hazard rim
    c = r()
    c.ring(8, 8, 7.5, 5.5, BLUED)
    c.ring(8, 8, 5.5, 4.5, HAZARD)
    c.disc(8, 8, 4.5, '#0b0d10')
    c.ring(8, 8, 3.5, 2.5, LEAD[1:4])
    for x, y in [(8, 1), (14, 8), (8, 14), (1, 8)]:
        c.set(x, y, STEEL[6]); c.set(x, y + 1, STEEL[2])
    save(c.im, 'high_flow_reactor_port')

    # Industrial pipe: blued steel with a lit edge; the flange is a bolted steel ring
    c = Canvas(blank())
    c.rect(0, 0, 15, 15, BLUED[3])
    for x in range(16):
        c.set(x, 3, BLUED[5]); c.set(x, 4, BLUED[4])
        c.set(x, 11, BLUED[2]); c.set(x, 12, BLUED[1])
    for x in range(0, 16, 4):
        c.set(x, 7, BLUED[2]); c.set(x + 1, 8, BLUED[4])
    save(c.im, 'industrial_pipe')
    c = Canvas(blank())
    c.bevel(0, 0, 15, 15, STEEL)
    c.ring(8, 8, 5.2, 3.6, STEEL[1:5])
    c.disc(8, 8, 3.6, '#0b0d10')
    for x, y in [(3, 3), (12, 3), (3, 12), (12, 12)]:
        c.set(x, y, STEEL[6]); c.set(x + 1, y + 1, STEEL[1])
    save(c.im, 'industrial_pipe_flange')

    # Industrial pump: blued housing with a hazard band and an arrow along the flow (texture up)
    c = Canvas(blank())
    c.bevel(0, 0, 15, 15, BLUED)
    c.rect(2, 2, 13, 13, BLUED[2])
    for x in range(2, 14):
        c.set(x, 13, HAZARD[(x // 2) % 2]); c.set(x, 2, HAZARD[(x // 2) % 2])
    c.rect(7, 5, 8, 11, '#e6b42a')
    for i in range(3):
        c.rect(7 - i - 1, 5 + i + 1, 7 - i - 1, 5 + i + 1, '#e6b42a')
        c.rect(8 + i + 1, 5 + i + 1, 8 + i + 1, 5 + i + 1, '#e6b42a')
    c.rect(7, 4, 8, 4, '#e6b42a')
    save(c.im, 'industrial_pump_side')
    c = Canvas(blank())
    c.bevel(0, 0, 15, 15, BLUED)
    c.rect(2, 2, 13, 13, BLUED[2])
    save(c.im, 'industrial_pump_end')

    # Cooling tower sprayer: a pipe inlet on top, a nozzle plate underneath, banded sides
    c = t()
    c.ring(8, 8, 5.5, 3.6, STEEL)
    c.disc(8, 8, 3.6, '#0b0d10')
    save(c.im, 'cooling_tower_sprayer_top')
    c = t()
    c.bevel(2, 2, 13, 13, LEAD, inset=True)
    for x in range(4, 13, 3):
        for y in range(4, 13, 3):
            c.set(x, y, '#0b0d10'); c.set(x + 1, y, '#3f76e4')
    save(c.im, 'cooling_tower_sprayer_bottom')
    c = t()
    c.rect(1, 6, 14, 9, BLUED[2])
    c.rect(1, 6, 14, 6, BLUED[4])
    for x in (3, 7, 11):
        c.rect(x, 7, x + 1, 8, '#3f76e4')
    save(c.im, 'cooling_tower_sprayer_side')

    # Fill: stacked slats with gaps the water falls through
    c = Canvas(blank())
    for y in range(0, 16, 4):
        c.rect(0, y, 15, y + 1, GREY[4])
        c.rect(0, y + 1, 15, y + 1, GREY[2])
        for x in range(0, 16, 5):
            c.rect(x, y + 2, x, y + 3, GREY[3])
    c.rect(0, 0, 0, 15, GREY[3]); c.rect(15, 0, 15, 15, GREY[2])
    save(c.im, 'cooling_tower_fill')

    # Basin: a concrete rim round cold water
    c = Canvas(blank())
    c.bevel(0, 0, 15, 15, GREY)
    c.rect(2, 2, 13, 13, '#2f5fc4')
    for x, y in [(4, 5), (5, 5), (9, 9), (10, 9), (7, 11), (11, 4)]:
        c.set(x, y, '#5a8ae8')
    save(c.im, 'cooling_tower_basin_top')
    c = Canvas(blank())
    c.bevel(0, 0, 15, 15, GREY)
    for y in (5, 10):
        c.rect(1, y, 14, y, GREY[2])
    save(c.im, 'cooling_tower_basin_side')

    # Control rod drive: casing with a hazard band and a guide in the middle
    c = r()
    for x in range(2, 14):
        for y in (11, 12, 13):
            c.set(x, y, HAZARD[((x + y) // 2) % 2])
    c.rect(2, 10, 13, 10, STEEL[5]); c.rect(2, 14, 13, 14, STEEL[1])
    c.bevel(6, 2, 9, 9, STEEL)
    c.rect(7, 3, 8, 8, STEEL[2])
    save(c.im, 'control_rod_drive')
    c = r()
    c.ring(8, 8, 5.5, 2.5, STEEL)
    c.disc(8, 8, 2.5, '#0b0d10')
    save(c.im, 'control_rod_drive_bottom')
    # The top is open in the middle for the half shaft, which would flicker against a face there
    c.clear(5, 5, 10, 10)
    save(c.im, 'control_rod_drive_top')

    # Turbine bearing: a brass bearing ring; the middle is open for the shaft
    c = t()
    c.ring(8, 8, 6.5, 3.2, BRASS)
    c.ring(8, 8, 3.2, 2.2, STEEL[:4])
    # Open in the middle, round the shaft, onto a recess the model draws behind it
    c.clear(5, 5, 10, 10)
    save(c.im, 'turbine_bearing_front')

    # Steam inlet: copper mouth; exhaust: a grille
    c = t()
    c.ring(8, 8, 6, 4, COPPER)
    c.disc(8, 8, 4, '#16120f')
    c.rect(7, 5, 8, 10, COPPER[1]); c.rect(5, 7, 10, 8, COPPER[1])
    c.disc(8, 8, 1.5, COPPER[4])
    save(c.im, 'turbine_steam_inlet')
    c = t()
    c.bevel(3, 3, 12, 12, BLUED, inset=True)
    for y in range(4, 12, 2):
        c.rect(4, y, 11, y, '#101418')
        c.rect(4, y + 1, 11, y + 1, BLUED[4])
    save(c.im, 'turbine_exhaust')

    # Blades, see-through between them: rotor steel leaning one way, stator blued the other
    for name, pal, lean in (('turbine_rotor_blade', STEEL, 1), ('turbine_stator_blade', BLUED, -1)):
        c = Canvas(blank())
        for y in range(16):
            for x in range(16):
                k = (x + lean * y) % 6 if lean > 0 else (x - y) % 6
                if k in (0, 1, 2):
                    c.set(x, y, pal[[5, 4, 2][k]])
        c.rect(0, 0, 15, 0, pal[3]); c.rect(0, 15, 15, 15, pal[1])
        c.rect(0, 0, 0, 15, pal[3]); c.rect(15, 0, 15, 15, pal[1])
        save(c.im, name)

    # Condenser ports: the condenser's copper with a pipe mouth, coloured by job; inlets have a
    # plug in the middle, outlets an open bore
    base = template('copper_casing')
    for mode, colour, inlet in (('steam_in', '#d8dde3', True), ('coolant_in', '#3f76e4', True),
                                ('warm_out', '#e08a3c', False), ('water_out', '#7fb84a', False)):
        c = Canvas(base)
        c.ring(8, 8, 5.5, 3.5, STEEL)
        c.ring(8, 8, 3.5, 2.5, [colour] * 7)
        c.disc(8, 8, 2.5, '#0b0d10')
        if inlet:
            c.disc(8, 8, 1.3, colour)
        save(c.im, 'condenser_port_' + mode)

    # Small steam turbine: copper drum with brass bands, the top with the steam port
    c = Canvas(blank())
    c.rect(0, 0, 15, 15, COPPER[3])
    for x in range(16):
        c.set(x, 0, COPPER[5]); c.set(x, 1, COPPER[4])
        for y in (5, 6, 11, 12):
            c.set(x, y, BRASS[4] if y in (5, 11) else BRASS[2])
    for y in range(16):
        c.set(0, y, COPPER[5]); c.set(15, y, COPPER[1])
    c.rect(0, 13, 15, 15, STEEL[2])
    save(c.im, 'steam_turbine_side')
    c = Canvas(blank())
    c.bevel(0, 0, 15, 15, COPPER)
    c.ring(8, 8, 6, 3.5, BRASS)
    c.disc(8, 8, 3.5, '#1a1410')
    c.rivets(COPPER)
    save(c.im, 'steam_turbine_top')

    # Fuel and control rods (the model uses the middle 8 pixels): cladding with pellets showing
    c = Canvas(blank())
    c.rect(4, 0, 11, 15, '#9aa3a8')
    for y in range(0, 16, 4):
        c.rect(5, y + 1, 10, y + 2, GREEN[3]); c.rect(5, y + 1, 10, y + 1, GREEN[4])
        c.rect(4, y, 11, y, '#c6ced2')
    c.rect(4, 0, 4, 15, '#c6ced2'); c.rect(11, 0, 11, 15, '#6c7478')
    save(c.im, 'uranium_fuel_rod')
    # MOX: the same cladding, its pellets the orange brown of plutonium in uranium oxide
    c = Canvas(blank())
    c.rect(4, 0, 11, 15, '#9aa3a8')
    for y in range(0, 16, 4):
        c.rect(5, y + 1, 10, y + 2, AMBER[2]); c.rect(5, y + 1, 10, y + 1, AMBER[3])
        c.rect(4, y, 11, y, '#c6ced2')
    c.rect(4, 0, 4, 15, '#c6ced2'); c.rect(11, 0, 11, 15, '#6c7478')
    save(c.im, 'mox_fuel_rod')
    c = Canvas(blank())
    c.rect(4, 0, 11, 15, LEAD[2])
    for y in range(0, 16, 4):
        c.rect(5, y + 1, 10, y + 2, '#151618'); c.rect(4, y, 11, y, LEAD[5])
    c.rect(4, 0, 4, 15, LEAD[5]); c.rect(11, 0, 11, 15, LEAD[0])
    save(c.im, 'boron_control_rod')

    # Rod lever: steel base with the three marks, a dark handle
    c = Canvas(blank())
    c.bevel(0, 0, 15, 15, STEEL)
    c.rect(6, 2, 9, 13, LEAD[0])
    c.rect(2, 2, 4, 4, '#48c24a'); c.rect(2, 7, 4, 8, '#e6b42a'); c.rect(2, 11, 4, 13, '#d23c3c')
    save(c.im, 'rod_lever_base')
    c = Canvas(blank())
    c.rect(0, 0, 15, 15, LEAD[3]); c.rect(0, 0, 15, 1, LEAD[5]); c.rect(0, 14, 15, 15, LEAD[1])
    c.rect(0, 0, 15, 3, '#d23c3c'); c.rect(0, 0, 15, 0, '#ff7070')
    save(c.im, 'rod_lever_handle')


# A pale nickel alloy with a warm cast, for the precision blades and their sheet
ALLOY = ['#3b3226', '#5c4e3a', '#7f6d52', '#a38f6d', '#c4b08a', '#ddcca6', '#f2e6c6']
# Machined steel: brighter and colder than plain steel, ground smooth
GROUND = ['#2c3138', '#434a53', '#5f6872', '#7f8994', '#a3adb8', '#c8d0d9', '#eef2f6']


def tier_blades():
    """The machined and precision rotor blades: the steel blade's lean, finer and polished, with a
    bright ground edge on each blade (machined) or the alloy's warm sheen and a cooling slot
    (precision). Then the items made on the way: alloy ingot and sheet, and the two half-made
    blades, which show only part of their blades."""
    out_item = os.path.join(ROOT, 'src/main/resources/assets/criticality/textures/item')
    for name, pal in (('machined_turbine_rotor_blade', GROUND), ('precision_turbine_rotor_blade', ALLOY)):
        c = Canvas(blank())
        for y in range(16):
            for x in range(16):
                k = (x + y) % 5
                if k in (0, 1, 2):
                    c.set(x, y, pal[[6, 4, 3][k]])
        if name.startswith('precision'):
            for y in range(2, 14, 4):
                for x in range(2, 14):
                    if (x + y) % 5 == 1:
                        c.set(x, y, pal[1])
        c.rect(0, 0, 15, 0, pal[3]); c.rect(0, 15, 15, 15, pal[1])
        c.rect(0, 0, 0, 15, pal[3]); c.rect(15, 0, 15, 15, pal[1])
        save(c.im, name)
        # Half made: the outline and some of the blades, the rest still to cut
        half = c.im.copy()
        px = half.load()
        for y in range(1, 15):
            for x in range(1, 15):
                if x + (15 - y) > 16:
                    px[x, y] = (0, 0, 0, 0)
        half.save(os.path.join(out_item, 'incomplete_' + name + '.png'))

    def item(n):
        with jar.open(f'assets/create/textures/item/{n}.png') as f:
            return Image.open(io.BytesIO(f.read())).convert('RGBA')
    recolour([item('brass_ingot')], ALLOY, ALLOY)[0].save(os.path.join(out_item, 'turbine_alloy_ingot.png'))
    recolour([item('iron_sheet')], ALLOY, ALLOY)[0].save(os.path.join(out_item, 'turbine_alloy_sheet.png'))


def rotor_metal():
    """Brushed steel for the drawn turbine rotor: light grey, streaked along u (the blade's chord),
    with a darker edge at each end of v (root and tip). The renderer tints it for each part."""
    import random
    rnd = random.Random(1957)
    im = Image.new('RGBA', (16, 16))
    streak = [rnd.randint(-9, 9) for _ in range(16)]
    for y in range(16):
        for x in range(16):
            g = 206 + streak[y] + rnd.randint(-4, 4)
            if y in (0, 15): g -= 26
            elif y in (1, 14): g -= 10
            if x in (0, 15): g -= 8
            im.putpixel((x, y), (g, g + 2, g + 5, 255))
    save(im, 'turbine_rotor_metal')


def fuel_cycle():
    """The fuel cycle: the spent rod (pellets gone dark, cladding dulled), the Spent Fuel Rack's
    steel, and the items from ore to spent fuel. Crushed ore and yellowcake recolour Create's own
    crushed ore and flour; depleted uranium is our enriched uranium gone grey."""
    out_item = os.path.join(ROOT, 'src/main/resources/assets/criticality/textures/item')
    SPENT = ['#141618', '#22262a', '#3a3530', '#5a4a3a', '#6e5a44']
    c = Canvas(blank())
    c.rect(4, 0, 11, 15, '#7d8286')
    for y in range(0, 16, 4):
        c.rect(5, y + 1, 10, y + 2, SPENT[2]); c.rect(5, y + 1, 10, y + 1, SPENT[3])
        c.rect(4, y, 11, y, '#9a9ea2')
    c.rect(4, 0, 4, 15, '#9a9ea2'); c.rect(11, 0, 11, 15, '#55595c')
    save(c.im, 'spent_fuel_rod')

    # The rack: dull stainless steel, lighter on the edges of each bar
    c = Canvas(blank())
    for y in range(16):
        for x in range(16):
            c.set(x, y, STEEL[4] if (x * 7 + y * 3) % 11 else STEEL[3])
    c.rect(0, 0, 15, 0, STEEL[5]); c.rect(0, 15, 15, 15, STEEL[2])
    c.rect(0, 0, 0, 15, STEEL[5]); c.rect(15, 0, 15, 15, STEEL[2])
    save(c.im, 'spent_fuel_rack')

    def item(n, path='assets/create/textures/item/'):
        with jar.open(path + n + '.png') as f:
            return Image.open(io.BytesIO(f.read())).convert('RGBA')
    PITCH = ['#16180f', '#22281a', '#323b24', '#465332', '#5d6b40', '#7b8a52', '#9fae6c']
    YELLOW = ['#5e4a0c', '#8a6c12', '#b28f1a', '#d4ae26', '#ecc83c', '#f7de6a', '#fff19e']
    DULL = ['#25282a', '#34383b', '#454a4d', '#575d61', '#6c7276', '#848a8e', '#a0a6aa']
    recolour([item('crushed_raw_zinc')], PITCH, PITCH)[0].save(os.path.join(out_item, 'crushed_raw_uranium.png'))
    recolour([item('wheat_flour')], YELLOW, YELLOW)[0].save(os.path.join(out_item, 'yellowcake.png'))
    enriched = Image.open(os.path.join(out_item, 'enriched_uranium.png')).convert('RGBA')
    recolour([enriched], DULL, DULL)[0].save(os.path.join(out_item, 'depleted_uranium.png'))

    def diagonal(cladding, light, dark, pellet, open_end=False):
        """A rod lying corner to corner, as items are drawn: four pixels thick, outlined."""
        im = Image.new('RGBA', (16, 16))
        px = im.load()
        for y in range(16):
            for x in range(16):
                d, along = x + y - 15, x - y
                if abs(d) > 2 or abs(along) > 13:
                    continue
                col = '#202326' if abs(d) == 2 or abs(along) >= 12 else light if d == -1 else dark if d == 1 else cladding
                if pellet and abs(d) <= 1 and abs(along) < 10 and along % 5 not in (0,):
                    col = pellet if d >= 0 else light
                if open_end and along >= 10 and abs(d) <= 1:
                    col = '#2a2d30' if d == 0 else col
                px[x, y] = hex_rgb(col) + (255,)
        return im
    diagonal('#5d6164', '#868b8f', '#3c3f42', '#3a3530').save(os.path.join(out_item, 'cooled_spent_fuel.png'))
    diagonal('#9aa3a8', '#c6ced2', '#6c7478', None, open_end=True).save(os.path.join(out_item, 'incomplete_uranium_fuel_rod.png'))
    diagonal('#9aa3a8', '#c6ced2', '#6c7478', '#d08a20', open_end=True).save(os.path.join(out_item, 'incomplete_mox_fuel_rod.png'))
    # Boron: black ceramic powder, and the control rod's tube half packed with it
    CARBIDE = ['#0d0e10', '#16181b', '#202328', '#2b2f35', '#383d45', '#4a505a', '#626a76']
    recolour([item('powdered_obsidian')], CARBIDE, CARBIDE)[0].save(os.path.join(out_item, 'boron_carbide.png'))
    diagonal('#6c7276', '#959b9f', '#474c50', '#1a1c1f', open_end=True).save(os.path.join(out_item, 'incomplete_boron_control_rod.png'))


def fuel_handling(reactor):
    """The Refuelling Hatch (a bolted plug in the casing, and the open hole) and the Fuel Handling
    Machine's sides: casing with a hazard band and a window onto the cable drum."""
    r = lambda: Canvas(reactor)
    c = r()
    c.ring(8, 8, 6.5, 4.5, STEEL)
    c.disc(8, 8, 4.5, STEEL[3])
    c.ring(8, 8, 3, 2, STEEL)
    for x, y in ((8, 2), (8, 13), (2, 8), (13, 8), (4, 4), (11, 4), (4, 11), (11, 11)):
        c.set(x, y, STEEL[6])
    save(c.im, 'refuelling_hatch_top')
    c = r()
    c.ring(8, 8, 6.5, 4.5, STEEL)
    c.disc(8, 8, 4.5, '#0b1a2c')
    for x, y in ((7, 6), (9, 8), (6, 9)):
        c.set(x, y, '#2d5f9a')
    save(c.im, 'refuelling_hatch_open')

    c = r()
    for x in range(1, 15):
        for y in (12, 13):
            c.set(x, y, HAZARD[((x + y) // 2) % 2])
    c.rect(1, 11, 14, 11, STEEL[5]); c.rect(1, 14, 14, 14, STEEL[1])
    # Window onto the cable drum
    c.bevel(3, 2, 12, 9, STEEL, inset=True)
    for y in range(3, 9):
        c.rect(4, y, 11, y, '#6f6252' if y % 2 else '#8d7e6a')
    c.rect(4, 3, 11, 3, '#3a3128')
    save(c.im, 'fuel_handling_machine')


def fuel_transfer(reactor):
    """The Fuel Transfer Tube (a sealed steel pipe with bolted flanges and a hazard band) and its
    Transfer Port (casing with the tube's mouth on the front, a hatch window on the sides)."""
    r = lambda: Canvas(reactor)
    c = Canvas(blank())
    # Pipe side, drawn across the middle 10 pixels and banded where the sections are bolted
    for x in range(3, 13):
        shade = STEEL[2] if x in (3, 12) else STEEL[3] if x in (4, 11) else STEEL[4] if x in (5, 10) else STEEL[5]
        c.rect(x, 0, x, 15, shade)
    for y in (0, 15):
        c.rect(3, y, 12, y, STEEL[1])
    for y in (6, 7, 8):
        for x in range(3, 13):
            c.set(x, y, HAZARD[((x + y) // 2) % 2])
    for x in (4, 11):
        c.set(x, 2, STEEL[6]); c.set(x, 13, STEEL[6])
    save(c.im, 'fuel_transfer_tube')
    c = Canvas(blank())
    c.disc(8, 8, 5.5, STEEL[2])
    c.ring(8, 8, 5.5, 3.5, STEEL)
    c.disc(8, 8, 3.5, '#15181c')
    for x, y in ((8, 3), (8, 12), (3, 8), (12, 8)):
        c.set(x, y, STEEL[6])
    save(c.im, 'fuel_transfer_tube_end')

    c = r()
    c.ring(8, 8, 6.5, 4.5, STEEL)
    c.ring(8, 8, 4.5, 3.5, HAZARD)
    c.disc(8, 8, 3.5, '#15181c')
    save(c.im, 'fuel_transfer_port_front')
    c = r()
    for x in range(1, 15):
        for y in (12, 13):
            c.set(x, y, HAZARD[((x + y) // 2) % 2])
    c.rect(1, 11, 14, 11, STEEL[5]); c.rect(1, 14, 14, 14, STEEL[1])
    c.bevel(4, 2, 11, 9, STEEL, inset=True)
    c.rect(5, 3, 10, 8, '#1d2126')
    c.rect(5, 5, 10, 6, STEEL[3])
    save(c.im, 'fuel_transfer_port_side')


def pool_crane(reactor):
    """The Spent Fuel Pool Crane's sides (casing, hazard band, a hook behind a window) and the Crane
    Rail (a steel rail on a concrete-grey sleeper bed, running top to bottom of the texture)."""
    r = lambda: Canvas(reactor)
    c = r()
    for x in range(1, 15):
        for y in (12, 13):
            c.set(x, y, HAZARD[((x + y) // 2) % 2])
    c.rect(1, 11, 14, 11, STEEL[5]); c.rect(1, 14, 14, 14, STEEL[1])
    c.bevel(3, 2, 12, 9, STEEL, inset=True)
    c.rect(4, 3, 11, 8, '#1d2126')
    # Hook on its cable
    c.rect(7, 3, 8, 5, STEEL[4])
    c.rect(6, 6, 9, 6, HAZARD[0]); c.rect(6, 7, 6, 8, HAZARD[0]); c.rect(9, 7, 9, 7, HAZARD[0])
    save(c.im, 'pool_crane')

    c = Canvas(blank())
    c.rect(0, 0, 15, 15, GREY[2])
    for y in range(1, 16, 4):
        c.rect(0, y, 15, y + 1, GREY[1])
    for x0 in (3, 11):
        c.rect(x0, 0, x0 + 1, 15, STEEL[5])
        c.rect(x0 + 1, 0, x0 + 1, 15, STEEL[3])
    save(c.im, 'crane_rail_top')
    c = Canvas(blank())
    c.rect(0, 10, 15, 15, GREY[2])
    c.rect(0, 10, 15, 10, GREY[4])
    c.rect(0, 15, 15, 15, GREY[1])
    save(c.im, 'crane_rail_side')


YELLOW = ['#3a2c0c', '#6b5212', '#9c7a1c', '#c49a26', '#dcb236', '#eccb5a', '#f6e39a']


def handling_parts():
    """Moving parts drawn by the crane and the Fuel Handling Machine. Each face has its own texture
    drawn at the face's real size from the top left corner, one pixel to a model pixel, so nothing
    is squeezed: the girder (16x8 side, 16x10 walkway, 10x8 end), the end truck (16x6 side with
    wheels, 10x16 top, 10x6 end), the trolley (10x6 and 12x6 sides, 10x12 deck), its cable drum
    (10x5 side, 8x5 end, 8x10 top), and the grapple (one sheet: collar side 8x4 at 0,0, collar top
    8x8 at 0,4, finger side 2x6 at 8,0, finger end 2x2 at 10,0)."""
    def face(w, h, fill=YELLOW[3], edge=True):
        c = Canvas(blank())
        c.rect(0, 0, w - 1, h - 1, fill)
        if edge:
            c.rect(0, 0, w - 1, 0, YELLOW[5]); c.rect(0, 0, 0, h - 1, YELLOW[4])
            c.rect(0, h - 1, w - 1, h - 1, YELLOW[1]); c.rect(w - 1, 0, w - 1, h - 1, YELLOW[2])
        return c

    # Girder side: flanges top and bottom, a Warren truss between, period 8
    c = face(16, 8, YELLOW[1], edge=False)
    c.rect(0, 0, 15, 1, YELLOW[3]); c.rect(0, 0, 15, 0, YELLOW[5])
    c.rect(0, 6, 15, 7, YELLOW[3]); c.rect(0, 7, 15, 7, YELLOW[1])
    for x in range(16):
        k = x % 8
        y = 2 + (k if k < 4 else 7 - k)     # 2..5 and back
        c.set(x, y, YELLOW[4])
        c.set(x, min(5, y + 1) if k < 4 else max(2, y - 1), YELLOW[2])
    for x in (0, 8):
        c.rect(x, 2, x, 5, YELLOW[3])
    for x in (3, 11):
        c.set(x, 0, YELLOW[6]); c.set(x, 7, YELLOW[6])
    save(c.im, 'crane_girder_side')
    # Walkway grating with yellow kerbs
    c = face(16, 10, STEEL[2], edge=False)
    for y in range(1, 9):
        for x in range(16):
            if x % 3 == 1 or y % 3 == 1: c.set(x, y, STEEL[4])
    c.rect(0, 0, 15, 0, HAZARD[0]); c.rect(0, 9, 15, 9, HAZARD[0])
    save(c.im, 'crane_girder_top')
    # End: the hollow box section
    c = face(10, 8)
    c.rect(2, 2, 7, 5, YELLOW[0])
    save(c.im, 'crane_girder_end')

    # End truck side: a yellow frame over two wheels on the rail
    c = face(16, 6)
    c.rect(1, 1, 14, 1, HAZARD[1])
    for cx in (3, 12):
        c.rect(cx - 2, 2, cx + 1, 5, STEEL[2])
        c.rect(cx - 1, 2, cx, 5, STEEL[4])
        c.rect(cx - 1, 3, cx, 4, STEEL[1])
    save(c.im, 'crane_truck_side')
    c = face(10, 16)
    c.rect(2, 2, 7, 13, YELLOW[2])
    c.rivets(YELLOW, at=((2, 2), (6, 2), (2, 12), (6, 12)))
    save(c.im, 'crane_truck_top')
    c = face(10, 6)
    c.rect(1, 1, 8, 1, HAZARD[1])
    c.rect(3, 3, 6, 4, YELLOW[1])
    save(c.im, 'crane_truck_end')

    # Trolley deck and sides, a hazard band low on the sides
    for name, w in (('crane_trolley_side', 10), ('crane_trolley_flank', 12)):
        c = face(w, 6)
        for x in range(1, w - 1):
            c.set(x, 4, HAZARD[(x // 2) % 2])
        c.rect(2, 1, w - 3, 2, YELLOW[2])
        save(c.im, name)
    c = face(10, 12)
    c.rect(1, 1, 8, 10, YELLOW[2])
    c.rect(4, 4, 5, 7, '#1d2126')              # where the chain goes down
    save(c.im, 'crane_trolley_top')
    # Cable drum: wound cable on the barrel, flanged ends
    c = face(10, 5, '#7d776c', edge=False)
    for x in range(10):
        for y in range(5):
            if (x + y) % 2: c.set(x, y, '#958f82')
    c.rect(0, 0, 0, 4, STEEL[4]); c.rect(9, 0, 9, 4, STEEL[4])
    c.rect(0, 4, 9, 4, '#5b564e')
    save(c.im, 'crane_drum_side')
    c = face(8, 5, STEEL[3], edge=False)
    c.rect(0, 0, 7, 0, STEEL[5]); c.rect(0, 4, 7, 4, STEEL[1])
    c.rect(3, 1, 4, 3, STEEL[1]); c.set(3, 1, STEEL[5])
    save(c.im, 'crane_drum_end')
    c = face(8, 10, '#7d776c', edge=False)
    for y in range(10):
        c.rect(1, y, 6, y, '#958f82' if y % 2 else '#6b665c')
    c.rect(0, 0, 0, 9, STEEL[4]); c.rect(7, 0, 7, 9, STEEL[4])
    save(c.im, 'crane_drum_top')

    # Grapple sheet
    c = Canvas(blank())
    c.rect(0, 0, 7, 3, STEEL[3]); c.rect(0, 0, 7, 0, STEEL[5]); c.rect(0, 3, 7, 3, STEEL[1])
    c.rect(0, 1, 7, 2, YELLOW[4]); c.rect(0, 2, 7, 2, YELLOW[2])
    c.rect(0, 4, 7, 11, STEEL[3])
    c.rect(0, 4, 7, 4, STEEL[5]); c.rect(0, 4, 0, 11, STEEL[5]); c.rect(0, 11, 7, 11, STEEL[1]); c.rect(7, 4, 7, 11, STEEL[1])
    c.rect(2, 6, 5, 9, STEEL[2]); c.rect(3, 7, 4, 8, '#1d2126')
    c.rect(8, 0, 9, 5, STEEL[4]); c.rect(9, 0, 9, 5, STEEL[2]); c.rect(8, 5, 9, 5, STEEL[1])
    c.rect(10, 0, 11, 1, STEEL[3])
    save(c.im, 'grapple')

LEADC = ['#1f1f2a', '#2c2d3b', '#3c3e50', '#505368', '#676b82', '#83879e', '#a4a8bc']


def lead_and_cask():
    """Lead: ore, raw lead, ingot, nugget, sheet and block, recoloured from Create's zinc set in
    a dull blue grey, with galena's grey cubes in the ore. The dust filter (a round charcoal
    cartridge in a steel rim). The Dry Cask: a concrete overpack with steel bands, air vents at
    foot and head, and a bolted steel lid."""
    out_item = os.path.join(ROOT, 'src/main/resources/assets/criticality/textures/item')

    def item(n):
        with jar.open('assets/create/textures/item/' + n + '.png') as f:
            return Image.open(io.BytesIO(f.read())).convert('RGBA')
    # Keep the stone of the ore as it is: only the zinc's pale green crystals become galena, the
    # grey cubes of lead ore, lit on their top left
    GALENA = ['#2a2b33', '#4a4c58', '#6f7282', '#9a9eae', '#c4c8d4']

    def crystal(c):
        h, l, sat = colorsys.rgb_to_hls(*(v / 255 for v in c[:3]))
        return sat > 0.08 and l > 0.25 or l > 0.62

    for src, name in ((template('zinc_ore'), 'lead_ore'), (template('deepslate_zinc_ore'), 'deepslate_lead_ore')):
        o = src.copy()
        px, op = src.load(), o.load()
        ls = sorted(lum(px[x, y]) for y in range(16) for x in range(16) if crystal(px[x, y]))
        lo, hi = ls[0], ls[-1]
        for y in range(16):
            for x in range(16):
                if crystal(px[x, y]):
                    t = (lum(px[x, y]) - lo) / max(1, hi - lo)
                    op[x, y] = hex_rgb(GALENA[round(t * (len(GALENA) - 1))]) + (255,)
        save(o, name)
    recolour([template('zinc_block')], LEADC, LEADC)[0].save(os.path.join(OUT, 'lead_block.png'))
    for src, name in (('raw_zinc', 'raw_lead'), ('zinc_ingot', 'lead_ingot'), ('zinc_nugget', 'lead_nugget'), ('iron_sheet', 'lead_sheet')):
        recolour([item(src)], LEADC, LEADC)[0].save(os.path.join(out_item, name + '.png'))

    # Dust filter: a round cartridge, charcoal behind a steel mesh, a threaded collar
    im = blank()
    c = Canvas(im)
    c.ring(8, 8, 6.5, 5, STEEL)
    c.disc(8, 8, 5, '#1b1b1d')
    for y in range(4, 13):
        for x in range(4, 13):
            if ((x + .5 - 8) ** 2 + (y + .5 - 8) ** 2) <= 20 and (x + y) % 2 == 0:
                c.set(x, y, '#3b3b3f')
    c.rect(6, 13, 9, 15, STEEL[2]); c.rect(6, 14, 9, 14, STEEL[4])
    c.im.save(os.path.join(out_item, 'dust_filter.png'))

    # Cask side: concrete, two steel bands, vent slots at foot and head
    CON = ['#5f6062', '#6d6e70', '#7b7c7e', '#87888a', '#939496']
    c = Canvas(blank())
    for y in range(16):
        for x in range(16):
            c.set(x, y, CON[(x * 5 + y * 3 + (x * y) % 7) % 5 // 2 + 1])
    for y in (4, 11):
        c.rect(0, y, 15, y, STEEL[4]); c.rect(0, y + 1, 15, y + 1, STEEL[2])
    for x0 in (2, 7, 12):
        c.rect(x0, 1, x0 + 1, 2, '#1d1f22'); c.rect(x0, 14, x0 + 1, 14, '#1d1f22')
    c.rect(0, 0, 15, 0, CON[4]); c.rect(0, 15, 15, 15, CON[0])
    for y in (5, 6, 7, 8, 9, 10):
        if y % 3 == 0: c.set(0, y, CON[0]); c.set(15, y, CON[0])
    save(c.im, 'dry_cask_side')
    # Lid: steel disc with a ring of bolts, on the concrete rim
    c = Canvas(blank())
    c.rect(0, 0, 15, 15, CON[2])
    c.disc(8, 8, 6.5, STEEL[3])
    c.ring(8, 8, 6.5, 5.5, STEEL)
    c.disc(8, 8, 2, STEEL[4]); c.set(7, 7, STEEL[6])
    for x, y in ((8, 3), (8, 12), (3, 8), (12, 8), (5, 5), (11, 5), (5, 11), (11, 11)):
        c.set(x - 1 if x > 8 else x, y - 1 if y > 8 else y, STEEL[6])
    save(c.im, 'dry_cask_top')
    c = Canvas(blank())
    c.rect(0, 0, 15, 15, CON[1])
    save(c.im, 'dry_cask_bottom')


def reprocessing():
    """Deepslate uranium ore (deepslate zinc ore with its crystals turned to the uranium ore's
    yellow green), and the reprocessing items: chopped spent pellets, the dark green-black oxide
    of reprocessed uranium, khaki plutonium dioxide, dark high-level waste, MOX fuel (an ingot of
    dark mixed oxide), vitrified waste in its steel canister, and buckets of nitric acid and of
    dissolved fuel."""
    out_item = os.path.join(ROOT, 'src/main/resources/assets/criticality/textures/item')

    def item(n):
        with jar.open('assets/create/textures/item/' + n + '.png') as f:
            return Image.open(io.BytesIO(f.read())).convert('RGBA')

    def crystal(c):
        h, l, sat = colorsys.rgb_to_hls(*(v / 255 for v in c[:3]))
        return sat > 0.08 and l > 0.25 or l > 0.62
    # Deepslate under the stone ore's own specks, so both ores read as one: the zinc crystals are
    # filled with the deepslate beside them, then the uranium specks are laid on where they sit
    src = template('deepslate_zinc_ore')
    o = src.copy()
    px, op = src.load(), o.load()
    for y in range(16):
        for x in range(16):
            if crystal(px[x, y]):
                for dx in range(1, 16):
                    for x2 in (x - dx, x + dx):
                        if 0 <= x2 < 16 and not crystal(px[x2, y]):
                            op[x, y] = px[x2, y]
                            break
                    else:
                        continue
                    break
    stone = Image.open(os.path.join(OUT, 'uranium_ore_block.png')).convert('RGBA').load()
    for y in range(16):
        for x in range(16):
            h, l, sat = colorsys.rgb_to_hls(*(v / 255 for v in stone[x, y][:3]))
            if sat > 0.3:
                op[x, y] = stone[x, y]
    save(o, 'deepslate_uranium_ore')

    # Spent pellets: stubby dark cylinders, rust brown with fission, chopped free of the cladding
    im = blank()
    c = Canvas(im)
    PEL = ['#1a1612', '#2c241c', '#433528', '#5c4834', '#776048']
    for x0, y0 in ((2, 9), (7, 10), (11, 8), (4, 4), (9, 3)):
        c.rect(x0, y0, x0 + 3, y0 + 3, PEL[2])
        c.rect(x0, y0, x0 + 3, y0, PEL[4]); c.rect(x0, y0 + 1, x0, y0 + 3, PEL[3])
        c.rect(x0 + 3, y0 + 1, x0 + 3, y0 + 3, PEL[1]); c.rect(x0 + 1, y0 + 3, x0 + 3, y0 + 3, PEL[1])
        c.set(x0 + 4, y0 + 1, PEL[0]); c.set(x0 + 4, y0 + 2, PEL[0]); c.rect(x0 + 1, y0 + 4, x0 + 3, y0 + 4, PEL[0])
    c.set(9, 13, '#9aa0a4'); c.set(3, 13, '#9aa0a4')
    c.im.save(os.path.join(out_item, 'spent_fuel_pellets.png'))

    REPU = ['#0f130d', '#1a2117', '#263023', '#344131', '#465641', '#5c6e55', '#788c6e']
    PUO2 = ['#2a2410', '#40361a', '#5a4c26', '#756434', '#907c44', '#ab9658', '#c8b274']
    HLW = ['#120c0a', '#1f1410', '#2e1d16', '#40271c', '#5a3422', '#7a4628', '#a2622e']
    recolour([item('wheat_flour')], REPU, REPU)[0].save(os.path.join(out_item, 'reprocessed_uranium.png'))
    recolour([item('wheat_flour')], PUO2, PUO2)[0].save(os.path.join(out_item, 'plutonium_dioxide.png'))
    recolour([item('cinder_flour')], HLW, HLW)[0].save(os.path.join(out_item, 'high_level_waste.png'))
    MOX = ['#1c1816', '#2a2421', '#3a322d', '#4c423b', '#61554b', '#7a6b5e', '#978676']
    enriched = Image.open(os.path.join(out_item, 'enriched_uranium.png')).convert('RGBA')
    recolour([enriched], MOX, MOX)[0].save(os.path.join(out_item, 'mox_fuel.png'))

    # Vitrified waste: an upright steel canister, its welded lid, and the black glass seen through a band
    im = blank()
    c = Canvas(im)
    for x in range(4, 12):
        shade = STEEL[2] if x in (4, 11) else STEEL[3] if x in (5, 10) else STEEL[5] if x == 6 else STEEL[4]
        c.rect(x, 2, x, 14, shade)
    c.rect(4, 1, 11, 1, STEEL[5]); c.rect(5, 0, 10, 0, STEEL[3])
    c.rect(4, 15, 11, 15, STEEL[1])
    c.rect(5, 6, 10, 10, '#101214')
    c.set(6, 7, '#3c4652'); c.set(7, 7, '#2a3038'); c.set(8, 9, '#4a2e1a')
    for x in (4, 11):
        c.set(x, 4, STEEL[1]); c.set(x, 12, STEEL[1])
    c.im.save(os.path.join(out_item, 'vitrified_waste.png'))

    # Buckets: the warm water bucket with its water recoloured
    bucket = Image.open(os.path.join(out_item, 'warm_water_bucket.png')).convert('RGBA')
    for name, pal in (('nitric_acid_bucket', ['#8a8450', '#b8b070', '#ddd498', '#f4eec0']),
                      ('dissolved_fuel_bucket', ['#5a6a10', '#8aa01c', '#b8cc34', '#dcec6a'])):
        o = bucket.copy()
        px = o.load()
        water = [(x, y) for y in range(16) for x in range(16)
                 if px[x, y][3] and colorsys.rgb_to_hls(*(v / 255 for v in px[x, y][:3]))[2] > 0.25
                 and px[x, y][2] > px[x, y][0] + 30]
        ls = sorted(lum(px[p]) for p in water)
        for p in water:
            t = (lum(px[p]) - ls[0]) / max(1, ls[-1] - ls[0])
            px[p] = hex_rgb(pal[round(t * (len(pal) - 1))]) + (255,)
        o.save(os.path.join(out_item, name + '.png'))


def medicine():
    """Potash (white salt) and kelp ash (grey green), as flours; potassium iodide as loose white
    tablets with a score line; Prussian blue as two deep blue capsules. And the two effects' icons."""
    base = os.path.join(ROOT, 'src/main/resources/assets/criticality/textures')
    out_item = os.path.join(base, 'item')

    def item(n):
        with jar.open('assets/create/textures/item/' + n + '.png') as f:
            return Image.open(io.BytesIO(f.read())).convert('RGBA')
    POT = ['#6e6c68', '#8e8b85', '#aba79f', '#c4c0b7', '#d8d5cc', '#e8e6df', '#f6f5f0']
    KASH = ['#1e221d', '#2f352c', '#434b3e', '#596252', '#6f7967', '#88927e', '#a2ab97']
    recolour([item('wheat_flour')], POT, POT)[0].save(os.path.join(out_item, 'potash.png'))
    recolour([item('cinder_flour')], KASH, KASH)[0].save(os.path.join(out_item, 'kelp_ash.png'))

    TAB = ['#5d5a55', '#a8a49b', '#cfcbc1', '#e9e6de', '#fbfaf6']

    def tablet(c, x, y):
        """A round tablet lying down, 7 wide and 5 high, its edge below and a line across the top."""
        c.rect(x + 1, y, x + 5, y, TAB[4]); c.rect(x, y + 1, x + 6, y + 2, TAB[3])
        c.rect(x + 1, y + 1, x + 2, y + 1, TAB[4])
        c.rect(x, y + 3, x + 6, y + 3, TAB[2]); c.rect(x + 1, y + 4, x + 5, y + 4, TAB[1])
        c.rect(x + 3, y, x + 3, y + 2, TAB[1])
        c.rect(x + 1, y + 5, x + 5, y + 5, TAB[0]); c.set(x, y + 4, TAB[0]); c.set(x + 6, y + 4, TAB[0])
    c = Canvas(blank())
    tablet(c, 5, 2); tablet(c, 1, 8); tablet(c, 8, 9)
    c.im.save(os.path.join(out_item, 'potassium_iodide.png'))

    BLUE = ['#0a1230', '#12235c', '#1c3a8a', '#2f58b8', '#7fa2e8']

    def capsule(im, x0, y0, n, r):
        """A capsule from bottom left to top right with a dark outline: a dark half and a lighter one."""
        px = im.load()
        for y in range(im.height):
            for x in range(im.width):
                t = max(0, min(n, ((x - x0) - (y - y0)) / 2))
                d = ((x - x0 - t) ** 2 + (y - y0 + t) ** 2) ** 0.5
                if d < r:
                    side = (x - x0) + (y - y0)
                    light = t > n / 2
                    shade = 0 if d > r - 1 else 4 if light and side < 1 - r else 3 if light or side < 0 else 2
                    px[x, y] = hex_rgb(BLUE[shade]) + (255,)
        return im
    im = capsule(blank(), 3, 7, 4, 2.6)
    capsule(im, 7, 12, 5, 2.6).save(os.path.join(out_item, 'prussian_blue.png'))

    # Effect icons, 18 pixels: a tablet and a capsule, each on its own
    icon = Image.new('RGBA', (18, 18), (0, 0, 0, 0))
    px = icon.load()
    for y in range(18):
        for x in range(18):
            d = ((x - 8.5) ** 2 + (y - 8.5) ** 2) ** 0.5
            if d < 8.4:
                px[x, y] = hex_rgb(TAB[0] if d > 7.4 else TAB[2] if x + y > 21 else TAB[4] if x + y < 13 else TAB[3]) + (255,)
            if d < 6 and x in (8, 9):
                px[x, y] = hex_rgb(TAB[1]) + (255,)
    icon.save(os.path.join(base, 'mob_effect', 'iodine_protection.png'))
    icon = capsule(Image.new('RGBA', (18, 18), (0, 0, 0, 0)), 5, 12, 7, 4.6)
    icon.save(os.path.join(base, 'mob_effect', 'caesium_binding.png'))


def enrichment():
    """Fluorite, a cluster of cubes from violet to green, and the enriched uranium of 4 and 5 percent: that of
    3 percent, gone teal and blue. The rings on the rods of those grades (rod_grade) have the same colours."""
    out_item = os.path.join(ROOT, 'src/main/resources/assets/criticality/textures/item')
    TEAL = ['#0c3a34', '#14564c', '#1d7768', '#2a9c87', '#45c2a6', '#7be0c4', '#b9f7e2']
    BLUE = ['#10294f', '#183d74', '#24569c', '#3575c4', '#5598e4', '#8abef6', '#c4e2ff']
    enriched = Image.open(os.path.join(out_item, 'enriched_uranium.png')).convert('RGBA')
    for grade, pal in ((4, TEAL), (5, BLUE)):
        recolour([enriched], pal, pal)[0].save(os.path.join(out_item, 'enriched_uranium_%d.png' % grade))
        c = Canvas(blank())
        for y in range(16):
            c.rect(0, y, 15, y, pal[[5, 4, 3, 2][y % 4]])
        save(c.im, 'rod_grade_%d' % grade)
    VIOLET = ['#2a1440', '#46226a', '#6a3a9a', '#9160c4', '#b78ae2', '#e0c4fb']
    MINT = ['#143a30', '#22604c', '#38896a', '#5cb48e', '#8fd9b4', '#d2f7e2']
    c = Canvas(blank())

    def cube(x, y, n, pal):
        """A cube seen from a corner above: a lit top, a side in light and one in shade, a dark outline."""
        c.rect(x, y, x + 2 * n + 1, y + 2 * n, pal[0])
        for i in range(n):
            c.rect(x + 1, y + 1 + n // 2 + i, x + n, y + 1 + n // 2 + i, pal[3])
            c.rect(x + n + 1, y + 1 + n // 2 + i, x + 2 * n, y + 1 + n // 2 + i, pal[2])
        c.rect(x + 1, y + 1, x + 2 * n, y + n // 2, pal[4])
        c.rect(x + 1, y + 1, x + n, y + 1, pal[5])
        c.rect(x + 1, y + 1 + n // 2 + n, x + n, y + 2 * n - 1, pal[2]); c.rect(x + n + 1, y + 1 + n // 2 + n, x + 2 * n, y + 2 * n - 1, pal[1])
        c.set(x + 1, y + 2 + n // 2, pal[4])
    cube(6, 1, 4, VIOLET); cube(1, 6, 3, MINT); cube(7, 8, 3, VIOLET)
    c.im.save(os.path.join(out_item, 'fluorite.png'))


def main():
    global jar
    jar = zipfile.ZipFile(sys.argv[1])
    os.makedirs(OUT, exist_ok=True)
    reactor = recolour([template('railway_casing')], STEEL, LEAD)[0]
    casings()
    turbine = Image.open(os.path.join(OUT, 'turbine_casing.png')).convert('RGBA')
    blocks(reactor, turbine)
    rotor_metal()
    tier_blades()
    fuel_cycle()
    fuel_handling(reactor)
    fuel_transfer(reactor)
    pool_crane(reactor)
    handling_parts()
    lead_and_cask()
    reprocessing()
    medicine()
    mimic_board()
    control_desk()
    trace_pen()
    pressure_tank()
    enrichment()


if __name__ == '__main__':
    main()
