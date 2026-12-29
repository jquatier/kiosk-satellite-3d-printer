#!/usr/bin/env python3
"""Write the card's template, its popup and the generated parts of the manifest.

One template draws all three layouts. It reads the printer's entities itself: each from the card's own picker,
else from what the plugin's code found on the printer's device and published as data.printer.

Everything this writes is generated. Edit this file, run it and commit the result.
"""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MANIFEST = ROOT / 'kiosk-satellite-plugin.json'
PLUGIN = 'printer-3d'
# The hidden gaps of optional blocks, fixed in 2026.12.22, are what the layouts lean on most.
MIN_APP_VERSION = '2026.12.22'

GAP = 8
RADIUS = 12
FILL = {'left': 0, 'top': 0, 'right': 0, 'bottom': 0}
PER_ROW = 3  # Readings and custom buttons in a row.
MAX_READINGS = 9
MAX_BUTTONS = 9

# The three cards Add card lists. They share a template and their settings, and differ in the layout and the
# size they start with.
CARDS = [
    ('printer', '3D Printer', 'full', 6, 'A 3D printer with its camera, progress, temperatures and controls.'),
    ('printer-compact', '3D Printer Compact', 'compact', 6, 'A 3D printer in one row: the model, progress and a pause button.'),
    ('printer-tile', '3D Printer Tile', 'tile', 3, 'A 3D printer at a glance: a progress ring, the status and the time left.'),
]
LAYOUTS = {'full': 'Full', 'compact': 'Compact (one row)', 'tile': 'Tile (ring)'}

# What the plugin's code finds on a printer's device, which a card's own picker of the same name overrides.
# Printers.java publishes them and Roles.java finds them.
ROLES = ['progress', 'status', 'job', 'layer', 'layers', 'camera', 'cover', 'pause', 'resume', 'stop', 'light']
FOUND_FIELDS = ROLES + ['remaining', 'finish', 'name', 'readings']
DATA_FIELDS = ['printers', 'words']
READING_FIELDS = ['label', 'icon', 'entity', 'target']
BUTTON_FIELDS = ['label', 'icon', 'entity', 'ask']
# The states that count as each kind unless the plugin's settings say otherwise. Printers.java holds the same.
WORDS = {
    'printing': 'printing, running, prepare, preparing, slicing, init, busy, heating, resuming, pausing, cancelling, on',
    'paused': 'pause, paused',
    'finished': 'finish, finished, complete, completed, done',
    'failed': 'failed, error, cancelled, canceled, stopped',
}
RUNNABLE = ['button', 'input_button', 'script', 'switch', 'input_boolean', 'scene', 'automation', 'light']


def has(entity):
    """Whether an entity is set and has a value to show."""
    return (f"(len({entity}) > 0 && state({entity}) != null && state({entity}) != 'unknown' "
            f"&& state({entity}) != 'unavailable' && state({entity}) != '')")


def run_service(entity, switch='homeassistant.turn_on'):
    """The action that presses a button, starts a script or turns a switch on."""
    domain = f'entity({entity}).domain'
    return (f"={domain} == 'button' || {domain} == 'input_button' ? {domain} + '.press' : "
            f"{domain} == 'script' || {domain} == 'scene' ? 'homeassistant.turn_on' : '{switch}'")


def call(service, entity, confirm=None):
    action = {'action': 'perform-action', 'perform_action': service, 'target': {'entity_id': f'={entity}'}}
    if confirm:
        action['confirmation'] = {'text': confirm}
    return action


def text(value, size='=size.state', color='skin.text', **more):
    return {'type': 'text', 'text': value, 'size': size, 'color': color, 'max_lines': 1, **more}


