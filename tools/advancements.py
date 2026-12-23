"""Writes the advancements and their lines in en_us.json. Run from the repo root."""
import json, os

OUT, LANG = 'src/main/resources/data/criticality/advancement/', 'src/main/resources/assets/criticality/lang/en_us.json'
M = 'criticality:'


def has(*items):
    return {'trigger': 'minecraft:inventory_changed', 'conditions': {'items': [{'items': [M + i for i in items] if len(items) > 1 else M + items[0]}]}}


def placed(block):
    return {'trigger': 'minecraft:placed_block', 'conditions': {'location': [{'condition': 'minecraft:block_state_property', 'block': M + block}]}}


def reached(name):
    return {'trigger': M + 'milestone', 'conditions': {'milestone': name}}


# name: parent, icon, title, description, what it waits for, frame, XP, hidden
ALL = {
    'root': (None, 'uranium_ore', 'Criticality', 'Find raw uranium', has('uranium_ore'), 'task', 0, False),
    # Fuel
    'fuel_rod': ('root', 'uranium_fuel_rod', 'Hot Rod', 'Make a Uranium Fuel Rod', has('uranium_fuel_rod'), 'task', 0, False),
    'fuel_pool': ('fuel_rod', 'spent_fuel_rack', 'Pool Party', 'Put a spent rod in a Spent Fuel Rack', reached('fuel_pool'), 'task', 0, False),
    'dry_cask': ('fuel_pool', 'dry_cask', "Somebody Else's Problem", 'Put cooled fuel away in a Dry Cask', reached('dry_cask'), 'goal', 50, False),
    'reprocessed': ('fuel_pool', 'reprocessed_uranium', 'Waste Not', 'Get uranium back out of spent fuel', has('reprocessed_uranium'), 'goal', 50, False),
    # Reactor
    'reactor': ('root', 'reactor_controller', 'Some Assembly Required', 'Complete a reactor', reached('reactor'), 'task', 0, False),
    'critical': ('reactor', 'boron_control_rod', 'It Is Supposed to Do That', 'Bring a reactor to criticality', reached('critical'), 'task', 0, False),
    'steam': ('critical', 'steam_bucket', 'An Expensive Kettle', 'Make steam in a reactor', reached('steam'), 'task', 0, False),
    'steady': ('steam', 'reactor_computer', 'Look, No Hands', 'Let the automatic rods hold the steam on target for a minute', reached('steady'), 'challenge', 100, False),
    'scram': ('critical', 'scram_button', 'Better Safe', 'See a reactor SCRAM', reached('scram'), 'task', 0, False),
    # Turbine
    'turbine': ('steam', 'turbine_bearing', 'Blade Runner', 'Complete a turbine', reached('turbine'), 'task', 0, False),
    'full_speed': ('turbine', 'turbine_rotor_blade', 'Right Round', 'Bring a turbine to 256 RPM', reached('full_speed'), 'task', 0, False),
    'big_turbine': ('full_speed', 'precision_turbine_rotor_blade', 'Maxxed Out', 'Get 2.5 million SU out of one turbine', reached('big_turbine'), 'challenge', 100, False),
    'twins': ('full_speed', 'turbine_shaft', 'Better Together', 'Run two turbines at full speed on one network', reached('twins'), 'goal', 50, False),
    'trip': ('turbine', 'trip_breaker', 'Tripping', 'See a turbine trip', reached('trip'), 'task', 0, False),
    # Control room
    'cable': ('reactor', 'signal_cable', 'Connected', 'Connect two machines with a Signal Cable', reached('cable'), 'task', 0, False),
    'mimic_board': ('cable', 'mimic_board', 'The Big Picture', 'Place a Mimic Board', placed('mimic_board'), 'task', 0, False),
    'many': ('mimic_board', 'switch_lever', 'One Switch to Rule Them All', 'Work ten machines with one control', reached('many'), 'goal', 50, False),
    'acknowledge': ('cable', 'annunciator_controls', 'I Heard You', 'Acknowledge an alarm', reached('acknowledge'), 'task', 0, False),
    'printout': ('acknowledge', 'log_printout', 'In Writing', 'Tear a Printout off a Log Recorder', reached('printout'), 'task', 0, False),
    # Radiation
    'geiger': ('root', 'geiger_counter', 'Click, Click, Click', 'Make a Geiger Counter', has('geiger_counter'), 'task', 0, False),
    'suit': ('geiger', 'hazmat_helmet', 'Dressed for Work', 'Wear a full hazmat suit', reached('suit'), 'task', 0, False),
    'iodine': ('geiger', 'potassium_iodide', 'Doctor Recommended', 'Have a Potassium Iodide tablet in you when radioactive iodine comes', reached('iodine'), 'goal', 50, False),
    'clean': ('suit', 'contamination_monitor', 'Squeaky Clean', 'Be found clean by a Contamination Monitor', reached('clean'), 'task', 0, False),
    'washed': ('clean', 'decontamination_shower', 'Down the Drain', 'Wash all radioactive dust off in a Decontamination Shower', reached('washed'), 'task', 0, False),
    # Not shown until they are done
    'safety_test': ('scram', 'solid_corium', '1:23:45', 'Finish the safety test', reached('safety_test'), 'challenge', 0, True),
    'not_great': ('geiger', 'dosimeter', 'Not Great, Not Terrible', 'Read 3.6 on a Dosimeter or a Geiger Counter', reached('not_great'), 'task', 0, True),
    'overspeed': ('trip', 'turbine_stator_blade', "The Player's Fault", 'Break a turbine by overspeed', reached('overspeed'), 'task', 0, True),
    'not_me': ('printout', 'log_recorder', "It Wasn't Me", 'Read in a Printout that you were the last to touch anything before a SCRAM', reached('not_me'), 'task', 0, True),
    'elephants_foot': ('suit', 'corium_bucket', "Elephant's Foot", 'Stand beside fresh corium and be alive a minute later', reached('elephants_foot'), 'challenge', 100, True),
}


def write():
    os.makedirs(OUT, exist_ok=True)
    lines = {}
    for name, (parent, icon, title, text, waits, frame, xp, hidden) in ALL.items():
        key = f'advancement.criticality.{name}'
        lines[key], lines[key + '.description'] = title, text
        a = {} if parent is None else {'parent': M + parent}
        a['display'] = {'icon': {'id': M + icon}, 'title': {'translate': key}, 'description': {'translate': key + '.description'}, 'frame': frame}
        if parent is None:
            a['display'] |= {'background': 'criticality:textures/block/reactor_casing.png', 'show_toast': True, 'announce_to_chat': False}
        if hidden:
            a['display']['hidden'] = True
        a['criteria'] = {'done': waits}
        if xp:
            a['rewards'] = {'experience': xp}
        with open(OUT + name + '.json', 'w') as f:
            f.write(json.dumps(a, indent=2) + '\n')
    text = open(LANG).read()
    kept = [l for l in text.rstrip().rstrip('}').rstrip().split('\n') if '"advancement.criticality.' not in l]
    kept[-1] = kept[-1].rstrip(',') + ','
    new = [f'  {json.dumps(k)}: {json.dumps(v, ensure_ascii=False)}' for k, v in lines.items()]
    text = '\n'.join(kept) + '\n' + ',\n'.join(new) + '\n}\n'
    json.loads(text)
    with open(LANG, 'w') as f:
        f.write(text)
    print(len(ALL), 'advancements')


if __name__ == '__main__':
    write()
