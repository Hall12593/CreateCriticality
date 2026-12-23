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
    'root': (None, 'uranium_ore', "Criticality", "Find raw uranium. Why is it warm?", has('uranium_ore'), 'task', 0, False),
    # Fuel
    'enriched': ('root', 'gas_centrifuge', "Spin Cycle!", "Enrich uranium in a row of Gas Centrifuges. Just like laundry, but please don't mix the colours", has('enriched_uranium', 'enriched_uranium_4', 'enriched_uranium_5'), 'task', 0, False),
    'five': ('enriched', 'enriched_uranium_5', "These Go to Five!", "Make 5 percent Enriched Uranium. Well, it's one more than four, isn't it?", has('enriched_uranium_5'), 'goal', 50, False),
    'fuel_rod': ('enriched', 'uranium_fuel_rod', "Hot Rod!", "Make a Uranium Fuel Rod. Please don't lick it", has('uranium_fuel_rod'), 'task', 0, False),
    'fuel_pool': ('fuel_rod', 'spent_fuel_rack', "Pool Party!", "Drop a spent rod in a Spent Fuel Rack. No swimming!", reached('fuel_pool'), 'task', 0, False),
    'dry_cask': ('fuel_pool', 'dry_cask', "Somebody Else's Problem", "Lock cooled fuel in a Dry Cask and never think about it again", reached('dry_cask'), 'goal', 50, False),
    'reprocessed': ('fuel_pool', 'reprocessed_uranium', "Waste Not, Want Not!", "Get uranium back out of spent fuel. It was still good!", has('reprocessed_uranium'), 'goal', 50, False),
    # Reactor
    'reactor': ('root', 'reactor_controller', "Some Assembly Required", "Finish building a reactor. Any parts left over? Hopefully not...", reached('reactor'), 'task', 0, False),
    'critical': ('reactor', 'boron_control_rod', "Is it supposed to do that?", "Bring a reactor to criticality. Relax, that's the good kind!", reached('critical'), 'task', 0, False),
    'steam': ('critical', 'steam_bucket', "The World's Most Expensive Kettle", "Make steam in a reactor. All of this just to boil water?!", reached('steam'), 'task', 0, False),
    'steady': ('steam', 'reactor_computer', "Look Mom! No hands!", "Let the automatic rods hold the steam on target for a whole minute. Don't touch anything!", reached('steady'), 'challenge', 100, False),
    'pressurised': ('steam', 'pressurizer', "Under Pressure!", "Make steam with a pressurised water reactor. 155 bar in there. Don't sneeze!", reached('pressurised'), 'goal', 50, False),
    'scram': ('critical', 'scram_button', "NOPE!", "Be there when a reactor SCRAMs. Rods in, everybody breathe...", reached('scram'), 'task', 0, False),
    # Turbine
    'turbine': ('steam', 'turbine_bearing', "Blade Runner", "Finish building a turbine. Mind your fingers!", reached('turbine'), 'task', 0, False),
    'full_speed': ('turbine', 'turbine_rotor_blade', "You Spin Me Right Round!", "Get a turbine up to 256 RPM. Hear that? Beautiful", reached('full_speed'), 'task', 0, False),
    'big_turbine': ('full_speed', 'precision_turbine_rotor_blade', "Maxxed Out!!", "Squeeze 2.5 million SU out of a single turbine. What are you even powering?!", reached('big_turbine'), 'challenge', 100, False),
    'twins': ('full_speed', 'turbine_shaft', "Double Trouble", "Run two turbines at full speed on one network. One just wasn't enough, was it?", reached('twins'), 'goal', 50, False),
    'trip': ('turbine', 'trip_breaker', "Trippin'", "Watch a turbine trip. Whoa, what was that noise?", reached('trip'), 'task', 0, False),
    # Control room
    'cable': ('reactor', 'signal_cable', "Can You Hear Me Now?", "Connect two machines with a Signal Cable", reached('cable'), 'task', 0, False),
    'mimic_board': ('cable', 'mimic_board', "Ooh, Blinky Lights!", "Place a Mimic Board. Now it looks like a real control room!", placed('mimic_board'), 'task', 0, False),
    'many': ('mimic_board', 'switch_lever', "One Switch to Rule Them All", "Work ten machines with a single control. What could go wrong?", reached('many'), 'goal', 50, False),
    'acknowledge': ('cable', 'annunciator_controls', "Yeah, Yeah, I Heard You!", "Acknowledge an alarm. You did read it first... right?", reached('acknowledge'), 'task', 0, False),
    'printout': ('acknowledge', 'log_printout', "Get It in Writing!", "Tear a Printout off a Log Recorder. Now we'll see who did it!", reached('printout'), 'task', 0, False),
    # Radiation
    'geiger': ('root', 'geiger_counter', "Click. Click. Clickclickclick!", "Make a Geiger Counter. If it gets louder, walk the other way!", has('geiger_counter'), 'task', 0, False),
    'suit': ('geiger', 'hazmat_helmet', "Dressed to Not Kill", "Put on a full hazmat suit. Yellow really is your colour!", reached('suit'), 'task', 0, False),
    'iodine': ('geiger', 'potassium_iodide', "Doctor's Orders!", "Have a Potassium Iodide tablet in you before the radioactive iodine gets there. Good thinking!", reached('iodine'), 'goal', 50, False),
    'metal_taste': ('geiger', 'lead_nugget', "Mmmm metal taste", "Walk into a contaminated zone. Why does the air taste like coins?!", reached('metal_taste'), 'task', 0, False),
    'clean': ('suit', 'contamination_monitor', "Squeaky Clean!", "Pass a Contamination Monitor. No glowing? Off you go!", reached('clean'), 'task', 0, False),
    'washed': ('clean', 'decontamination_shower', "Rub-a-Dub-Dub!", "Wash every last bit of radioactive dust off in a Decontamination Shower. Behind the ears too!", reached('washed'), 'task', 0, False),
    # Not shown until they are done
    'safety_test': ('scram', 'solid_corium', "1:23:45", "Finish the safety test. Well... it's finished now", reached('safety_test'), 'challenge', 0, True),
    'bubble': ('pressurised', 'relief_valve', "But the Gauge Says It's Full!", "Have a Pressurizer nearly full while the core under it runs dry. Harrisburg says hi!", reached('bubble'), 'task', 0, True),
    'not_great': ('geiger', 'dosimeter', "Not Great, Not Terrible", "Read exactly 3.6 on a Dosimeter or a Geiger Counter. Probably fine!", reached('not_great'), 'task', 0, True),
    'overspeed': ('trip', 'turbine_stator_blade', "It Was Like That When I Got Here!", "Break a turbine by overspeed. Was that a blade?!", reached('overspeed'), 'task', 0, True),
    'not_me': ('printout', 'log_recorder', "It Wasn't Me!", "Read a Printout that says it was, in fact, you: the last to touch anything before a SCRAM", reached('not_me'), 'task', 0, True),
    'elephants_foot': ('suit', 'corium_bucket', "Do Not Pet the Elephant", "Stand beside fresh corium and still be alive a minute later. HOW?!", reached('elephants_foot'), 'challenge', 100, True),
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
