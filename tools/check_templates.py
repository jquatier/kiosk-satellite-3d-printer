#!/usr/bin/env python3
"""Check what tools/gen_templates.py writes against Kiosk Satellite's limits, against what is committed and against
the plugin's code, without a device."""
import json
import re
import struct
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import gen_templates as gen

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / 'src/io/github/jquatier/printer3d'
RESERVED = {'type', 'grid_options', 'visibility', 'tap_action', 'hold_action', 'double_tap_action', 'view_layout', 'layout_options', 'background_color'}
ROW_TYPES = ('string', 'boolean', 'number', 'select', 'color', 'entity', 'icon', 'dashboard', 'cameraView')
BLOCKS = {'box', 'row', 'column', 'stack', 'text', 'icon', 'image', 'path', 'arc', 'progress', 'slider', 'toggle', 'checkbox', 'spacer',
          'repeat', 'vector', 'texture'}
# What an expression reads without a let: the names and functions of docs/dashboard-cards.md.
NAMES = {'card', 'entity', 'config', 'skin', 'size', 'now', 'views', 'view', 'forecast', 'data', 'player', 'calendars', 'todo_lists',
         'item', 'index', 'value', 'true', 'false', 'null'}
FUNCTIONS = {'state', 'attr', 'entity', 'name', 'icon', 'text', 'active', 'color', 'domain_color', 'mix', 'alpha', 'date', 'time', 'ago',
             'minutes_until', 'hours_until', 'days_until', 'round', 'floor', 'ceil', 'abs', 'min', 'max', 'clamp', 'sin', 'cos', 'tan',
             'atan2', 'sqrt', 'pow', 'num', 'str', 'lower', 'upper', 'len', 'contains', 'join', 'fixed', 'pad', 'slice', 'filter', 'find',
             'map', 'count', 'any', 'all', 'sum', 'encode'}
errors = []


def check(ok, message):
    if not ok and message not in errors:
        errors.append(message)


def strings(node):
    if isinstance(node, dict):
        for value in node.values():
            yield from strings(value)
    elif isinstance(node, list):
        for value in node:
            yield from strings(value)
    elif isinstance(node, str):
        yield node


def blocks(node):
    if isinstance(node, dict):
        yield node
        for value in node.values():
            yield from blocks(value)
    elif isinstance(node, list):
        for value in node:
            yield from blocks(value)
    else:
        check(node is not None, 'A template holds a null where a block or a value belongs')


def balanced(expression):
    depth, quote, escaped = [], None, False
    for char in expression:
        if quote:
            if escaped:
                escaped = False
            elif char == '\\':
                escaped = True
            elif char == quote:
                quote = None
        elif char in '\'"':
            quote = char
        elif char in '([':
            depth.append(char)
        elif char in ')]':
            if not depth or depth.pop() != {')': '(', ']': '['}[char]:
                return False
    return not depth and quote is None


def bare_names(expression):
    """The names an expression reads that are not keys of something else, without its text literals."""
    code = re.sub(r"'(?:[^'\\]|\\.)*'|\"(?:[^\"\\]|\\.)*\"", "''", expression[1:])
    own = set(re.findall(r'\b([a-z_]\w*)\s*=>', code))
    return {name for name in re.findall(r'(?<![.\w])([A-Za-z_]\w*)', code) if name not in own}


def local_lets(template):
    """The names blocks inside the template give with a let of their own."""
    names = set()
    for block in blocks(template):
        if isinstance(block.get('let'), dict) and block is not template:
            names.update(block['let'])
    return names


def check_expressions(name, template, settings, lets):
    """Every expression parses as far as can be told here and reads only what exists."""
    lets = set(lets) | local_lets(template)
    for value in strings(template):
        if not value.startswith('='):
            continue
        check(balanced(value), f'{name}: unbalanced expression {value}')
        check('{' not in re.sub(r"'[^']*'", '', value), f'{name}: expressions have no map literals: {value}')
        for unknown in bare_names(value) - NAMES - FUNCTIONS - lets:
            check(False, f'{name}: {unknown} is no name an expression can read, in {value}')
        for key in re.findall(r'\bconfig\.([A-Za-z0-9_]+)', value):
            check(key in settings, f'{name}: config.{key} is no setting')
        for key in re.findall(r'\bitem\.([a-z0-9_]+)', value):
            check(key in gen.READING_FIELDS + gen.BUTTON_FIELDS, f'{name}: item.{key} is no field of a reading or a button')
        # What the plugin publishes, by the names tools/gen_templates.py and the Java code share.
        for key in re.findall(r'\bdata\.([a-z_]+)', value):
            check(key == 'printer', f'{name}: data.{key} is not published')
        for key in re.findall(r'\bdata\.printer\.([a-z_]+)', value):
            check(key in gen.DATA_FIELDS, f'{name}: data.printer.{key} is not published')
        for key in re.findall(r'\bdata\.printer\.words\.([a-z_]+)', value):
            check(key in gen.WORDS, f'{name}: there are no words for {key}')
        for key in re.findall(r'(?<![.\w])auto\.([a-z_]+)', value):
            check(key in gen.FOUND_FIELDS, f'{name}: nothing called {key} is found for a printer')


