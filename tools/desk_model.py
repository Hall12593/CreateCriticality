#!/usr/bin/env python3
"""
Writes the Control Desk's model: its face leans back 30 degrees, which the game's own model
format cannot do, so it is an OBJ. The side view is the one in ControlDesk.java.

    python3 tools/desk_model.py
"""
import os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, 'src/main/resources/assets/criticality/models/block/control_desk')

# How far behind the front, and how high
LOW, EDGE, TOP, BACK = 6.9, 0.644, 14.9, 14.5

v, vt, faces = [], [], []


def quad(texture, outward, corners, uv):
    """Corners as (x, y, z) in pixels, uv in pixels from the top left, in the same order."""
    a, b, c = corners[:3]
    ab, ac = [b[i] - a[i] for i in range(3)], [c[i] - a[i] for i in range(3)]
    n = [ab[1] * ac[2] - ab[2] * ac[1], ab[2] * ac[0] - ab[0] * ac[2], ab[0] * ac[1] - ab[1] * ac[0]]
    if sum(n[i] * outward[i] for i in range(3)) < 0:
        corners, uv = corners[::-1], uv[::-1]
    row = []
    for p, t in zip(corners, uv):
        v.append('v %.5f %.5f %.5f' % tuple(k / 16 for k in p))
        vt.append('vt %.5f %.5f' % (t[0] / 16, 1 - t[1] / 16))
        row.append('%d/%d' % (len(v), len(vt)))
    faces.append((texture, 'f ' + ' '.join(row)))


def across(texture, outward, a, b, v0, v1):
    """A quad the width of the desk between two points of its side view, read from the front."""
    quad(texture, outward, [(16, a[1], a[0]), (0, a[1], a[0]), (0, b[1], b[0]), (16, b[1], b[0])], [(0, v0), (16, v0), (16, v1), (0, v1)])


across('top', (0, 1, -1), (BACK, TOP), (EDGE, LOW), 0, 16)
across('front', (0, 0, -1), (0, LOW), (0, 0), 16 - LOW, 16)
across('front', (0, 1, 0), (EDGE, LOW), (0, LOW), 9.2, 9.8)
across('top', (0, 0, -1), (BACK, 16), (BACK, TOP), 0, 1.1)  # the upright strip behind the slope, flush with a board over it
across('back', (0, 1, 0), (16, 16), (BACK, 16), 0, 1)
across('back', (0, 0, 1), (16, 16), (16, 0), 0, 16)
across('back', (0, -1, 0), (0, 0), (16, 0), 0, 16)
TRIM = 2.31  # two pixels across the slope, measured straight down
for x, way in ((0, -1), (16, 1)):
    for side in ([(0, LOW), (0, 0), (EDGE, 0), (EDGE, LOW)], [(EDGE, LOW - TRIM), (EDGE, 0), (BACK, 0), (BACK, TOP - TRIM)],
                 [(BACK, 16), (BACK, 0), (16, 0), (16, 16)]):
        quad('side', (way, 0, 0), [(x, y, z) for z, y in side], [(z, 16 - y) for z, y in side])
    quad('back', (way, 0, 0), [(x, LOW, EDGE), (x, TOP, BACK), (x, TOP - TRIM, BACK), (x, LOW - TRIM, EDGE)], [(0, 0), (16, 0), (16, 2), (0, 2)])

with open(OUT + '.obj', 'w') as f:
    f.write('# Written by tools/desk_model.py\nmtllib control_desk.mtl\n' + '\n'.join(v + vt) + '\n')
    for texture in ('top', 'front', 'back', 'side'):
        f.write('o %s\nusemtl %s\n' % (texture, texture) + ''.join(line + '\n' for t, line in faces if t == texture))
with open(OUT + '.mtl', 'w') as f:
    f.write(''.join('newmtl %s\nmap_Kd #%s\n' % (t, t) for t in ('top', 'front', 'back', 'side')))
