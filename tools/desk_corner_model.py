#!/usr/bin/env python3
"""
Writes the corner Control Desk's models, one for each side the second row can lie on. Two desks
meet in the block: the slope of the first row and that of the second, each up to the slant where
they are of a height, the two backs and the ends of each row. Seen from the front of the first row,
as tools/desk_model.py does; the side view is the one in ControlDesk.java.

    python3 tools/desk_corner_model.py
"""
import os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, 'src/main/resources/assets/criticality/models/block/control_desk_corner_')

# How far behind the front, and how high
LOW, EDGE, TOP, BACK = 6.9, 0.644, 14.9, 14.5
SLOPE = BACK - EDGE
TRIM = 2.31


def height(d):
    """The desk's height at so many pixels behind its front."""
    if d <= EDGE:
        return LOW
    return LOW + (min(d, BACK) - EDGE) / SLOPE * (TOP - LOW)


def write(name, left):
    v, vt, faces = [], [], []

    def flip(p):
        return (16 - p[0], p[1], p[2]) if left else p

    def quad(texture, outward, corners, uv):
        corners = [flip(p) for p in corners]
        if left:
            outward = (-outward[0], outward[1], outward[2])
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

    # Laid out with the second row to the right of the first, as read from the front: the first
    # row's front is at z 0, the second's at x 16; the other side is the mirror image. Each slope
    # wears the board's picture as its own row reads it: across from left to right, down from the back.
    # For the mirror image the first row reads from x 16 to 0 still, which flipping takes care of.
    def first_uv(x, z):
        return (16 - x if not left else x, (BACK - z) / SLOPE * 16)

    def second_uv(x, z):
        # Its front is at x 16, its left end toward z 16
        return (16 - z, (BACK - (16 - x)) / SLOPE * 16)

    def mirror_uv(uv_fn):
        if not left:
            return uv_fn
        # The second row lies to the left: read with its left end toward z 0
        return lambda x, z: (z, (BACK - (16 - x)) / SLOPE * 16)

    # The first row's slope, up to the slant
    pts = [(16 - EDGE, EDGE), (16, EDGE), (16, BACK), (16 - BACK, BACK)]
    quad('top', (0, 1, -1), [(x, height(z), z) for x, z in pts], [first_uv(x, z) for x, z in pts])
    # The second row's slope
    pts = [(16 - BACK, 0), (16 - EDGE, 0), (16 - EDGE, EDGE), (16 - BACK, BACK)]
    su = mirror_uv(second_uv)
    quad('top', (1, 1, 0), [(x, height(16 - x), z) for x, z in pts], [su(x, z) for x, z in pts])
    # The ledge at the front corner, where both are low
    quad('front', (0, 1, 0), [(16 - EDGE, LOW, 0), (16, LOW, 0), (16, LOW, EDGE), (16 - EDGE, LOW, EDGE)], [(0, 9.2), (0.6, 9.2), (0.6, 9.8), (0, 9.8)])
    # The upright strips behind each slope, flush with a board over it
    quad('top', (0, 0, -1), [(16, 16, BACK), (16 - BACK, 16, BACK), (16 - BACK, TOP, BACK), (16, TOP, BACK)], [(0, 0), (BACK, 0), (BACK, 1.1), (0, 1.1)])
    quad('top', (1, 0, 0), [(16 - BACK, 16, 0), (16 - BACK, 16, BACK), (16 - BACK, TOP, BACK), (16 - BACK, TOP, 0)], [(16, 0), (16 - BACK, 0), (16 - BACK, 1.1), (16, 1.1)])
    # The tops of the backs
    quad('back', (0, 1, 0), [(0, 16, BACK), (16, 16, BACK), (16, 16, 16), (0, 16, 16)], [(0, 0), (16, 0), (16, 1.5), (0, 1.5)])
    quad('back', (0, 1, 0), [(0, 16, 0), (16 - BACK, 16, 0), (16 - BACK, 16, BACK), (0, 16, BACK)], [(0, 0), (1.5, 0), (1.5, BACK), (0, BACK)])
    # The backs and the bottom
    quad('back', (0, 0, 1), [(0, 16, 16), (16, 16, 16), (16, 0, 16), (0, 0, 16)], [(0, 0), (16, 0), (16, 16), (0, 16)])
    quad('back', (-1, 0, 0), [(0, 16, 0), (0, 16, 16), (0, 0, 16), (0, 0, 0)], [(0, 0), (16, 0), (16, 16), (0, 16)])
    quad('back', (0, -1, 0), [(0, 0, 0), (16, 0, 0), (16, 0, 16), (0, 0, 16)], [(0, 0), (16, 0), (16, 16), (0, 16)])
    # The ends of the rows, where a row stops: the first row's at x 16, the second's at z 0
    for end in ('first', 'second'):
        def at(d, y):
            return (16, y, d) if end == 'first' else (16 - d, y, 0)
        outward = (1, 0, 0) if end == 'first' else (0, 0, -1)
        for side in ([(0, LOW), (0, 0), (EDGE, 0), (EDGE, LOW)], [(EDGE, LOW - TRIM), (EDGE, 0), (BACK, 0), (BACK, TOP - TRIM)],
                     [(BACK, 16), (BACK, 0), (16, 0), (16, 16)]):
            quad('side', outward, [at(d, y) for d, y in side], [(d, 16 - y) for d, y in side])
        quad('back', outward, [at(EDGE, LOW), at(BACK, TOP), at(BACK, TOP - TRIM), at(EDGE, LOW - TRIM)], [(0, 0), (16, 0), (16, 2), (0, 2)])

    with open(OUT + name + '.obj', 'w') as f:
        f.write('# Written by tools/desk_corner_model.py\nmtllib control_desk.mtl\n' + '\n'.join(v + vt) + '\n')
        for texture in ('top', 'front', 'back', 'side'):
            f.write('o %s\nusemtl %s\n' % (texture, texture) + ''.join(line + '\n' for t, line in faces if t == texture))


def models():
    """Both models, their JSON and the desk's block states."""
    import json
    for name, left in (('right', False), ('left', True)):
        write(name, left)
        with open(OUT + name + '.json', 'w') as f:
            json.dump({"parent": "minecraft:block/block", "loader": "neoforge:obj", "model": "criticality:models/block/control_desk_corner_%s.obj" % name,
                       "flip_v": True, "automatic_culling": True,
                       "textures": {"top": "criticality:block/mimic_board", "front": "criticality:block/control_desk_front", "back": "criticality:block/control_desk_back",
                                    "side": "criticality:block/control_desk_side", "particle": "criticality:block/mimic_board"}}, f, indent=2)
    states = os.path.join(ROOT, 'src/main/resources/assets/criticality/blockstates/control_desk.json')
    turn = {'north': 0, 'east': 90, 'south': 180, 'west': 270}
    variants = {}
    for corner in ('none', 'left', 'right'):
        for facing, y in turn.items():
            model = {"model": "criticality:block/control_desk" + ('' if corner == 'none' else '_corner_' + corner)}
            if y:
                model["y"] = y
            variants['corner=%s,facing=%s' % (corner, facing)] = model
    with open(states, 'w') as f:
        json.dump({"variants": variants}, f, indent=2)


if __name__ == '__main__':
    models()