def check_lets(name, lets):
    """A let reads only the names before it."""
    seen = set()
    for key, value in lets.items():
        for used in bare_names(value) & set(lets):
            check(used in seen, f'{name}: {key} reads {used}, which is named after it')
        seen.add(key)


def check_blocks(name, template):
    for block in blocks(template):
        kind = block.get('type')
        if 'children' in block or 'child' in block or kind in ('text', 'icon', 'image', 'arc', 'progress'):
            check(kind in BLOCKS, f'{name}: {kind} is no block')
        if kind in ('row', 'column', 'stack') and 'children' in block:
            check(len(block['children']) > 0, f'{name}: an empty {kind}')
        if kind == 'image':
            check('height' in block, f'{name}: an image in a card as tall as its content needs a height')
        if block.get('action') == 'perform-action':
            check('entity_id' in block.get('target', {}), f'{name}: an action without a target')
        if block.get('action') == 'more-info':
            check('entity' in block, f'{name}: more-info of nothing')
        if kind == 'repeat':
            check(block.get('direction') in (None, 'column', 'row', 'wrap'), f'{name}: a repeat goes by column, row or wrap')


def check_list(who, setting, most):
    check(1 <= len(setting['fields']) <= 16, f"{who}: {setting['key']} has too many fields")
    check(setting.get('maxItems', 32) <= most, f"{who}: the templates draw at most {most} rows of {setting['key']}")
    for field in setting['fields']:
        check(re.fullmatch(r'[A-Za-z][A-Za-z0-9_]*', field['key']) is not None, f"{who}: bad field key {field['key']}")
        check(0 < len(field['title']) <= 80, f"{who}: the title of {field['key']} is too long")
        check(field['type'] in ROW_TYPES, f"{who}: a card list row takes no {field['type']} field")
        check(field['type'] != 'entity' or 1 <= len(field['domains']) <= 8, f"{who}: {field['key']} takes 1 to 8 domains")
    return [field['key'] for field in setting['fields']]


def check_card(card):
    """What Kiosk Satellite's manifest validator asks of a card. Returns its setting keys."""
    who, settings = card['key'], card['settings']
    keys = [setting['key'] for setting in settings]
    check(re.fullmatch(r'[a-z][a-z0-9-]*', who) and len(who) <= 40, f'{who}: bad card key')
    check(len(settings) <= 24, f'{who}: {len(settings)} settings, at most 24')
    check(len(keys) == len(set(keys)), f'{who}: setting keys repeat')
    check(0 < len(card['name']) <= 40 and len(card['description']) <= 120, f'{who}: name or description is too long')
    check(1 <= card['size']['columns'] <= 12, f'{who}: bad size')
    for setting in settings:
        check(re.fullmatch(r'[a-z][a-z0-9_]*', setting['key']) and len(setting['key']) <= 32 and setting['key'] not in RESERVED,
              f"{who}: bad setting key {setting['key']}")
        # Kiosk Satellite refuses the package with "Invalid name" past this length.
        check(0 < len(setting['name']) <= 40, f"{who}: the name of {setting['key']} is longer than 40 characters")
        if setting['type'] == 'entity':
            check(1 <= len(setting['domains']) <= 8, f"{who}: {setting['key']} takes 1 to 8 domains")
        if setting['type'] == 'number':
            check(all(isinstance(setting[key], int) for key in ('min', 'max', 'step', 'default')), f"{who}: {setting['key']} takes whole numbers")
        if setting['type'] == 'select':
            check(1 <= len(setting['options']) <= 24, f"{who}: {setting['key']} needs 1 to 24 options")
            check(all(len(option['label']) <= 40 and len(option['value']) <= 64 for option in setting['options']), f"{who}: {setting['key']} has an option that is too long")
            check(setting.get('default') in [option['value'] for option in setting['options']], f"{who}: the default of {setting['key']} is no option")
        if setting['type'] == 'list':
            check('default' not in setting, f"{who}: a card's list setting takes no default")
            fields = check_list(who, setting, {'readings': gen.MAX_READINGS, 'buttons': gen.MAX_BUTTONS}[setting['key']])
            check(fields == {'readings': ['entity', 'label', 'icon', 'target'], 'buttons': ['entity', 'label', 'icon', 'ask']}[setting['key']],
                  f"{who}: the fields of {setting['key']} are not the ones the template reads")
    return keys


