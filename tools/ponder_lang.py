"""Copies the Ponder scene text from NuclearPonderScenes.java into en_us.json.

Run from the repository root: python3 tools/ponder_lang.py
Ponder numbers each scene's lines text_1, text_2... in the order they are shown.
"""
import json
import re
from collections import OrderedDict

SCENES = 'src/main/java/com/createnuclearindustrys/NuclearPonderScenes.java'
LANG = 'src/main/resources/assets/createnuclearindustrys/lang/en_us.json'
PREFIX = 'createnuclearindustrys.ponder.'

entries = OrderedDict()
scene, count = None, 0
for kind, a, b in re.findall(r'(title|\.text)\("((?:[^"\\]|\\.)*)"(?:, "((?:[^"\\]|\\.)*)")?\)', open(SCENES, encoding='utf-8').read()):
    if kind == 'title':
        scene, count = a, 0
        entries[PREFIX + scene + '.header'] = b
    else:
        count += 1
        entries[PREFIX + scene + '.text_' + str(count)] = a

with open(LANG, encoding='utf-8') as f:
    lang = json.load(f, object_pairs_hook=OrderedDict)
for key in [k for k in lang if k.startswith(PREFIX)]:
    del lang[key]
lang.update(entries)
with open(LANG, 'w', encoding='utf-8') as f:
    json.dump(lang, f, ensure_ascii=False, indent=2)
    f.write('\n')
print(len(entries), 'ponder lines')