def let(popup=False):
    """The names every block reads. Each can read the ones before it."""
    names = {
        'p': "=config.printer ?? ''",
        'auto': '=data.printer.printers[p]',
        'lay': "='full'" if popup else "=config.layout ?? 'full'",
        # A color of its own when none is picked. A skin's primary color can be the text's, and then nothing on the
        # card would tell a light that is on from one that is off.
        'acc': "=config.accent == null || config.accent == '' || config.accent == 'default' ? color('blue') : config.accent",
    }
    for role in ROLES:
        names[f'e_{role}'] = f"=len(config.{role} ?? '') > 0 ? config.{role} : (auto.{role} ?? '')"
    names.update({
        'e_power': "=config.power ?? ''",
        # The time picker takes a sensor of the time left or one of the time the print ends.
        't_cfg': "=config.time ?? ''",
        't_end': "=len(t_cfg) > 0 && attr(t_cfg, 'device_class') == 'timestamp'",
        'e_rem': "=len(t_cfg) > 0 ? (t_end ? '' : t_cfg) : (auto.remaining ?? '')",
        'e_fin': "=len(t_cfg) > 0 ? (t_end ? t_cfg : '') : (auto.finish ?? '')",
    })
    for kind, words in WORDS.items():
        names[f'w_{kind}'] = f'=data.printer.words.{kind} ?? {json.dumps([word.strip() for word in words.split(",")])}'.replace('"', "'")
    names.update({
        'raw': "=len(e_status) > 0 ? lower(str(state(e_status) ?? '')) : ''",
        'pv': f"={has('e_progress')} ? clamp(num(state(e_progress)), 0, 100) : null",
        'pf': '=(pv ?? 0) / 100',
        'kind': ("=len(e_status) == 0 ? (pv != null && pv > 0 && pv < 100 ? 'printing' : 'idle') : "
                 "raw == '' || raw == 'unavailable' || raw == 'unknown' || raw == 'offline' ? 'offline' : "
                 "contains(w_paused, raw) ? 'paused' : contains(w_printing, raw) ? 'printing' : "
                 "contains(w_finished, raw) ? 'finished' : contains(w_failed, raw) ? 'failed' : 'idle'"),
        # Not named active: that is the function that tells whether an entity is on.
        'busy': "=kind == 'printing' || kind == 'paused'",
        'tone': ("=kind == 'printing' ? acc : kind == 'paused' ? color('amber') : kind == 'finished' ? color('green') : "
                 "kind == 'failed' ? color('red') : skin.muted"),
        # The card's own word for a state it knows, since integrations word theirs as "pause" or "finish". A state
        # that says more than that, such as "prepare" or "slicing", is shown as the integration words it.
        'status_text': ("=kind == 'offline' ? 'Offline' : kind == 'paused' ? 'Paused' : kind == 'finished' ? 'Finished' : "
                        "kind == 'failed' ? 'Failed' : raw == 'running' || raw == 'printing' ? 'Printing' : raw == 'idle' ? 'Idle' : "
                        "len(e_status) > 0 ? (text(e_status) ?? state(e_status)) : kind == 'printing' ? 'Printing' : 'Idle'"),
        'title': "=len(config.name ?? '') > 0 ? config.name : len(auto.name ?? '') > 0 ? auto.name : '3D Printer'",
        'job': f"={has('e_job')} ? state(e_job) : ''",
        # While a print runs the card is named after the job, and after the printer otherwise.
        'headline': "=len(job) > 0 && kind != 'idle' && kind != 'offline' ? job : title",
        'ru': "=attr(e_rem, 'unit_of_measurement') ?? 'min'",
        'rem_min': (f"=!busy ? null : {has('e_rem')} ? num(state(e_rem)) * (ru == 'h' ? 60 : ru == 'd' ? 1440 : 1) / (ru == 's' ? 60 : 1) : "
                    f"({has('e_fin')} ? max(0, minutes_until(state(e_fin))) : null)"),
        'left_text': "=rem_min == null ? '' : rem_min >= 60 ? floor(rem_min / 60) + 'h ' + floor(rem_min % 60) + 'm' : round(rem_min) + 'm'",
        'fin_text': f"=rem_min == null ? '' : ({has('e_fin')} ? time(state(e_fin)) : time(now.ms + rem_min * 60000))",
        'td': "=config.time_display ?? 'left'",
        'time_text': ("=rem_min == null ? '' : td == 'finish' ? 'Done ' + fin_text : "
                      "td == 'both' ? left_text + ' left, done ' + fin_text : left_text + ' left'"),
        'layer_text': f"={has('e_layer')} ? 'Layer ' + state(e_layer) + ({has('e_layers')} ? ' of ' + state(e_layers) : '') : ''",
        'pct_text': "=pv == null ? '' : round(pv) + '%'",
        'ctl': "=config.controls ?? 'stop'",
        'can_pause': "=ctl != 'hidden' && kind == 'printing' && len(e_pause) > 0",
        'can_resume': "=ctl != 'hidden' && kind == 'paused' && len(e_resume) > 0",
        'can_stop': "=ctl != 'hidden' && busy && len(e_stop) > 0",
        'pic': "=config.picture ?? 'auto'",
        'cam_src': "=len(e_camera) > 0 ? attr(e_camera, 'entity_picture') : null",
        'cov_src': "=len(e_cover) > 0 ? attr(e_cover, 'entity_picture') : null",
        'rows': "=len(config.readings ?? []) > 0 ? config.readings : (auto.readings ?? [])",
        'user_buttons': '=config.buttons ?? []',
        'ph': f"={'max(config.picture_height ?? 180, 220)' if popup else 'config.picture_height ?? 180'}",
    })
    return names


