"""Draws the Geiger counter (13 front frames, one per needle position, plus the side) and the
dosimeter item textures. Run from the repository root: python3 tools/instruments.py"""
import math
from PIL import Image

OUT = 'src/main/resources/assets/criticality/textures/item/'
# Create's brass and andesite-steel ramps, light to dark
BRASS = ['#fff1a8', '#f6d57a', '#e0b050', '#b98235', '#7d5222', '#4a2f14']
STEEL = ['#d9dcd6', '#aeb2ad', '#83877f', '#5c5f5a', '#3a3c39', '#222321']
CREAM, CREAM_DARK = '#f4ecd2', '#d8ccab'
GREEN, AMBER, RED = '#5cbf3a', '#f0b429', '#d83a2a'
LCD_BG, LCD_OFF, LCD_ON = '#17261a', '#22392a', '#8af26a'


def rgba(c):
    c = c.lstrip('#')
    return tuple(int(c[i:i + 2], 16) for i in (0, 2, 4)) + (255,)


def rect(px, x0, y0, x1, y1, c):
    for y in range(y0, y1):
        for x in range(x0, x1):
            px[x, y] = rgba(c)


def bevel(px, x0, y0, x1, y1, light, mid, dark, edge):
    """A raised panel: light top-left, dark bottom-right, outlined."""
    rect(px, x0, y0, x1, y1, mid)
    rect(px, x0, y0, x1, y0 + 1, light)
    rect(px, x0, y0, x0 + 1, y1, light)
    rect(px, x0, y1 - 1, x1, y1, dark)
    rect(px, x1 - 1, y0, x1, y1, dark)
    for x in range(x0 - 1, x1 + 1):
        px[x, y0 - 1] = px[x, y1] = rgba(edge)
    for y in range(y0 - 1, y1 + 1):
        px[x0 - 1, y] = px[x1, y] = rgba(edge)


# The radiation sign, placed by hand: at this size a drawn one only reads as a blot
TREFOIL = [
    '...........',
    '.XXX...XXX.',
    'XXXXX.XXXXX',
    '.XXXX.XXXX.',
    '..XX...XX..',
    '.....X.....',
    '...........',
    '....XXX....',
    '...XXXXX...',
    '...XXXXX...',
    '....XXX....',
]


def trefoil(px, x0, y0, fg):
    for y, row in enumerate(TREFOIL):
        for x, ch in enumerate(row):
            if ch == 'X':
                px[x0 + x, y0 + y] = rgba(fg)


def geiger_front(frame):
    im = Image.new('RGBA', (64, 64), (0, 0, 0, 0))
    px = im.load()
    # The three faces of the model, as laid out on the texture: dial 14-50 x 4-24,
    # screen 18-46 x 24-40, grille 14-50 x 40-60
    bevel(px, 15, 5, 49, 23, BRASS[1], BRASS[2], BRASS[4], BRASS[5])
    bevel(px, 19, 24, 45, 39, BRASS[1], BRASS[2], BRASS[4], BRASS[5])
    bevel(px, 15, 41, 49, 59, BRASS[1], BRASS[2], BRASS[4], BRASS[5])

    # Dial: a cream half-moon with a green, amber and red scale and a dark needle
    cx, cy, r = 32, 21, 14
    for y in range(7, 22):
        for x in range(17, 48):
            d = math.hypot(x + 0.5 - cx, y + 0.5 - cy)
            if d <= r and y + 0.5 <= cy:
                px[x, y] = rgba(CREAM)
                if d > r - 0.9:
                    px[x, y] = rgba(STEEL[4])
                elif r - 3.2 < d <= r - 1.6:
                    ang = math.degrees(math.atan2(cy - y - 0.5, x + 0.5 - cx))  # 180 left .. 0 right
                    t = 1 - ang / 180
                    px[x, y] = rgba(GREEN if t < 0.5 else AMBER if t < 0.78 else RED)
    for i in range(0, 11):
        ang = math.radians(180 - i * 18)
        for d in (r - 4.2, r - 3.6):
            px[int(cx + d * math.cos(ang)), int(cy - d * math.sin(ang))] = rgba(STEEL[4])
    t = frame / 12
    # The needle rests a little off the stop, so it shows even at zero
    ang = math.radians(170 - t * 160)
    for s in range(0, 23):
        d = s * 0.5
        x, y = cx + d * math.cos(ang), cy - 0.5 - d * math.sin(ang)
        if 7 <= y < 21:
            px[int(x), int(y)] = rgba('#1c1c1c' if frame < 10 else RED)
    rect(px, cx - 2, cy - 2, cx + 2, cy, STEEL[4])
    rect(px, cx - 1, cy - 2, cx + 1, cy - 1, STEEL[1])

    # Screen: a dark LCD; the bars fill with the count
    rect(px, 21, 26, 43, 37, STEEL[5])
    rect(px, 22, 27, 42, 36, LCD_BG)
    bars = 9
    lit = round(t * bars)
    for i in range(bars):
        x = 23 + i * 2
        h = 2 + i * 6 // bars
        rect(px, x, 35 - h, x + 1, 35, LCD_ON if i < lit else LCD_OFF)
    # a small "power" lamp
    rect(px, 39, 28, 41, 30, LCD_ON if frame > 0 else LCD_OFF)

    # Grille: speaker slots on the left, the trefoil badge on the right
    for row in range(5):
        y = 44 + row * 3
        rect(px, 18, y, 33, y + 2, STEEL[5])
        rect(px, 18, y, 33, y + 1, STEEL[4])
    rect(px, 35, 43, 48, 57, BRASS[4])
    rect(px, 36, 44, 47, 56, AMBER)
    trefoil(px, 36, 44, '#1c1c1c')
    # screws in the corners
    for x, y in ((16, 6), (47, 6), (16, 57), (47, 57)):
        px[x, y] = rgba(STEEL[2])
    return im


def geiger_side():
    im = Image.new('RGBA', (16, 16))
    px = im.load()
    rect(px, 0, 0, 16, 16, BRASS[2])
    for i in range(16):
        px[i, 0] = px[0, i] = rgba(BRASS[1])
        px[i, 15] = px[15, i] = rgba(BRASS[4])
    for x in range(2, 14, 3):
        rect(px, x, 3, x + 1, 13, BRASS[3])
    return im


def dosimeter():
    """A pocket pen dosimeter, held at an angle like a tool: brass caps, a steel barrel with a
    glass window and its scale, and a pocket clip."""
    im = Image.new('RGBA', (16, 16), (0, 0, 0, 0))
    px = im.load()

    def put(x, y, c):
        if 0 <= x < 16 and 0 <= y < 16:
            px[x, y] = rgba(c)

    # Walk the barrel from the eyepiece (bottom left) to the charging end (top right)
    for i in range(12):
        x, y = 2 + i, 13 - i
        if i < 2:
            body = (BRASS[1], BRASS[2], BRASS[4])          # eyepiece cap
        elif i >= 10:
            body = (BRASS[1], BRASS[2], BRASS[4])          # charging cap
        elif 4 <= i <= 7:
            body = ('#e8f6ff', '#bfe3f2', '#6f9fb3')       # glass window
        else:
            body = (STEEL[1], STEEL[2], STEEL[4])
        put(x - 1, y, body[0])
        put(x, y, body[1])
        put(x, y + 1, body[1])
        put(x + 1, y + 1, body[2])
        # outline
        put(x - 1, y - 1, STEEL[5])
        put(x - 2, y, STEEL[5])
        put(x + 2, y + 1, STEEL[5])
        put(x + 1, y + 2, STEEL[5])
    # the quartz fibre against the scale inside the window
    put(7, 8, '#1c1c1c')
    put(8, 7, RED)
    # cap ends
    put(0, 14, STEEL[5]); put(1, 15, STEEL[5]); put(0, 15, STEEL[5])
    put(15, 1, STEEL[5]); put(14, 0, STEEL[5]); put(15, 0, STEEL[5])
    put(14, 1, BRASS[3])
    # pocket clip along the top edge
    for x, y, c in ((8, 3, STEEL[3]), (9, 2, STEEL[1]), (10, 1, STEEL[1]), (11, 0, STEEL[2])):
        put(x, y, c)
    return im