def png_size(path):
    data = path.read_bytes()
    check(data[:8] == b'\x89PNG\r\n\x1a\n', f'{path.name} is no PNG')
    return struct.unpack('>II', data[16:24]), len(data)


# What is committed is what the generator writes.
files = gen.outputs()
for name, (text, limit) in files.items():
    path = ROOT / name
    check(path.is_file() and path.read_text(encoding='utf-8') == text, f'{name} is out of date: run tools/gen_templates.py')
    check(limit is None or len(text.encode()) <= limit, f'{name} is larger than Kiosk Satellite takes')
for path in (ROOT / 'assets/cards').glob('*.json'):
    check(f'assets/cards/{path.name}' in files, f'assets/cards/{path.name} belongs to nothing: run tools/gen_templates.py')

manifest = json.loads(gen.manifest_text())
check(len(manifest['description']) <= 1000 and len(manifest['name']) <= 80, 'The plugin name or description is too long')
check(manifest['id'] == gen.PLUGIN, 'The generator names another plugin ID')
check(len(manifest['settings']) <= 50 and all('default' in s and 0 < len(s['title']) <= 80 and len(s['description']) <= 400 for s in manifest['settings']),
      'A plugin setting lacks a default or is too long')
source = {path.name: path.read_text(encoding='utf-8') for path in SOURCE.glob('*.java')}
check(len(manifest['buttons']) <= 20 and all(f'"{button["id"]}"' in source['PrinterPlugin.java'] for button in manifest['buttons']),
      'The plugin does not answer a settings button')

# The cards and their popup.
cards = manifest['dashboard']['cards']
check(1 <= len(cards) <= 16 and len({card['key'] for card in cards}) == len(cards), 'A plugin brings up to 16 cards with different keys')
for card, layout in zip(cards, [entry[2] for entry in gen.CARDS]):
    keys = check_card(card)
    check(next(s for s in card['settings'] if s['key'] == 'layout')['default'] == layout, f"{card['key']}: starts in another layout")
    check((ROOT / 'assets' / card['template']).is_file() and (ROOT / 'assets' / card['popup']['template']).is_file(), f"{card['key']}: a template is missing")
    check(card['key'].startswith(gen.CARDS[0][0]), f"{card['key']}: the plugin's code reads cards whose key starts with {gen.CARDS[0][0]}")
keys = check_card(cards[0])
for role in gen.ROLES:
    check(role in keys, f'The card has no picker for {role}')
for name, template, popup in (('the card', gen.card_template(), False), ('the popup', gen.popup_template(), True)):
    check_lets(name, gen.let(popup))
    check_expressions(name, template, keys, gen.let(popup))
    check_blocks(name, template)

# The icon.
icon = ROOT / 'assets' / manifest['icon']
if icon.is_file():
    size, weight = png_size(icon)
    check(size == (256, 256) and weight <= 256 * 1024, 'assets/icon.png is the wrong size')
else:
    check(False, 'assets/icon.png is missing: render tools/icon.svg with rsvg-convert -w 256 -h 256')

# The plugin's code agrees with the templates.
check('DATA_KEY = "printer"' in source['Printers.java'], 'Printers.java publishes under another key')
check(f'CARD_KEY = "{gen.CARDS[0][0]}"' in source['Printers.java'] and 'SETTING = "printer"' in source['Printers.java'], "Printers.java reads another card's settings")
for field in gen.DATA_FIELDS + ['name', 'readings']:
    check(f'put("{field}"' in source['Printers.java'], f'Printers.java does not publish {field}')
for field in gen.READING_FIELDS:
    check(f'put("{field}"' in source['Roles.java'], f'Roles.java does not publish a reading\'s {field}')
for role in gen.ROLES + ['remaining', 'finish']:
    check(f'new Rule("{role}"' in source['Roles.java'], f'Roles.java finds no {role}')
for kind, words in gen.WORDS.items():
    check(f'{{"{kind}", "words{kind.capitalize()}", "{words}"}}' in source['Printers.java'], f'Printers.java has other words for {kind}')

if errors:
    raise SystemExit('\n'.join(errors))
print(f'{len(cards)} cards and their popup match the manifest and the code')