# Parts shared by the layouts.

def status_line(size='=size.state'):
    """The status in its color, behind a dot."""
    return {'type': 'row', 'gap': 6, 'align': 'center', 'children': [
        {'type': 'box', 'width': 8, 'height': 8, 'radius': 4, 'fill': '=tone'},
        text('=status_text', size=size, color='=tone', weight='medium'),
    ]}


def bar(height=6):
    return {'type': 'progress', 'value': '=pf', 'height': height, 'radius': height / 2, 'color': '=tone',
            'track': '=alpha(skin.text, 0.12)', 'animate': True, 'visible': "=pv != null && kind != 'offline'"}


def icon_button(icon, tap, visible, color='skin.text', size=40):
    return {'type': 'box', 'width': size, 'height': size, 'radius': RADIUS, 'fill': 'skin.box', 'align': 'center',
            'visible': visible, 'tap': tap, 'child': {'type': 'icon', 'icon': icon, 'size': size * 0.5, 'color': color}}


def asked(make, visible, question, kinds):
    """A control drawn twice: once that asks first and once that does not, since a question cannot be an expression."""
    ask = ' || '.join(f"ctl == '{kind}'" for kind in kinds)
    return [make(question, f'={visible} && ({ask})'), make(None, f'={visible} && !({ask})')]


def pause_buttons(make_pause, make_resume):
    """Pause while printing and resume while paused. Only "ask before every action" asks before these."""
    return [*asked(lambda q, v: make_pause(call(run_service('e_pause'), 'e_pause', q), v), 'can_pause', 'Pause the print?', ['all']),
            *asked(lambda q, v: make_resume(call(run_service('e_resume'), 'e_resume', q), v), 'can_resume', 'Resume the print?', ['all'])]


def stop_buttons(make):
    return asked(lambda q, v: make(call(run_service('e_stop'), 'e_stop', q), v), 'can_stop', 'Stop the print? This cannot be undone.', ['stop', 'all'])


def wide_button(icon, label, tap, visible, color='skin.text'):
    return {'type': 'box', 'flex': 1, 'height': 44, 'radius': RADIUS, 'fill': 'skin.box', 'align': 'center', 'visible': visible, 'tap': tap,
            'child': {'type': 'row', 'gap': 6, 'align': 'center', 'justify': 'center', 'children': [
                {'type': 'icon', 'icon': icon, 'size': 20, 'color': color},
                text(label, color=color, weight='medium'),
            ]}}


def picture(src, height, tap=None, dim=False, radius=RADIUS, width=None, visible=None, refresh=False):
    """The camera or the model's picture. A cover is dimmed from the top down by what is left to print."""
    # A child of a stack is as large as what it draws unless it is pinned to the stack's edges.
    image = {'type': 'image', 'src': src, 'fit': 'cover', 'height': height, 'radius': radius, 'position': FILL}
    children = [image]
    if dim:
        # A model's picture is often dark on nothing. A light backing keeps it readable on a dark card.
        children.insert(0, {'type': 'box', 'position': FILL, 'radius': radius, 'fill': '=alpha(skin.text, 0.14)'})
        children.append({'type': 'box', 'position': {'left': 0, 'top': 0, 'right': 0}, 'height': f'=({height[1:] if str(height).startswith("=") else height}) * (1 - pf)',
                         'radius': radius, 'fill': '=alpha(skin.card, 0.45)', 'animate': True, 'visible': '=busy && pv != null'})
    block = {'type': 'stack', 'height': height, 'children': children}
    if width:
        block['width'] = width
    if tap:
        block['tap'] = tap
    if visible:
        block['visible'] = visible
    if refresh:
        # A camera's picture is a still. Asking for it under a new address every few seconds keeps it fresh.
        block['let'] = {
            'every': '=config.camera_refresh ?? 5',
            'live_src': ("=every > 0 && busy ? cam_src + (contains(cam_src, '?') ? '&' : '?') + 'ks=' + "
                         "floor((now.hour * 3600 + now.minute * 60 + now.second) / every) : cam_src"),
        }
    return block