def gauge_item(rod):
    """A control-room dial on its steel plate, as it shows in the inventory."""
    import math
    im = Image.new('RGBA', (16, 16), (0, 0, 0, 0))
    px = im.load()
    rect(px, 1, 1, 15, 15, STEEL[3])
    rect(px, 1, 1, 15, 2, STEEL[2]); rect(px, 1, 1, 2, 15, STEEL[2])
    rect(px, 1, 14, 15, 15, STEEL[4]); rect(px, 14, 1, 15, 15, STEEL[4])
    cx, cy, r = 7.5, (6.0 if rod else 7.5), (4.6 if rod else 5.6)
    bezel = STEEL[1] if rod else '#26282c'
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - cx, y - cy)
            if d <= r: px[x, y] = rgba(bezel)
            if d <= r - 1: px[x, y] = rgba('#e6e1cf')
    # Scale and needle
    zones = ['#5cbf3a', '#5cbf3a', '#e0b030', '#d8402a'] if not rod else ['#8c7ce0'] * 4
    for k in range(9):
        a = math.radians(135 + 270 * k / 8)
        x, y = round(cx + math.cos(a) * (r - 1.6)), round(cy + math.sin(a) * (r - 1.6))
        px[x, y] = rgba(zones[min(3, k * 4 // 9)])
    a = math.radians(135 + 270 * (0.62 if not rod else 0.3))
    for t in range(0, 4):
        px[round(cx + math.cos(a) * t), round(cy + math.sin(a) * t)] = rgba('#1e1e1e')
    px[round(cx), round(cy)] = rgba('#2b2b2b')
    if rod:
        px[5, 12] = rgba('#3a3c39'); px[6, 12] = rgba('#5cff4a'); px[5, 13] = rgba('#2f8a26'); px[6, 13] = rgba('#2f8a26')
        px[9, 12] = rgba('#3a3c39'); px[10, 12] = rgba('#ff3a2a'); px[9, 13] = rgba('#8a2018'); px[10, 13] = rgba('#8a2018')
    return im


def machine_gauge_item():
    """A Machine Gauge: the dial on its plate with a blue scale, and a pipe stub under it for the plant's water."""
    im = Image.new('RGBA', (16, 16), (0, 0, 0, 0))
    px = im.load()
    rect(px, 1, 1, 15, 15, STEEL[3])
    rect(px, 1, 1, 15, 2, STEEL[2]); rect(px, 1, 1, 2, 15, STEEL[2])
    rect(px, 1, 14, 15, 15, STEEL[4]); rect(px, 14, 1, 15, 15, STEEL[4])
    cx, cy, r = 7.5, 6.5, 5.0
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - cx, y - cy)
            if d <= r: px[x, y] = rgba('#26282c')
            if d <= r - 1: px[x, y] = rgba('#e6e1cf')
    zones = ['#3f76e4', '#3f76e4', '#3f76e4', '#e0a030']
    for k in range(9):
        a = math.radians(135 + 270 * k / 8)
        x, y = round(cx + math.cos(a) * (r - 1.6)), round(cy + math.sin(a) * (r - 1.6))
        px[x, y] = rgba(zones[min(3, k * 4 // 9)])
    a = math.radians(135 + 270 * 0.4)
    for t in range(0, 4):
        px[round(cx + math.cos(a) * t), round(cy + math.sin(a) * t)] = rgba('#1e1e1e')
    px[round(cx), round(cy)] = rgba('#2b2b2b')
    # The pipe stub along the bottom, with its flange
    rect(px, 2, 12, 14, 14, '#b4643a')
    rect(px, 2, 12, 14, 13, '#e28a52')
    rect(px, 2, 11, 3, 15, '#8a4628'); rect(px, 13, 11, 14, 15, '#8a4628')
    rect(px, 7, 11, 9, 12, '#5c5f5a')
    return im


def keypad_item():
    """The Setpoint Keypad: a beige plate, two red readouts on top, the entry readout and two buttons, and the keys."""
    im = Image.new('RGBA', (16, 16), (0, 0, 0, 0))
    px = im.load()
    rect(px, 0, 0, 16, 16, '#8a8577')
    rect(px, 0, 0, 16, 1, '#a49f90'); rect(px, 0, 0, 1, 16, '#a49f90')
    rect(px, 0, 15, 16, 16, '#5e5a50'); rect(px, 15, 0, 16, 16, '#5e5a50')
    # Readouts: steam and target, then entry
    for x0, x1 in ((1, 7), (9, 15)):
        rect(px, x0, 1, x1, 4, '#121212')
        for x in range(x0 + 1, x1 - 1, 2):
            px[x, 2] = rgba('#ff3b24')
    rect(px, 1, 5, 7, 8, '#121212')
    for x in (3, 5):
        px[x, 6] = rgba('#ff3b24')
    # SET (grey) and RESET (red) buttons with their black labels
    for y, cap in ((10, '#3a3a3a'), (13, '#c8261c')):
        rect(px, 1, y, 3, y + 2, cap)
        rect(px, 4, y, 7, y + 2, '#1c1c1c')
        px[5, y] = rgba('#e8e8e0')
    # The keys, three by four
    rect(px, 8, 5, 15, 15, '#2e2e2e')
    for row in range(4):
        for col in range(3):
            x, y = 9 + col * 2, 6 + row * 2
            px[x, y] = rgba('#d2d0c8')
    return im


BLOCK_OUT = 'src/main/resources/assets/criticality/textures/block/'


def alarm_textures():
    """The reactor alarm: a steel base, and a red lens, dark or lit, with a cage over it."""
    base = Image.new('RGBA', (16, 16))
    px = base.load()
    rect(px, 0, 0, 16, 16, STEEL[3])
    rect(px, 0, 0, 16, 1, STEEL[2]); rect(px, 0, 0, 1, 16, STEEL[2])
    rect(px, 0, 15, 16, 16, STEEL[4]); rect(px, 15, 0, 16, 16, STEEL[4])
    for x, y in ((2, 2), (13, 2), (2, 13), (13, 13)):
        px[x, y] = rgba(STEEL[1])
    lenses = []
    for lit in (False, True):
        im = Image.new('RGBA', (16, 16))
        q = im.load()
        shades = ['#ff8a70', '#ff3a22', '#d81e10', '#a01208'] if lit else ['#9a3a30', '#6e2018', '#561610', '#3e0e0a']
        for y in range(16):
            for x in range(16):
                q[x, y] = rgba(shades[min(3, (abs(x - 5) + abs(y - 4)) // 4)])
        # The cage bars
        for x in (0, 5, 10, 15):
            rect(q, x, 0, x + 1, 16, STEEL[4])
        rect(q, 0, 0, 16, 1, STEEL[4])
        if lit:
            q[6, 3] = rgba('#ffe0d0'); q[7, 3] = rgba('#ffe0d0'); q[6, 4] = rgba('#ffc0a8')
        lenses.append(im)
    return base, lenses[0], lenses[1]


def drive_line_textures():
    """The control rod drive line (a threaded lead screw) and the gripper at its foot."""
    line = Image.new('RGBA', (16, 16))
    px = line.load()
    for y in range(16):
        for x in range(4):
            # A thread winding down the screw: light crest, dark root
            phase = (y + x) % 4
            px[x, y] = rgba([STEEL[1], STEEL[2], STEEL[3], STEEL[4]][phase])
    rect(px, 0, 0, 4, 4, STEEL[2]); px[1, 1] = rgba(STEEL[4]); px[2, 2] = rgba(STEEL[4])
    grip = Image.new('RGBA', (16, 16))
    q = grip.load()
    # Body top and bottom (10x10): steel plate with the latch slots
    rect(q, 0, 0, 10, 10, STEEL[3])
    rect(q, 0, 0, 10, 1, STEEL[2]); rect(q, 0, 0, 1, 10, STEEL[2])
    rect(q, 0, 9, 10, 10, STEEL[4]); rect(q, 9, 0, 10, 10, STEEL[4])
    rect(q, 3, 3, 7, 7, STEEL[5])
    for x, y in ((1, 4), (8, 4), (4, 1), (4, 8)):
        rect(q, x, y, x + 1, y + 2, STEEL[5]) if x in (1, 8) else rect(q, x, y, x + 2, y + 1, STEEL[5])
    # Body sides (10x5): a blue coil band over dark latch fingers
    rect(q, 0, 10, 10, 15, STEEL[3])
    rect(q, 0, 10, 10, 11, STEEL[2])
    rect(q, 0, 11, 10, 13, '#2d5a9a'); rect(q, 0, 11, 10, 12, '#4a7cc4')
    for x in (0, 3, 6, 9):
        rect(q, x, 13, x + 1, 15, STEEL[5])
    # Collar (6x2)
    rect(q, 10, 12, 16, 14, STEEL[2]); rect(q, 10, 13, 16, 14, STEEL[4])
    # Stub of the screw above the collar (4x14)
    for y in range(14):
        for x in range(12, 16):
            q[x, y] = rgba([STEEL[1], STEEL[2], STEEL[3], STEEL[4]][(y + x) % 4])
    return line, grip


def black_box_textures():
    """The black box (orange, as real ones are, with reflective stripes) and its locator."""
    box = Image.new('RGBA', (16, 16))
    px = box.load()
    rect(px, 0, 0, 16, 16, '#e8731c')
    rect(px, 0, 0, 16, 1, '#f5994a'); rect(px, 0, 0, 1, 16, '#f5994a')
    rect(px, 0, 15, 16, 16, '#9e4a0c'); rect(px, 15, 0, 16, 16, '#9e4a0c')
    # Reflective stripes and a black name plate
    rect(px, 0, 3, 16, 5, '#e9ecea'); rect(px, 0, 4, 16, 5, '#c4c8c6')
    rect(px, 0, 11, 16, 13, '#e9ecea'); rect(px, 0, 12, 16, 13, '#c4c8c6')
    rect(px, 3, 6, 13, 10, '#1a1a1a')
    for x in (4, 6, 7, 9, 11):
        rect(px, x, 7, x + 1, 9, '#e8731c')
    for x, y in ((1, 1), (14, 1), (1, 14), (14, 14)):
        px[x, y] = rgba(STEEL[3])

    loc = Image.new('RGBA', (16, 16))
    q = loc.load()
    # Antenna
    rect(q, 10, 0, 11, 5, STEEL[2]); q[10, 0] = rgba('#e02424')
    # Body
    rect(q, 4, 4, 12, 15, STEEL[4])
    rect(q, 5, 5, 11, 14, STEEL[3])
    rect(q, 5, 5, 11, 6, STEEL[2])
    # Screen with a signal trace
    rect(q, 6, 7, 10, 10, '#0c1a10')
    for x, y in ((6, 9), (7, 8), (8, 9), (9, 7)):
        q[x, y] = rgba('#55e07a')
    # Dial and lamp
    rect(q, 6, 11, 8, 13, STEEL[1]); q[7, 12] = rgba(STEEL[4])
    q[9, 12] = rgba('#e8731c')
    return box, loc


def heat_display_textures():
    """The Core Heat Display: a dark screen with a few hot and cool regions, in a steel frame
    (the block's screen is drawn live; this is for the item and the sides)."""
    front = Image.new('RGBA', (16, 16))
    px = front.load()
    bevel(px, 1, 1, 15, 15, STEEL[1], STEEL[3], STEEL[4], STEEL[5])
    rect(px, 2, 2, 14, 14, '#0b0e12')
    heat = ['#2ea06a', '#e8d23a', '#f08020', '#e02424', '#2ea06a', '#e8d23a', '#e8d23a', '#2ea06a']
    for i, c in enumerate(heat):
        rect(px, 3 + (i % 4) * 3, 3 + (i // 4) * 5, 5 + (i % 4) * 3, 7 + (i // 4) * 5, c)
    side = Image.new('RGBA', (16, 16))
    q = side.load()
    bevel(q, 1, 1, 15, 15, STEEL[1], STEEL[3], STEEL[4], STEEL[5])
    for y in (5, 8, 11):
        rect(q, 4, y, 12, y + 1, STEEL[5])
    return front, side


def plant_anchor_textures():
    """The Plant Anchor: a heavy steel drum with brass bands and a green ender lens on each side,
    and a shaft socket on its ends."""
    side = Image.new('RGBA', (16, 16))
    px = side.load()
    bevel(px, 1, 1, 15, 15, STEEL[2], STEEL[3], STEEL[4], STEEL[5])
    rect(px, 1, 3, 15, 5, BRASS[2]); rect(px, 1, 4, 15, 5, BRASS[3])
    rect(px, 1, 11, 15, 13, BRASS[2]); rect(px, 1, 12, 15, 13, BRASS[3])
    # The lens
    rect(px, 5, 6, 11, 10, STEEL[5])
    rect(px, 6, 6, 10, 10, '#1f6b4f'); rect(px, 7, 7, 9, 9, '#4fe0a0'); px[7, 7] = rgba('#c8ffe6')
    end = Image.new('RGBA', (16, 16))
    q = end.load()
    bevel(q, 1, 1, 15, 15, STEEL[1], STEEL[3], STEEL[4], STEEL[5])
    rect(q, 4, 4, 12, 12, BRASS[3]); rect(q, 5, 5, 11, 11, BRASS[2])
    rect(q, 6, 6, 10, 10, STEEL[5])
    for x, y in ((2, 2), (13, 2), (2, 13), (13, 13)):
        q[x, y] = rgba(STEEL[0])
    # The end the shaft comes out of
    shaft_end = end.copy()
    port(shaft_end.load())
    return side, end, shaft_end


def signal_textures():
    """The Cable Hub: a grey junction box with brass terminals and a green status lamp, and the
    Signal Cable: a coil of black insulated wire with copper ends showing."""
    hub = Image.new('RGBA', (16, 16))
    px = hub.load()
    # The hub's model is 10 px wide: the face uses the middle of the texture
    bevel(px, 3, 3, 13, 13, STEEL[1], STEEL[2], STEEL[3], STEEL[5])
    for x, y in ((4, 4), (11, 4), (4, 11), (11, 11)):
        px[x, y] = rgba(STEEL[4])
    rect(px, 6, 6, 10, 10, STEEL[5])
    for x, y in ((6, 6), (9, 6), (6, 9), (9, 9)):
        px[x, y] = rgba(BRASS[1])
    px[7, 7] = rgba('#4fe0a0'); px[8, 8] = rgba('#1f6b4f'); px[8, 7] = rgba('#2fa070'); px[7, 8] = rgba('#2fa070')
    coil = Image.new('RGBA', (16, 16))
    q = coil.load()
    dark, mid, light = '#18181b', '#2c2c31', '#4a4a52'
    import math
    for y in range(16):
        for x in range(16):
            r = math.hypot(x - 7.5, y - 8)
            if 3 <= r <= 6.6:
                band = int(r * 2) % 2
                q[x, y] = rgba(light if (x + y) % 5 == 0 else (mid if band else dark))
    # The loose end, stripped to copper
    for i, (x, y) in enumerate(((12, 4), (13, 3), (14, 2))):
        q[x, y] = rgba('#e08a4f' if i else mid)
    q[14, 1] = rgba('#f4b07a')
    return hub, coil


def data_port_texture():
    """The Reactor Data Port: a reactor casing block with a terminal plate set in it, four brass
    cable sockets around a green status lamp."""
    img = Image.open(BLOCK_OUT + 'reactor_casing.png').convert('RGBA').copy()
    px = img.load()
    bevel(px, 3, 3, 13, 13, STEEL[3], STEEL[4], STEEL[5], '#141414')
    for x, y in ((4, 4), (10, 4), (4, 10), (10, 10)):
        rect(px, x, y, x + 2, y + 2, BRASS[3]); px[x, y] = rgba(BRASS[1])
        px[x + 1, y + 1] = rgba('#101010')
    rect(px, 7, 7, 9, 9, '#2fa070'); px[7, 7] = rgba('#8fffd0')
    return img


def control_room_textures():
    """The computer terminal's steel cabinet, its cream door with a vent and handle, and the
    green screen behind it; and the item icons of the SCRAM button and the switch panel."""
    body = Image.new('RGBA', (16, 16)); px = body.load()
    bevel(px, 1, 1, 15, 15, STEEL[2], STEEL[3], STEEL[4], STEEL[5])
    door = Image.new('RGBA', (16, 16)); q = door.load()
    bevel(q, 1, 1, 15, 15, '#efe9d6', '#ddd5bd', '#b9b096', '#7d765f')
    for y in (3, 5, 7):
        rect(q, 4, y, 12, y + 1, '#8f876d')
    rect(q, 6, 11, 10, 13, STEEL[4]); rect(q, 6, 11, 10, 12, STEEL[2])
    screen = Image.new('RGBA', (16, 16)); r = screen.load()
    rect(r, 0, 0, 16, 16, '#0c1a10')
    rect(r, 1, 1, 15, 15, '#0f2a17')
    import random
    rnd = random.Random(7)
    for y in range(3, 14, 2):
        w = rnd.randint(4, 11)
        rect(r, 2, y, 2 + w, y + 1, '#46e07a' if y != 3 else '#a8ffc4')
    rect(r, 2, 13, 4, 14, '#a8ffc4')
    button = Image.new('RGBA', (16, 16)); b = button.load()
    rect(b, 1, 1, 15, 15, '#2a2a2a')
    for x in range(1, 15, 3):
        rect(b, x, 1, x + 1, 15, '#e0b020')
    rect(b, 4, 4, 12, 12, '#3a3d42')
    rect(b, 5, 5, 11, 11, '#d0241e'); rect(b, 5, 5, 11, 6, '#ff6a5a'); rect(b, 5, 10, 11, 11, '#8a1612')
    panel = Image.new('RGBA', (16, 16)); c = panel.load()
    bevel(c, 1, 1, 15, 15, '#4a5056', '#2e3236', '#24272a', '#141618')
    lamps = ['#8fbdeb', '#f0d060', '#5cff4a', '#ffaa00', '#ffaa00', '#ff3a2a']
    for i in range(6):
        x = 2 if i % 2 == 0 else 9; y = 1 + (i // 2) * 5
        rect(c, x, y, x + 4, y + 4, '#9da3aa'); rect(c, x + 1, y + (1 if i % 3 else 2), x + 3, y + 3, '#d5d9de')
        c[x + 5, y + 2] = rgba(lamps[i])
    # The switch panel: three toggles in a row with their lamps
    panel = Image.new('RGBA', (16, 16)); c = panel.load()
    rect(c, 0, 4, 16, 13, '#2e3236')
    for i, lamp in enumerate(['#ffaa00', '#ffaa00', '#ff3a2a']):
        x = 1 + i * 5
        c[x + 1, 5] = c[x + 2, 5] = rgba(lamp)
        rect(c, x, 7, x + 4, 12, '#9da3aa'); rect(c, x + 1, 8, x + 3, 11, '#5a6068'); rect(c, x + 1, 8, x + 3, 9, '#d5d9de')
    # The mode panel: three grey push buttons between rails, a lamp above each
    modes = Image.new('RGBA', (16, 16)); d = modes.load()
    rect(d, 0, 4, 16, 13, '#6e7268')
    for x in (0, 5, 10, 15):
        rect(d, x, 4, x + 1, 13, '#c4c8cc')
    for i in range(3):
        x = 1 + i * 5
        d[x + 1, 5] = d[x + 2, 5] = rgba('#ff7a50' if i == 2 else '#5a1e16')
        rect(d, x, 8, x + 4, 12, '#9ea39a'); rect(d, x, 11, x + 4, 12, '#7a7f76')
    return body, door, screen, button, panel, modes


def plotter_textures():
    """The Plotter's cabinet: steel sides, a front with a paper slot, two pen knobs and a lamp,
    and a top that frames the paper window."""
    side = Image.new('RGBA', (16, 16)); px = side.load()
    bevel(px, 1, 1, 15, 15, STEEL[1], STEEL[2], STEEL[3], STEEL[5])
    for y in (6, 8, 10):
        rect(px, 4, y, 12, y + 1, STEEL[4])
    front = side.copy(); q = front.load()
    rect(q, 2, 5, 14, 7, '#1a1a1a'); rect(q, 3, 6, 13, 7, '#f2ecdc')
    rect(q, 3, 10, 6, 13, '#c8231e'); rect(q, 4, 11, 5, 12, '#ff6a5a')
    rect(q, 10, 10, 13, 13, '#1f4fc8'); rect(q, 11, 11, 12, 12, '#6a9aff')
    q[8, 11] = rgba('#5cff4a')
    top = Image.new('RGBA', (16, 16)); r = top.load()
    bevel(r, 1, 1, 15, 15, STEEL[0], STEEL[1], STEEL[3], STEEL[5])
    rect(r, 2, 2, 14, 14, '#202224')
    return side, front, top


def radio_textures():
    """The radio mast: a riveted base with its hatch, a lattice section, the aerial and its lamp."""
    side = Image.new('RGBA', (16, 16)); px = side.load()
    bevel(px, 1, 1, 15, 15, STEEL[2], STEEL[3], STEEL[4], STEEL[5])
    for x, y in ((2, 2), (13, 2), (2, 13), (13, 13)):
        px[x, y] = rgba(STEEL[0])
    rect(px, 4, 4, 12, 10, STEEL[4])
    for y in (5, 7, 9):
        rect(px, 5, y, 11, y + 1, STEEL[5])
    rect(px, 4, 11, 12, 13, '#d8b02a')
    for x in range(4, 12, 2):
        px[x, 12] = rgba('#222321')
    top = Image.new('RGBA', (16, 16)); q = top.load()
    bevel(q, 1, 1, 15, 15, STEEL[1], STEEL[2], STEEL[3], STEEL[5])
    rect(q, 3, 3, 13, 13, STEEL[4]); rect(q, 5, 5, 11, 11, STEEL[3]); rect(q, 7, 7, 9, 9, STEEL[5])
    lattice = Image.new('RGBA', (16, 16)); l = lattice.load()
    red, white = '#b8261e', '#e4e4e0'
    for y in range(16):
        c = red if (y // 4) % 2 == 0 else white
        l[0, y] = l[1, y] = l[14, y] = l[15, y] = rgba(c)
    for x in range(16):
        l[x, 0] = l[x, 15] = rgba(STEEL[3])
    for i in range(2, 14):
        l[i, i] = l[15 - i, i] = rgba(STEEL[2])
    mast = Image.new('RGBA', (16, 16)); m = mast.load()
    for i in range(16):
        c = red if (i // 4) % 2 == 0 else white
        for j in range(16):
            m[j, i] = rgba(c)
    lamp = Image.new('RGBA', (16, 16)); n = lamp.load()
    rect(n, 0, 0, 16, 16, '#ff3020'); rect(n, 4, 4, 12, 12, '#ff8a70')
    return side, top, lattice, mast, lamp


def port(px):
    """Opens the middle of a face for a shaft: 6 by 6, clear, so the shaft turns in a recess the
    model draws behind it instead of flickering against a flat face."""
    for y in range(5, 11):
        for x in range(5, 11):
            px[x, y] = (0, 0, 0, 0)


def shaft_port_textures():
    """The inside of a shaft opening, darker towards the back, and the Radio Base's shaft face."""
    inner = Image.new('RGBA', (16, 16)); px = inner.load()
    for y in range(16):
        for x in range(16):
            px[x, y] = rgba(STEEL[4] if y < 2 else STEEL[5])
    for x in range(0, 16, 4):
        px[x, 0] = rgba(STEEL[3])
    radio = Image.new('RGBA', (16, 16)); q = radio.load()
    bevel(q, 1, 1, 15, 15, STEEL[2], STEEL[3], STEEL[4], STEEL[5])
    for x, y in ((2, 2), (13, 2), (2, 13), (13, 13)):
        q[x, y] = rgba(STEEL[0])
    rect(q, 3, 3, 13, 13, STEEL[5]); rect(q, 4, 4, 12, 12, STEEL[3])
    port(q)
    return {'shaft_port_inner': inner, 'radio_base_port': radio}


def radio_detector_texture():
    """A handheld field-strength meter: brass case, a green screen with bars, a whip antenna."""
    img = Image.new('RGBA', (16, 16)); px = img.load()
    for y in range(0, 7):
        px[11, y] = rgba('#c8ccd0')
    px[11, 0] = rgba('#ff3a2a')
    rect(px, 4, 6, 13, 16, '#6a4a1c')
    rect(px, 5, 6, 13, 15, '#d6a849'); rect(px, 5, 6, 12, 7, '#f0c96a')
    rect(px, 6, 8, 12, 11, '#10301a')
    for i, h in enumerate((1, 2, 3)):
        rect(px, 7 + i * 2, 11 - h, 8 + i * 2, 11, '#5cff7a')
    px[7, 13] = rgba('#c8231e'); px[10, 13] = rgba('#3a3c39'); px[11, 13] = rgba('#3a3c39')
    return img


def annunciator_texture():
    """The annunciator's item icon: a dark frame of red, amber and white windows, four by four."""
    img = Image.new('RGBA', (16, 16)); px = img.load()
    rect(px, 0, 0, 16, 16, '#3a3d40'); rect(px, 1, 1, 15, 15, '#16181a')
    rows = [['#e8453a', '#6a1f1a', '#e8453a', '#6a1f1a'], ['#f2a52c', '#6e4a14', '#6e4a14', '#f2a52c'],
            ['#6e4a14', '#6e4a14', '#6b6a64', '#edebdf'], ['#6b6a64', '#6b6a64', '#6b6a64', '#6b6a64']]
    for r, row in enumerate(rows):
        for c, col in enumerate(row):
            rect(px, 2 + c * 3, 2 + r * 3, 4 + c * 3, 4 + r * 3, col)
    return img


def custom_annunciator_texture():
    """The Custom Annunciator's item icon: wide windows, two by four, green, amber and blue in a brass edge."""
    img = Image.new('RGBA', (16, 16)); px = img.load()
    rect(px, 0, 0, 16, 16, '#b08a3c'); rect(px, 0, 15, 16, 16, '#7d5f26'); rect(px, 15, 0, 16, 16, '#7d5f26'); rect(px, 1, 1, 15, 15, '#16181a')
    rows = [['#62c95a', '#2c5a29'], ['#6e4a14', '#f2a52c'], ['#69aef0', '#2f4e6c'], ['#2c3033', '#2c3033']]
    for r, row in enumerate(rows):
        for c, col in enumerate(row):
            rect(px, 2 + c * 7, 2 + r * 3, 7 + c * 7, 4 + r * 3, col)
    return img


def annunciator_controls_texture():
    """The controls' item icon: three push buttons, grey, blue and black, a lamp over each."""
    img = Image.new('RGBA', (16, 16)); px = img.load()
    rect(px, 0, 4, 16, 13, '#3a3d40')
    for x in (0, 5, 10, 15):
        rect(px, x, 4, x + 1, 13, '#c4c8cc')
    for i, (lamp, cap) in enumerate((('#ff7a50', '#b8bcb2'), ('#6e4a14', '#2f6fb0'), ('#5a5954', '#2a2a2a'))):
        x = 1 + i * 5
        px[x + 1, 5] = px[x + 2, 5] = rgba(lamp)
        rect(px, x, 8, x + 4, 12, cap)
    return img


def rod_select_textures():
    """Item icons of the Rod Select Panel (grey keys, one red and one lit, under their lamps, in a brass
    edge), the same before its keys are in, and the Rod Motion Controls (two knobs and a button)."""
    out = {}
    for name, keyed in (('rod_select_panel', True), ('incomplete_rod_select_panel', False)):
        img = Image.new('RGBA', (16, 16)); px = img.load()
        bevel(px, 1, 1, 15, 15, '#f6d57a', '#50565a', '#b98235', '#4a2f14')
        for r in range(3):
            for c in range(3):
                x, y = 2 + c * 4, 2 + r * 4
                if not keyed:
                    rect(px, x, y, x + 3, y + 3, '#1d2023')
                    continue
                lamp, cap, low = {(1, 1): ('#f2a52c', '#ffc647', '#c8902c'), (0, 2): ('#ff3a2a', '#c8402f', '#8e2a1f')}.get(
                    (r, c), ('#5cff4a', '#d0d1c6', '#9a9b91'))
                rect(px, x, y, x + 3, y + 1, lamp); rect(px, x, y + 1, x + 3, y + 2, cap); rect(px, x, y + 2, x + 3, y + 3, low)
        out[name] = img
    img = Image.new('RGBA', (16, 16)); px = img.load()
    bevel(px, 1, 1, 15, 15, '#f6d57a', '#50565a', '#b98235', '#4a2f14')
    for y in (2, 9):
        rect(px, 3, y, 6, y + 5, '#c8a040'); rect(px, 2, y + 1, 7, y + 4, '#c8a040')
        rect(px, 3, y + 1, 6, y + 4, '#151515'); px[4, y + 1] = rgba('#e8e4d6')
        rect(px, 9, y + 1, 14, y + 2, '#151515'); px[13, y + 1] = rgba('#4ae0e8' if y == 2 else '#1c3638')
    rect(px, 8, 6, 14, 10, '#151515'); rect(px, 9, 7, 13, 8, '#d0d1c6'); rect(px, 9, 8, 13, 9, '#9a9b91')
    out['rod_motion_controls'] = img
    return out


def trip_breaker_texture():
    """The trip breaker's item icon: a grey-green steel cabinet, its name plate, a green and a red
    lamp, and the black handle with its red grip, thrown up."""
    img = Image.new('RGBA', (16, 16)); px = img.load()
    bevel(px, 2, 1, 14, 15, '#76806f', '#5c665a', '#454d43', '#262b25')
    for x, y in ((3, 2), (12, 2), (3, 13), (12, 13)):
        px[x, y] = rgba('#8a6a4a')
    rect(px, 5, 2, 11, 3, '#e8e2cc')
    rect(px, 3, 4, 5, 6, '#5cff4a'); rect(px, 11, 4, 13, 6, '#5a1e16')
    rect(px, 6, 9, 10, 12, '#2a2c2a')
    rect(px, 7, 7, 9, 10, '#161616')
    rect(px, 6, 5, 10, 7, '#b01e1a'); rect(px, 6, 5, 10, 6, '#e05040')
    rect(px, 7, 13, 9, 14, '#e0b020')
    return img


def control_items():
    """Item icons of the four panel controls, each on its dark plate as it sits on the panel."""
    out = {}
    def plate():
        img = Image.new('RGBA', (16, 16)); px = img.load()
        bevel(px, 2, 2, 14, 14, '#55595e', '#3e4246', '#2c2f32', '#1c1e20')
        return img, px
    # Speed lever: notches on an arc and a black T-handle pointing up-right
    img, px = plate()
    for x, y in ((4, 9), (5, 6), (8, 4), (11, 6), (12, 9)):
        px[x, y] = rgba('#e8e4d6')
    px[11, 6] = rgba('#ffd060')
    rect(px, 7, 9, 10, 12, '#2e3034')
    for t in range(5):
        px[8 + (t + 1) // 2, 10 - t] = rgba('#1a1a1a')
    rect(px, 9, 4, 13, 6, '#1a1a1a'); px[9, 4] = rgba('#3a3a3a')
    out['speed_lever'] = img
    # Switch lever: green and red lamp over a toggle with a red tip
    img, px = plate()
    rect(px, 4, 4, 6, 6, '#5cff4a'); rect(px, 10, 4, 12, 6, '#5a1e16')
    rect(px, 5, 8, 11, 13, '#9da3aa'); rect(px, 6, 9, 10, 12, '#5a6068')
    rect(px, 7, 7, 9, 11, '#1a1a1a'); rect(px, 7, 6, 9, 8, '#b01e1a'); px[7, 6] = rgba('#e05040')
    out['switch_lever'] = img
    # Control knob: brass ring, black pointer knob turned a little
    img, px = plate()
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - 7.5, y - 8.0)
            if 3.6 <= d <= 4.8: px[x, y] = rgba(BRASS[2] if (x + y) % 3 else BRASS[3])
            if d < 3.0: px[x, y] = rgba('#151515')
    rect(px, 7, 3, 9, 8, '#151515'); px[7, 4] = px[7, 5] = rgba('#e8e4d6')
    px[4, 3] = px[11, 3] = rgba('#e8e4d6')
    out['control_knob'] = img
    # Push button: grey cap in a black guard
    img, px = plate()
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - 7.5, y - 7.5)
            if d <= 4.8: px[x, y] = rgba('#1c1c1c')
            if d <= 3.6: px[x, y] = rgba('#9ea39a')
            if d <= 3.6 and x + y < 13: px[x, y] = rgba('#c3c8bf')
    out['push_button'] = img
    return out


COPPER = ['#ffb88a', '#e08a5c', '#c06a44', '#964c34', '#6a3226', '#3c1c18']


def level_transmitter_textures():
    """The Level Transmitter: a copper case with a sight glass part full, and terminal screws."""
    side = Image.new('RGBA', (16, 16)); px = side.load()
    rect(px, 0, 0, 16, 16, COPPER[2])
    bevel(px, 5, 4, 11, 12, COPPER[1], COPPER[2], COPPER[3], COPPER[4])
    rect(px, 4, 3, 12, 4, COPPER[1]); rect(px, 4, 3, 5, 13, COPPER[1])
    rect(px, 4, 12, 12, 13, COPPER[3]); rect(px, 11, 3, 12, 13, COPPER[3])
    for x, y in ((4, 3), (11, 3), (4, 12), (11, 12)):
        px[x, y] = rgba(BRASS[1])
    rect(px, 0, 3, 3, 13, COPPER[2]); rect(px, 0, 3, 1, 13, COPPER[1]); rect(px, 2, 3, 3, 13, COPPER[4])
    rect(px, 0, 3, 3, 4, COPPER[1]); rect(px, 0, 11, 3, 13, COPPER[3]); rect(px, 1, 6, 2, 9, COPPER[4])
    rect(px, 4, 0, 12, 1, COPPER[1]); rect(px, 4, 1, 12, 2, COPPER[2]); rect(px, 4, 2, 12, 3, COPPER[3])
    front = side.copy(); q = front.load()
    rect(q, 5, 4, 11, 12, COPPER[2]); rect(q, 5, 4, 11, 5, COPPER[0]); rect(q, 5, 4, 6, 12, COPPER[1])
    rect(q, 5, 11, 11, 12, COPPER[3]); rect(q, 10, 4, 11, 12, COPPER[3])
    rect(q, 6, 5, 8, 11, '#10202c'); rect(q, 6, 7, 8, 11, '#3f76e4'); rect(q, 6, 7, 8, 8, '#8ab4ff')
    for y in (5, 7, 9):
        q[8, y] = rgba(CREAM)
    q[9, 10] = rgba('#8af26a'); q[9, 5] = rgba(BRASS[1]); q[9, 7] = rgba(BRASS[1])
    return side, front


def panel_relay_textures():
    """The Panel Relay: a steel box with a red contact window and terminal screws."""
    side = Image.new('RGBA', (16, 16)); px = side.load()
    bevel(px, 1, 1, 15, 15, STEEL[1], STEEL[2], STEEL[3], STEEL[5])
    rect(px, 4, 4, 12, 9, '#2a1210'); rect(px, 5, 5, 11, 8, '#5a1e16')
    for x in (4, 7, 10):
        rect(px, x, 11, x + 2, 13, BRASS[3]); px[x, 11] = rgba(BRASS[1])
    on = side.copy(); po = on.load()
    rect(po, 5, 5, 11, 8, '#ff3a2a'); rect(po, 5, 5, 11, 6, '#ff8a70')
    top = Image.new('RGBA', (16, 16)); pt = top.load()
    bevel(pt, 1, 1, 15, 15, STEEL[1], STEEL[2], STEEL[3], STEEL[5])
    rect(pt, 5, 5, 11, 11, STEEL[4]); rect(pt, 6, 6, 10, 10, '#d8402a')
    return side, on, top


BLUED_D = ['#1f2833', '#2b3847', '#3a4b5e', '#4d6177', '#647b93', '#8199b2', '#a6bbd0']


def valve_textures():
    """The Industrial Valve: a blued body with a cast rib and a hazard-yellow band, a steel bonnet,
    a bright stem and a red handwheel with four spokes (transparent between them)."""
    body = Image.new('RGBA', (16, 16)); px = body.load()
    bevel(px, 1, 1, 15, 15, BLUED_D[5], BLUED_D[3], BLUED_D[1], BLUED_D[0])
    rect(px, 2, 7, 14, 9, BLUED_D[4]); rect(px, 2, 9, 14, 10, BLUED_D[2])
    for x in range(2, 14):
        px[x, 2] = rgba('#e6b42a' if (x // 2) % 2 else '#1d1f22')
    for x, y in ((2, 4), (13, 4), (2, 12), (13, 12)):
        px[x, y] = rgba(BLUED_D[6]); px[x, y + 1] = rgba(BLUED_D[0])
    # A few rust streaks: it has been out in the steam a while
    for x, y0, n in ((4, 10, 4), (9, 11, 3), (12, 10, 3)):
        for k in range(n):
            px[x, y0 + k] = rgba('#7a4a28' if k % 2 else '#5a3420')
    bonnet = Image.new('RGBA', (16, 16)); px = bonnet.load()
    bevel(px, 1, 1, 15, 15, STEEL[0], STEEL[2], STEEL[4], STEEL[5])
    for x, y in ((3, 3), (12, 3), (3, 12), (12, 12)):
        px[x, y] = rgba(STEEL[0]); px[x + 1, y + 1] = rgba(STEEL[4])
    stem = Image.new('RGBA', (16, 16)); px = stem.load()
    rect(px, 0, 0, 16, 16, STEEL[1])
    for y in range(0, 16, 2):
        rect(px, 0, y, 16, y + 1, STEEL[0])
    wheel = Image.new('RGBA', (16, 16)); px = wheel.load()
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - 7.5, y - 7.5)
            if 5.6 <= d <= 7.6: px[x, y] = rgba('#c02a20' if (x + y) % 5 else '#8a1a14')
            if d <= 1.8: px[x, y] = rgba(STEEL[2])
    for i in range(16):
        for (x, y) in ((7, i), (8, i), (i, 7), (i, 8)):
            d = math.hypot(x - 7.5, y - 7.5)
            if 1.8 < d < 5.8: px[x, y] = rgba('#a0221a')
    return body, bonnet, stem, wheel


def small_valve_textures():
    """The Check Valve's blued body, an arrow cast on it the way the fluid goes; the Relief Valve's
    brass body and its coiled spring."""
    check = Image.new('RGBA', (16, 16)); px = check.load()
    bevel(px, 1, 1, 15, 15, BLUED_D[5], BLUED_D[3], BLUED_D[1], BLUED_D[0])
    for x, y in ((2, 2), (13, 2), (2, 13), (13, 13)):
        px[x, y] = rgba(BLUED_D[6])
    for k in range(5):
        rect(px, 7 - k, 3 + k, 9 + k, 4 + k, '#e8e4d6')
    rect(px, 6, 8, 10, 13, '#e8e4d6'); rect(px, 6, 12, 10, 13, '#a8a496')
    relief = Image.new('RGBA', (16, 16)); px = relief.load()
    bevel(px, 1, 1, 15, 15, BRASS[0], BRASS[2], BRASS[4], BRASS[5])
    rect(px, 5, 5, 11, 11, BRASS[2]); rect(px, 5, 5, 11, 6, BRASS[1]); rect(px, 5, 10, 11, 11, BRASS[4])
    rect(px, 2, 7, 14, 8, RED)
    spring = Image.new('RGBA', (16, 16)); px = spring.load()
    for y in range(16):
        for x in range(16):
            px[x, y] = rgba([STEEL[0], STEEL[2], STEEL[4]][(x + y) % 3])
    return check, relief, spring


def nitrogen_generator_textures():
    """The compressor's blued casing, a tower with the black shoulder of a nitrogen bottle over pale
    paint, its domed top, and the grille its air goes in by."""
    pale = ['#e0e1d8', '#c3c5ba', '#a9aca2', '#7f8279']
    side = Image.new('RGBA', (16, 16)); px = side.load()
    bevel(px, 1, 1, 15, 15, BLUED_D[5], BLUED_D[3], BLUED_D[1], BLUED_D[1])
    for x, y in ((3, 5), (12, 5), (3, 11), (12, 11)):
        px[x, y] = rgba(BLUED_D[6])
    rect(px, 5, 6, 11, 10, BLUED_D[2]); rect(px, 5, 6, 11, 7, BLUED_D[1])
    tower = Image.new('RGBA', (16, 16)); px = tower.load()
    for x in range(16):
        c = pale[0] if x in (4, 5, 6) else pale[3] if x < 1 or x > 13 else pale[2] if x < 2 or x > 10 else pale[1]
        rect(px, x, 0, x + 1, 16, c)
        rect(px, x, 1, x + 1, 5, '#4a4d50' if x in (4, 5, 6) else '#17191b' if x > 10 or x < 2 else '#26292c')
    rect(px, 0, 0, 16, 1, STEEL[2]); rect(px, 0, 15, 16, 16, STEEL[3]); rect(px, 0, 5, 16, 6, pale[3])
    for x, y in ((4, 8), (4, 9), (4, 10), (4, 11), (5, 9), (6, 10), (7, 8), (7, 9), (7, 10), (7, 11), (9, 10), (10, 10), (10, 11), (9, 12), (10, 12)):
        px[x, y] = rgba('#26292c')
    cap = Image.new('RGBA', (16, 16)); px = cap.load()
    bevel(px, 1, 1, 15, 15, '#4a4d50', '#26292c', '#17191b', '#17191b')
    rect(px, 5, 5, 11, 11, BRASS[3]); rect(px, 5, 5, 11, 7, BRASS[1]); rect(px, 5, 10, 11, 11, BRASS[4])
    grille = Image.new('RGBA', (16, 16)); px = grille.load()
    bevel(px, 1, 1, 15, 15, STEEL[1], STEEL[2], STEEL[3], STEEL[3])
    for y in range(3, 13, 2):
        rect(px, 2, y, 14, y + 1, '#121314'); rect(px, 2, y + 1, 14, y + 2, STEEL[2])
    return side, tower, cap, grille


def vent_textures():
    """The Steam Vent: a squat bolted base plate and a short riveted stack, sooty inside."""
    side = Image.new('RGBA', (16, 16)); px = side.load()
    bevel(px, 1, 1, 15, 15, STEEL[1], STEEL[2], STEEL[3], STEEL[5])
    rect(px, 1, 3, 15, 4, '#e6b42a'); rect(px, 1, 4, 15, 5, '#1d1f22')
    for x in range(2, 15, 3):
        px[x, 7] = rgba(STEEL[0]); px[x, 13] = rgba(STEEL[0])
    for x, y0, n in ((3, 8, 5), (7, 9, 4), (11, 8, 6)):
        for k in range(n):
            px[x, y0 + k] = rgba('#6a4026' if k % 2 else '#4a2c1a')
    top = Image.new('RGBA', (16, 16)); px = top.load()
    bevel(px, 1, 1, 15, 15, STEEL[1], STEEL[2], STEEL[3], STEEL[5])
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - 7.5, y - 7.5)
            if d <= 5.5: px[x, y] = rgba('#121314')
            if 5.5 < d <= 6.4: px[x, y] = rgba(STEEL[4])
    for x in range(3, 13, 3):
        rect(px, x, 3, x + 1, 13, '#26282a')
    base = Image.new('RGBA', (16, 16)); px = base.load()
    rect(px, 0, 0, 16, 16, BLUED_D[2])
    rect(px, 0, 0, 16, 1, BLUED_D[4]); rect(px, 0, 15, 16, 16, BLUED_D[0])
    for x, y in ((2, 2), (13, 2), (2, 13), (13, 13), (7, 2), (7, 13), (2, 7), (13, 7)):
        px[x, y] = rgba(STEEL[5]); px[x + 1, y + 1] = rgba(STEEL[0])
    return side, top, base


def source_range_texture():
    """The Source Range Monitor's icon: an olive cabinet, two cream edgewise meters with red
    needles, a green lamp and a speaker grille."""
    img = Image.new('RGBA', (16, 16)); px = img.load()
    bevel(px, 1, 1, 15, 15, '#6c7664', '#4e5648', '#3a4036', '#20241e')
    rect(px, 4, 2, 12, 3, '#e8e2cc')
    for y0 in (4, 8):
        rect(px, 2, y0, 14, y0 + 3, '#1c1c1c'); rect(px, 3, y0 + 1, 13, y0 + 2, '#e6e1cf')
    px[9, 5] = px[9, 6] = rgba('#b01e1a'); px[6, 9] = px[6, 10] = rgba('#b01e1a')
    rect(px, 3, 12, 5, 14, '#5cff4a')
    for y in (12, 13):
        rect(px, 7, y, 14, y + 1, '#0e0f0d' if y % 2 == 0 else '#2a2e28')
    return img


# Motor enamel, the grey-green of big electric machines, dark to light
MOTOR = ['#1d2420', '#2b3530', '#3b4a42', '#4f6157', '#667a6e', '#83988b', '#a9bbae']


def pump_textures():
    """The big pumps. The Pump Casing is cast iron in the plant's blue, with a heavy split flange
    across it and bolts along it; nozzles are a flanged bore with a coloured band (blue suction,
    orange discharge); the motor is grey-green enamel with cooling fins running along its axis and
    a bolted end plate; the drive is the motor's end with the coupling hub; the Reactor Internal
    Pump is a vessel wall plate with the pump's flange and bolt ring."""
    out = {}
    casing = Image.new('RGBA', (16, 16)); px = casing.load()
    bevel(px, 1, 1, 15, 15, BLUED_D[4], BLUED_D[2], BLUED_D[1], BLUED_D[0])
    # Cast texture: a few darker pits
    for x, y in ((3, 4), (10, 3), (6, 11), (12, 12), (4, 13), (9, 6)):
        px[x, y] = rgba(BLUED_D[1])
    # The split flange
    rect(px, 1, 7, 15, 9, BLUED_D[3]); rect(px, 1, 9, 15, 10, BLUED_D[0])
    for x in range(2, 15, 3):
        px[x, 7] = rgba(STEEL[1]); px[x, 8] = rgba(STEEL[4])
    out['pump_casing'] = casing

    for mode, band in (('suction', '#3d7bd6'), ('discharge', '#e07a1f')):
        img = casing.copy(); px = img.load()
        for y in range(16):
            for x in range(16):
                d = math.hypot(x - 7.5, y - 7.5)
                if d <= 7.0: px[x, y] = rgba(STEEL[3] if d > 6.0 else STEEL[2])
                if d <= 5.0: px[x, y] = rgba(band)
                if d <= 4.0: px[x, y] = rgba(STEEL[4])
                if d <= 3.2: px[x, y] = rgba('#121416')
        for a in range(8):
            ang = a * math.pi / 4 + math.pi / 8
            x, y = int(round(7.5 + 6.3 * math.cos(ang))), int(round(7.5 + 6.3 * math.sin(ang)))
            px[x, y] = rgba(STEEL[0])
        out['pump_nozzle_' + mode] = img

    side = Image.new('RGBA', (16, 16)); px = side.load()
    rect(px, 0, 0, 16, 16, MOTOR[2])
    for x in range(16):
        c = MOTOR[4] if x % 3 == 0 else MOTOR[3] if x % 3 == 1 else MOTOR[1]
        rect(px, x, 1, x + 1, 15, c)
    rect(px, 0, 0, 16, 1, MOTOR[5]); rect(px, 0, 15, 16, 16, MOTOR[0])
    out['pump_motor_casing_side'] = side

    end = Image.new('RGBA', (16, 16)); px = end.load()
    bevel(px, 1, 1, 15, 15, MOTOR[5], MOTOR[3], MOTOR[2], MOTOR[0])
    for x, y in ((2, 2), (13, 2), (2, 13), (13, 13), (7, 2), (2, 7), (13, 7), (7, 13)):
        px[x, y] = rgba(MOTOR[6]); px[x + 1, y + 1] = rgba(MOTOR[1])
    out['pump_motor_casing_end'] = end

    drive = end.copy(); px = drive.load()
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - 7.5, y - 7.5)
            if d <= 5.6: px[x, y] = rgba(STEEL[3] if d > 4.6 else STEEL[2])
            if d <= 2.2: px[x, y] = rgba(STEEL[4])
    for a in range(6):
        ang = a * math.pi / 3
        x, y = int(round(7.5 + 3.6 * math.cos(ang))), int(round(7.5 + 3.6 * math.sin(ang)))
        px[x, y] = rgba(STEEL[0])
    port(px)
    out['pump_motor_drive_front'] = drive

    plate = side.copy(); px = plate.load()
    # The maker's plate: brass, riveted
    bevel(px, 4, 5, 12, 10, BRASS[1], BRASS[2], BRASS[4], BRASS[5])
    for y in (6, 8):
        rect(px, 5, y, 11, y + 1, BRASS[4])
    out['pump_motor_drive_side'] = plate

    rip = Image.new('RGBA', (16, 16)); px = rip.load()
    bevel(px, 1, 1, 15, 15, '#8a939d', '#4c535c', '#363c44', '#202529')
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - 7.5, y - 7.5)
            if 4.2 < d <= 6.2: px[x, y] = rgba('#5c6570' if d > 5.2 else '#6f7a86')
            if d <= 4.2: px[x, y] = rgba('#2a2f36')
            if d <= 2.0: px[x, y] = rgba('#3a4048')
    for a in range(8):
        ang = a * math.pi / 4
        x, y = int(round(7.5 + 5.2 * math.cos(ang))), int(round(7.5 + 5.2 * math.sin(ang)))
        px[x, y] = rgba('#d3d9df')
    out['reactor_internal_pump'] = rip
    return out


def pipe_paint_textures():
    """The painted coat of an Industrial Pipe: its own shading in light grey, for the dye's tint to
    colour; the Pipe Joiner's collar, bare steel with a bolted brass transition band; and the Paint
    Roller, a nap roller on a bent steel frame with a wooden handle."""
    out = {}
    base = Image.open(BLOCK_OUT + 'industrial_pipe.png').convert('RGBA')
    coat = Image.new('RGBA', base.size); src, px = base.load(), coat.load()
    lums = [0.299 * r + 0.587 * g + 0.114 * b for y in range(16) for x in range(16) for r, g, b, a in [src[x, y]]]
    lo, hi = min(lums), max(lums)
    for y in range(16):
        for x in range(16):
            r, g, b, a = src[x, y]
            t = ((0.299 * r + 0.587 * g + 0.114 * b) - lo) / max(1, hi - lo)
            v = int(round(255 * (0.6 + 0.4 * t)))
            px[x, y] = (v, v, v, a)
    out['block/industrial_pipe_painted'] = coat

    joiner = base.copy(); px = joiner.load()
    # A brass band round the middle, bolted, between two steel ribs
    for x in range(16):
        for y in range(16):
            if x in (4, 11): px[x, y] = rgba(STEEL[3] if y % 3 else STEEL[1])
            elif 5 <= x <= 10: px[x, y] = rgba(BRASS[1] if y < 3 else BRASS[2] if y < 12 else BRASS[3])
    for y in (2, 7, 12):
        px[7, y] = rgba(BRASS[5]); px[8, y] = rgba(BRASS[0])
    out['block/industrial_pipe_joiner'] = joiner

    roller = Image.new('RGBA', (16, 16), (0, 0, 0, 0)); px = roller.load()
    nap = ['#f4f1ea', '#dcd8cf', '#b9b4aa', '#8d887f']
    # The roller, across the top
    for x in range(3, 14):
        for y in range(1, 6):
            px[x, y] = rgba(nap[0 if y == 1 else 1 if y < 4 else 2 if y == 4 else 3])
    for y in range(1, 6):
        px[2, y] = rgba(STEEL[3]); px[14, y] = rgba(STEEL[3])
    # The frame: out of the right end, down and in to the handle
    px[15, 3] = rgba(STEEL[1])
    for y in range(4, 8): px[15, y] = rgba(STEEL[2])
    for i, (x, y) in enumerate(((14, 8), (13, 8), (12, 9), (11, 9), (10, 10))):
        px[x, y] = rgba(STEEL[1] if i % 2 else STEEL[2])
    # The handle, wood with a ferrule
    px[9, 10] = rgba(STEEL[2]); px[9, 11] = rgba(STEEL[3])
    for i, (x, y) in enumerate(((8, 11), (7, 12), (6, 12), (5, 13), (4, 14), (3, 14), (2, 15))):
        px[x, y] = rgba('#9a6a3c' if i % 2 else '#7a4f2a')
        if y + 1 < 16: px[x, y + 1] = rgba('#4f3219')
    out['item/paint_roller'] = roller
    return out


if __name__ == '__main__':
    for frame in range(13):
        geiger_front(frame).save(OUT + 'geiger_front_%d.png' % frame)
    geiger_side().save(OUT + 'geiger_side.png')
    dosimeter().save(OUT + 'dosimeter.png')
    gauge_item(False).save(OUT + 'reactor_gauge.png')
    base, lens, lens_on = alarm_textures()
    base.save(BLOCK_OUT + 'alarm_base.png')
    lens.save(BLOCK_OUT + 'alarm_lens.png')
    lens_on.save(BLOCK_OUT + 'alarm_lens_on.png')
    line, grip = drive_line_textures()
    line.save(BLOCK_OUT + 'rod_drive_line.png')
    grip.save(BLOCK_OUT + 'rod_gripper.png')
    box, loc = black_box_textures()
    box.save(BLOCK_OUT + 'black_box.png')
    loc.save(OUT + 'black_box_locator.png')
    gauge_item(True).save(OUT + 'rod_gauge.png')
    screen, frame_side = heat_display_textures()
    screen.save(BLOCK_OUT + 'core_heat_display.png')
    frame_side.save(BLOCK_OUT + 'core_heat_display_side.png')

    anchor_side, anchor_end, anchor_port = plant_anchor_textures()
    anchor_side.save(BLOCK_OUT + 'plant_anchor_side.png')
    anchor_end.save(BLOCK_OUT + 'plant_anchor_end.png')
    anchor_port.save(BLOCK_OUT + 'plant_anchor_port.png')

    hub, coil = signal_textures()
    hub.save(BLOCK_OUT + 'cable_hub.png')
    coil.save(OUT + 'signal_cable.png')

    data_port_texture().save(BLOCK_OUT + 'reactor_data_port.png')

    body, door, screen, button, panel, modes = control_room_textures()
    modes.save(OUT + 'mode_panel.png')
    body.save(BLOCK_OUT + 'terminal_body.png')
    door.save(BLOCK_OUT + 'terminal_door.png')
    screen.save(BLOCK_OUT + 'terminal_screen.png')
    button.save(OUT + 'scram_button.png')
    panel.save(OUT + 'switch_panel.png')

    side, front, top = plotter_textures()
    side.save(BLOCK_OUT + 'plotter_side.png')
    front.save(BLOCK_OUT + 'plotter_front.png')
    top.save(BLOCK_OUT + 'plotter_top.png')

    for name, img in zip(['radio_base_side', 'radio_base_top', 'radio_mast', 'radio_antenna', 'radio_lamp'], radio_textures()):
        img.save(BLOCK_OUT + name + '.png')

    radio_detector_texture().save(OUT + 'radio_detector.png')

    annunciator_texture().save(OUT + 'annunciator_panel.png')

    custom_annunciator_texture().save(OUT + 'custom_annunciator.png')
    annunciator_controls_texture().save(OUT + 'annunciator_controls.png')

    for name, img in rod_select_textures().items():
        img.save(OUT + name + '.png')

    trip_breaker_texture().save(OUT + 'trip_breaker.png')

    for name, img in control_items().items():
        img.save(OUT + name + '.png')
    relay_side, relay_on, relay_top = panel_relay_textures()
    relay_side.save(BLOCK_OUT + 'panel_relay.png')
    relay_on.save(BLOCK_OUT + 'panel_relay_on.png')
    relay_top.save(BLOCK_OUT + 'panel_relay_top.png')
    for name, img in zip(('valve_body', 'valve_bonnet', 'valve_stem', 'valve_wheel'), valve_textures()):
        img.save(BLOCK_OUT + name + '.png')
    for name, img in zip(('steam_vent_side', 'steam_vent_top', 'steam_vent_base'), vent_textures()):
        img.save(BLOCK_OUT + name + '.png')
    source_range_texture().save(OUT + 'source_range_monitor.png')
    for name, img in pump_textures().items():
        img.save(BLOCK_OUT + name + '.png')
    for name, img in shaft_port_textures().items():
        img.save(BLOCK_OUT + name + '.png')
    for name, img in pipe_paint_textures().items():
        img.save(BLOCK_OUT + '../' + name + '.png')
    machine_gauge_item().save(OUT + 'machine_gauge.png')
    keypad_item().save(OUT + 'setpoint_keypad.png')
    for name, img in zip(['level_transmitter_side', 'level_transmitter_front'], level_transmitter_textures()):
        img.save(BLOCK_OUT + name + '.png')
    for name, img in zip(['check_valve', 'relief_valve', 'relief_valve_spring'], small_valve_textures()):
        img.save(BLOCK_OUT + name + '.png')
    for name, img in zip(['side', 'tower', 'cap', 'grille'], nitrogen_generator_textures()):
        img.save(BLOCK_OUT + 'nitrogen_generator_' + name + '.png')
