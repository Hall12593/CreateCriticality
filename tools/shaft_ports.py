"""Writes the block models of kinetic blocks whose half shaft comes out of one face. That face is
open in the middle (6 by 6, the texture clear there) onto a recess 3 pixels deep, so the shaft
turns inside the block instead of ending flush with a flat face and flickering against it.
Run from the repository root: python3 tools/shaft_ports.py"""
import json

OUT = 'src/main/resources/assets/createnuclearindustrys/models/block/'
M = 'createnuclearindustrys:block/'
LO, HI, DEPTH = 5, 11, 3
INNER = '#port_inner'


def recess(face):
    """The back and four walls of the opening in a face (north, down or up), each a plane facing
    into the hole."""
    d = DEPTH
    wall_uv = [0, 0, 6, d]
    if face == 'north':
        return [
            plane([LO, LO, d], [HI, HI, d], 'north', [LO, LO, HI, HI]),
            plane([LO, LO, 0], [LO, HI, d], 'east', wall_uv),
            plane([HI, LO, 0], [HI, HI, d], 'west', wall_uv),
            plane([LO, LO, 0], [HI, LO, d], 'up', wall_uv),
            plane([LO, HI, 0], [HI, HI, d], 'down', wall_uv),
        ]
    y0, y1, back = (0, d, 'down') if face == 'down' else (16 - d, 16, 'up')
    by = d if face == 'down' else 16 - d
    return [
        plane([LO, by, LO], [HI, by, HI], back, [LO, LO, HI, HI]),
        plane([LO, y0, LO], [LO, y1, HI], 'east', wall_uv),
        plane([HI, y0, LO], [HI, y1, HI], 'west', wall_uv),
        plane([LO, y0, LO], [HI, y1, LO], 'south', wall_uv),
        plane([LO, y0, HI], [HI, y1, HI], 'north', wall_uv),
    ]


def plane(frm, to, face, uv):
    return {'from': frm, 'to': to, 'shade': True, 'faces': {face: {'uv': uv, 'texture': INNER}}}


def model(name, textures, faces, port):
    """faces: each face's texture key, or (key, rotation). port: the face the shaft comes out of."""
    body = {}
    for face, tex in faces.items():
        key, rot = tex if isinstance(tex, tuple) else (tex, 0)
        f = {'uv': [0, 0, 16, 16], 'texture': '#' + key, 'cullface': face}
        if rot:
            f['rotation'] = rot
        body[face] = f
    textures = dict(textures, port_inner=M + 'shaft_port_inner')
    textures.setdefault('particle', textures[faces['east'][0] if isinstance(faces['east'], tuple) else faces['east']])
    data = {
        'parent': 'minecraft:block/block',
        'render_type': 'minecraft:cutout',
        'textures': textures,
        'elements': [{'from': [0, 0, 0], 'to': [16, 16, 16], 'faces': body}] + recess(port),
    }
    with open(OUT + name + '.json', 'w') as f:
        json.dump(data, f, indent=2)
        f.write('\n')


def main():
    model('turbine_bearing', {'front': M + 'turbine_bearing_front', 'side': M + 'turbine_casing'},
          dict(north='front', south='side', east='side', west='side', up='side', down='side'), 'north')
    model('pump_motor_drive', {'front': M + 'pump_motor_drive_front', 'back': M + 'pump_motor_casing_end',
                               'side': M + 'pump_motor_casing_side', 'plate': M + 'pump_motor_drive_side'},
          dict(north='front', south='back', east=('side', 90), west=('side', 90), up='plate', down='side'), 'north')
    model('plant_anchor', {'end': M + 'plant_anchor_end', 'port': M + 'plant_anchor_port', 'side': M + 'plant_anchor_side'},
          dict(north='side', south='side', east='side', west='side', up='end', down='port'), 'down')
    model('control_rod_drive', {'top': M + 'control_rod_drive_top', 'bottom': M + 'control_rod_drive_bottom',
                                'side': M + 'control_rod_drive'},
          dict(north='side', south='side', east='side', west='side', up='top', down='bottom'), 'up')
    radio = {'port': M + 'radio_base_port', 'side': M + 'radio_base_side', 'top': M + 'radio_base_top'}
    model('radio_base', radio, dict(north='port', south='side', east='side', west='side', up='top', down='top'), 'north')
    model('radio_base_down', radio, dict(north='side', south='side', east='side', west='side', up='top', down='port'), 'down')


if __name__ == '__main__':
    main()