def tile_rows(items, template, most, visible='true'):
    """Tiles in rows of PER_ROW that share the row's width."""
    return [{
        'type': 'repeat', 'direction': 'row', 'fill': True, 'gap': GAP,
        'items': f'=slice({items}, {start}, {start + PER_ROW})',
        'visible': f'={visible} && len({items}) > {start}',
        'template': template,
    } for start in range(0, most, PER_ROW)]


def reading_tile():
    """A reading: its label over its value, with the target beside a temperature that is heading for one."""
    temp = "contains(u, '°')"
    return {
        'type': 'box', 'flex': 1, 'radius': RADIUS, 'fill': 'skin.box', 'padding': [8, 10],
        'tap': {'action': 'more-info', 'entity': '=item.entity'},
        'let': {
            's': "=state(item.entity) ?? ''",
            'u': "=attr(item.entity, 'unit_of_measurement') ?? ''",
            'known': "=s != '' && s != 'unknown' && s != 'unavailable'",
            'shown': (f"=!known ? '–' : {temp} ? round(num(s)) + '°' : len(u) > 0 ? round(num(s), 1) + (u == '%' ? '' : ' ') + u : "
                      "(text(item.entity) ?? s)"),
            'tu': "=attr(item.target ?? '', 'unit_of_measurement') ?? ''",
            'ts': "=len(item.target ?? '') > 0 ? num(state(item.target)) : null",
            # A heater that is off has a target of zero, which reads 32 in Fahrenheit.
            'heading': "=ts != null && ts > (contains(tu, 'F') ? 33 : 1)",
        },
        'child': {'type': 'column', 'gap': 2, 'align': 'start', 'children': [
            {'type': 'row', 'gap': 4, 'align': 'center', 'children': [
                {'type': 'icon', 'icon': "=len(item.icon ?? '') > 0 ? item.icon : (icon(item.entity) ?? 'mdi:gauge')", 'size': 14, 'color': 'skin.muted'},
                text("=len(item.label ?? '') > 0 ? item.label : (name(item.entity) ?? '')", size='=max(11, size.state * 0.85)', color='skin.muted', flex=1),
            ]},
            {'type': 'row', 'gap': 4, 'align': 'end', 'children': [
                text('=shown', size='=size.name', weight='medium'),
                text("='/ ' + round(ts) + '°'", size='=max(11, size.state * 0.85)', color='skin.muted', visible='=heading'),
            ]},
        ]},
    }


def button_tile():
    """One of the user's own buttons. It is drawn twice, for one that asks first and one that does not."""
    def make(question, visible):
        on = "active(item.entity)"
        return {
            'type': 'box', 'position': FILL, 'radius': RADIUS, 'fill': 'skin.box', 'align': 'center', 'visible': visible,
            'tap': call(run_service('item.entity', 'homeassistant.toggle'), 'item.entity', question),
            'child': {'type': 'row', 'gap': 6, 'align': 'center', 'justify': 'center', 'children': [
                {'type': 'icon', 'icon': "=len(item.icon ?? '') > 0 ? item.icon : (icon(item.entity) ?? 'mdi:gesture-tap')", 'size': 18,
                 'color': f'={on} ? acc : skin.text'},
                text("=len(item.label ?? '') > 0 ? item.label : (name(item.entity) ?? '')", weight='medium'),
            ]},
        }
    return {'type': 'stack', 'flex': 1, 'height': 44, 'children': [
        make("='Run ' + (len(item.label ?? '') > 0 ? item.label : (name(item.entity) ?? 'this')) + '?'", '=item.ask == true'),
        make(None, '=item.ask != true'),
    ]}


# The layouts.

def tile():
    """A ring that fills with the print, over the status and the time left."""
    ring = '=size.disc * 2.2'
    return {'type': 'column', 'gap': 6, 'align': 'center', 'visible': "=lay == 'tile'", 'children': [
        {'type': 'stack', 'width': ring, 'height': ring, 'children': [
            {'type': 'arc', 'align': 'center', 'value': "=kind == 'offline' ? 0 : pf", 'size': ring, 'width': 6, 'start': 270, 'sweep': 360,
             'color': '=tone', 'track': '=alpha(skin.text, 0.12)', 'animate': True},
            {**text('=pct_text', size='=size.title', weight='semibold', align='center'), 'align': 'center', 'visible': '=busy && pv != null'},
            {'type': 'icon', 'align': 'center', 'icon': "=kind == 'finished' ? 'mdi:check' : kind == 'failed' ? 'mdi:alert-outline' : 'mdi:printer-3d'",
             'size': '=size.disc', 'color': '=tone', 'visible': '=!(busy && pv != null)'},
        ]},
        text('=status_text', size='=size.name', color='=tone', weight='medium', align='center'),
        text("=len(time_text) > 0 ? time_text : headline", color='skin.muted', align='center'),
    ]}


def compact():
    """One row: the model or the camera, the job over a line of facts and the bar, and the pause button."""
    thumb = 64
    small = lambda icon, color='skin.text': lambda tap, visible: icon_button(icon, tap, visible, color)
    return {'type': 'row', 'gap': 12, 'align': 'center', 'visible': "=lay == 'compact'", 'children': [
        picture('=cov_src', thumb, dim=True, width=thumb, visible="=pic != 'none' && pic != 'camera' && cov_src != null"),
        picture('=cam_src', thumb, width=thumb, visible="=pic != 'none' && cam_src != null && (pic == 'camera' || cov_src == null)"),
        {'type': 'box', 'width': thumb, 'height': thumb, 'radius': RADIUS, 'fill': 'skin.box', 'align': 'center',
         'visible': "=pic == 'none' || (cam_src == null && cov_src == null) || (pic == 'cover' && cov_src == null) || (pic == 'camera' && cam_src == null)",
         'child': {'type': 'icon', 'icon': 'mdi:printer-3d', 'size': thumb * 0.5, 'color': '=tone'}},
        {'type': 'column', 'flex': 1, 'gap': 4, 'align': 'stretch', 'children': [
            {'type': 'row', 'gap': 8, 'align': 'center', 'children': [
                text('=headline', size='=size.name', weight='medium', flex=1),
                status_line(),
            ]},
            {'type': 'text', 'size': '=size.state', 'color': 'skin.muted', 'max_lines': 1, 'separator': ' · ',
             'items': "=busy ? [pct_text, time_text, layer_text] : [len(job) > 0 && headline != job ? job : '']",
             'text': "=busy ? join(filter([pct_text, time_text, layer_text], x => len(x) > 0), ' · ') : (len(job) > 0 && headline != job ? job : '')",
             'visible': "=busy || (len(job) > 0 && headline != job)"},
            {**bar(), 'visible': '=busy && pv != null'},
        ]},
        *pause_buttons(small('mdi:pause'), small('mdi:play', '=acc')),
    ]}


def full():
    """The whole printer: its picture, the print, the readings, the user's buttons and the controls."""
    more_info = {'action': 'more-info', 'entity': '=e_camera'}
    power_ask = lambda question, visible: icon_button('mdi:power', call('homeassistant.toggle', 'e_power', question), visible,
                                                      "=active(e_power) ? acc : skin.text", 36)
    return {'type': 'column', 'gap': 10, 'align': 'stretch', 'visible': "=lay == 'full'", 'children': [
        {'type': 'row', 'gap': 8, 'align': 'center', 'children': [
            {'type': 'column', 'flex': 1, 'gap': 2, 'align': 'start', 'children': [
                text('=headline', size='=size.name', weight='medium'),
                {**text('=title', color='skin.muted'), 'visible': '=headline != title'},
            ]},
            status_line(),
            icon_button("=active(e_light) ? 'mdi:lightbulb-on' : 'mdi:lightbulb-outline'", call('homeassistant.toggle', 'e_light'), "=ctl != 'hidden' && len(e_light) > 0",
                        'skin.text', 36),
            # Turning the power off in the middle of a print always asks first.
            power_ask('Turn the printer off? A print is running.', "=ctl != 'hidden' && len(e_power) > 0 && busy && active(e_power)"),
            power_ask(None, "=ctl != 'hidden' && len(e_power) > 0 && !(busy && active(e_power))"),
        ]},
        picture('=live_src', '=ph', tap=more_info, refresh=True,
                visible="=pic != 'none' && cam_src != null && (pic != 'cover' || cov_src == null)"),
        picture('=cov_src', '=ph', dim=True,
                visible="=pic != 'none' && cov_src != null && (pic == 'cover' || cam_src == null)"),
        {'type': 'row', 'gap': 8, 'align': 'center', 'visible': '=busy', 'children': [
            {'type': 'text', 'flex': 1, 'size': '=size.state', 'color': 'skin.text', 'max_lines': 1, 'separator': ' · ',
             'items': '=[pct_text, layer_text]', 'text': "=join(filter([pct_text, layer_text], x => len(x) > 0), ' · ')"},
            text('=time_text', color='skin.muted'),
        ]},
        {**bar(8), 'visible': '=busy && pv != null'},
        *tile_rows('rows', reading_tile(), MAX_READINGS, "kind != 'offline'"),
        *tile_rows('user_buttons', button_tile(), MAX_BUTTONS, "ctl != 'hidden'"),
        {'type': 'row', 'gap': GAP, 'visible': '=can_pause || can_resume || can_stop', 'children': [
            *pause_buttons(lambda tap, visible: wide_button('mdi:pause', 'Pause', tap, visible),
                           lambda tap, visible: wide_button('mdi:play', 'Resume', tap, visible, '=acc')),
            *stop_buttons(lambda tap, visible: wide_button('mdi:stop', 'Stop', tap, visible, "=color('red')")),
        ]},
    ]}


def card_template():
    return {'type': 'box', 'padding': '=size.inset', 'let': let(), 'child': {'type': 'column', 'align': 'stretch', 'children': [tile(), compact(), full()]}}


def popup_template():
    """The popup of every layout is the full one, so a tile and a compact card open to the camera and the controls."""
    return {'type': 'box', 'padding': 12, 'let': let(popup=True), 'tap': {'action': 'none'}, 'child': full()}


# The manifest.

def entity(key, name, domains):
    setting = {'key': key, 'type': 'entity', 'name': name}
    if domains:
        setting['domains'] = domains
    return setting


def select(key, name, options, default):
    return {'key': key, 'type': 'select', 'name': name, 'default': default,
            'options': [{'value': value, 'label': label} for value, label in options.items()]}


def card_settings(layout):
    return [
        # Kiosk Satellite's own examples all name domains, so the picker names the eight a printer's device is sure to have one of.
        entity('printer', 'Printer (any of its entities)', ['sensor', 'binary_sensor', 'camera', 'button', 'light', 'switch', 'image', 'number']),
        select('layout', 'Layout', LAYOUTS, layout),
        {'key': 'name', 'type': 'text', 'name': 'Name', 'placeholder': "The printer's own"},
        entity('progress', 'Progress', ['sensor', 'number', 'input_number']),
        entity('status', 'Status', ['sensor', 'binary_sensor', 'input_select', 'input_text']),
        entity('job', 'Job name', ['sensor', 'input_text']),
        entity('time', 'Time left or finish time', ['sensor', 'input_datetime']),
        select('time_display', 'Show the time as', {'left': 'Time left', 'finish': 'Finish time', 'both': 'Both'}, 'left'),
        entity('layer', 'Current layer', ['sensor']),
        entity('layers', 'Total layers', ['sensor']),
        select('picture', 'Picture', {'auto': 'Camera, else the model', 'camera': 'Camera', 'cover': 'Model', 'none': 'None'}, 'auto'),
        entity('camera', 'Camera', ['camera', 'image']),
        entity('cover', 'Model picture', ['image', 'camera']),
        {'key': 'picture_height', 'type': 'number', 'name': 'Picture height', 'min': 80, 'max': 480, 'step': 20, 'default': 180},
        {'key': 'camera_refresh', 'type': 'number', 'name': 'Camera refresh, seconds (0 is off)', 'min': 0, 'max': 60, 'step': 1, 'default': 5},
        select('controls', 'Controls', {'stop': 'Shown, ask before stopping', 'all': 'Shown, ask before every action',
                                        'free': 'Shown, never ask', 'hidden': 'Hidden'}, 'stop'),
        entity('pause', 'Pause', RUNNABLE[:6]),
        entity('resume', 'Resume', RUNNABLE[:6]),
        entity('stop', 'Stop', RUNNABLE[:6]),
        entity('light', 'Light', ['light', 'switch', 'input_boolean']),
        entity('power', 'Power', ['switch', 'input_boolean', 'light']),
        {'key': 'readings', 'type': 'list', 'name': 'Readings', 'addTitle': 'Add reading', 'maxItems': MAX_READINGS,
         'row': {'title': 'label', 'subtitle': ['entity', 'target'], 'icon': 'icon'},
         'fields': [
             {'key': 'entity', 'type': 'entity', 'title': 'Entity', 'required': True,
              'domains': ['sensor', 'binary_sensor', 'number', 'input_number', 'fan', 'select', 'climate', 'switch']},
             {'key': 'label', 'type': 'string', 'title': 'Label'},
             {'key': 'icon', 'type': 'icon', 'title': 'Icon'},
             {'key': 'target', 'type': 'entity', 'title': 'Target (for a temperature)', 'domains': ['sensor', 'number', 'input_number', 'climate']},
         ]},
        {'key': 'buttons', 'type': 'list', 'name': 'Buttons', 'addTitle': 'Add button', 'maxItems': MAX_BUTTONS,
         'row': {'title': 'label', 'subtitle': ['entity'], 'icon': 'icon'},
         'fields': [
             {'key': 'entity', 'type': 'entity', 'title': 'Runs or toggles', 'required': True, 'domains': RUNNABLE},
             {'key': 'label', 'type': 'string', 'title': 'Label'},
             {'key': 'icon', 'type': 'icon', 'title': 'Icon'},
             {'key': 'ask', 'type': 'boolean', 'title': 'Ask first'},
         ]},
        {'key': 'accent', 'type': 'color', 'name': 'Accent'},
    ]


def plugin_settings():
    titles = {'printing': 'Printing', 'paused': 'Paused', 'finished': 'Finished', 'failed': 'Failed'}
    return [{
        'key': 'words' + kind.capitalize(), 'type': 'string', 'title': titles[kind], 'default': words, 'group': 'Status words',
        'description': f'The states of a status entity that count as {titles[kind].lower()}, separated by commas. '
                       'Add the words your printer uses when a card shows the wrong status.',
    } for kind, words in WORDS.items()]


def manifest_text():
    """The manifest with its generated parts. Its ID, name, version, description, author and license are kept."""
    manifest = json.loads(MANIFEST.read_text(encoding='utf-8'))
    manifest['minAppVersion'] = MIN_APP_VERSION
    manifest['icon'] = 'icon.png'
    manifest['capabilities'] = ['dashboard.card', 'ha', 'host.read']
    manifest['settings'] = plugin_settings()
    manifest['buttons'] = [{
        'id': 'findPrinters', 'title': 'Find printers', 'label': 'Find', 'group': 'Printers',
        'description': "Looks up every printer the cards name again and lists what was found for each. Run it after a printer's integration adds or renames entities.",
    }]
    manifest['dashboard'] = {'cards': [{
        'key': key, 'name': name, 'icon': 'mdi:printer-3d', 'group': 'information', 'description': description,
        'template': 'cards/printer.json', 'size': {'columns': columns, 'rows': 'auto'},
        'popup': {'template': 'cards/printer-popup.json', 'name': '3D Printer', 'icon': 'mdi:printer-3d'},
        'settings': card_settings(layout),
    } for key, name, layout, columns, description in CARDS]}
    # Three cards repeat their settings, and a manifest is at most 32 KB: one space of indent keeps it well under.
    return json.dumps(manifest, indent=1, ensure_ascii=False) + '\n'


def render(block):
    return json.dumps(block, indent=1, ensure_ascii=False) + '\n'


def outputs():
    """Each file this writes with its text and the most bytes Kiosk Satellite takes for it."""
    return {
        # A release writes the manifest again with the tag's version, so it is measured as that does.
        'kiosk-satellite-plugin.json': (manifest_text(), 32 * 1024),
        'assets/cards/printer.json': (render(card_template()), 64 * 1024),
        'assets/cards/printer-popup.json': (render(popup_template()), 64 * 1024),
    }


if __name__ == '__main__':
    for name, (text_, _) in outputs().items():
        path = ROOT / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text_, encoding='utf-8')
        print(f'{name}: {len(text_.encode())} bytes')
