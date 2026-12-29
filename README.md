<img src="assets/icon.png" alt="" width="96" align="right">

# 3D Printer

A card for a 3D printer on [Kiosk Satellite](https://github.com/jxlarrea/kiosk-satellite-plugins) native dashboards. It works with a printer of any make, from the entities its Home Assistant integration brings.

Pick one entity of the printer and the card finds the rest on the same device. Whatever it does not find, or finds wrongly, you pick yourself.

- Progress, status, job name, time left or finish time, current and total layer
- The camera, refreshed every few seconds while a print runs, or the model's picture
- Pause, resume and stop, which asks before it stops a print
- Temperatures with their targets, and any other reading you add
- Your own buttons for a script, a switch, a scene or a button entity
- A light and a power button, for a printer on a smart plug
- A read-only mode without any controls

## Layouts

### Full

The camera, progress, time left, layers, temperatures, your own readings and buttons, and pause, resume and stop.

<p align="center"><img src="docs/card-full.png" alt="The Full card while a print runs: the job and printer names, the status, a light button, the camera, progress, layer and time left, a progress bar, nozzle and bed temperatures with their targets, and Pause and Stop" width="400"></p>

### Compact

One row: the model's picture, the job, progress, time left, layer and a pause button.

<p align="center"><img src="docs/card-compact.png" alt="The Compact card: the model's picture, the job name and status, progress, time left and layer on one line, a progress bar and a pause button" width="527"></p>

### Tile

A ring that fills with the print, the status and the time left.

<p align="center"><img src="docs/card-tile.png" alt="The Tile: a ring around the progress in percent, the status and the time left" width="208"></p>

A tap on a Tile or a Compact card opens the Full layout as a popup, so the camera and the controls are one tap away.

<p align="center">
  <img src="docs/popup-thinksmart-view.jpg" alt="The popup a Tile or a Compact card opens: the Full layout as a sheet, with a larger camera picture" width="480">
</p>

<p align="center"><em>The popup of a Tile or a Compact card.</em></p>

## Requirements

- Kiosk Satellite 2026.12.22 or later, with native dashboards
- A printer in Home Assistant. The entities are found for the [Bambu Lab](https://github.com/greghesp/ha-bambulab), [OctoPrint](https://www.home-assistant.io/integrations/octoprint/), [Moonraker](https://github.com/marcolivierarsenault/moonraker-home-assistant) and [PrusaLink](https://www.home-assistant.io/integrations/prusalink/) integrations. Any other printer works with the card's own pickers

The card has been tried on a Bambu Lab A1. The other integrations are covered from their entity names and have not been tried on a printer yet. Reports are welcome.

## Installation

### Community Plugins (Recommended)

3D Printer is listed in [Community Plugins](https://kiosksatellite.com/plugins/). Use the button below to open it in your Kiosk Satellite and install it.

[![Install in Kiosk Satellite](https://kiosksatellite.com/img/badges/plugin-add.svg)](https://kiosksatellite.com/redirect/plugin/?repository=jquatier/kiosk-satellite-3d-printer)

Or search for `3D Printer` in **Settings > Plugin Manager > Browse plugins** in Kiosk Satellite.

### Manual

1. Open **Settings > Plugin Manager** in Kiosk Satellite and turn on **Enable Plugins**.
2. Choose **Add plugin**, paste `https://github.com/jquatier/kiosk-satellite-3d-printer` and choose **Preview**.
3. Review the plugin and choose **Trust and install**.

## Where it sends data

Nowhere but your own Home Assistant. The plugin asks Home Assistant which entities belong to the printer's device, and the card calls Home Assistant's actions for the buttons you press. It makes no other connection and stores nothing but its settings.

## Add the card

1. Edit a native dashboard and choose **Add card**.
2. Pick **3D Printer**, **3D Printer Compact** or **3D Printer Tile**. They are the same card, starting in another layout and size.
3. Under **Printer**, pick any entity of the printer, such as its progress sensor.

The rest fills in by itself on the kiosk. The pickers of what was found stay empty, and a picker you set wins over what was found. The editor's preview shows the found entities after the editor is opened again. Open **Settings > Plugin Manager > 3D Printer** and choose **Find** to see what was found for each printer.

## Card settings

| Setting | What it does |
| --- | --- |
| **Printer** | Any sensor, camera, button, light or switch of the printer. The card finds the others on the same device |
| **Layout** | Full, Compact or Tile |
| **Name** | The printer's name on the card. The device's own name when left empty |
| **Progress** | A sensor from 0 to 100 |
| **Status** | A sensor whose state says whether the printer prints. Without one, a progress between 0 and 100 counts as printing |
| **Job name** | The file or the job being printed |
| **Time left or finish time** | A sensor of minutes, hours or seconds left, or of the time the print ends |
| **Show the time as** | Time left, the finish time or both |
| **Current layer**, **Total layers** | The layer count |
| **Picture** | The camera, else the model's picture. Or always one of them, or none |
| **Camera**, **Model picture** | The entities the picture comes from |
| **Picture height** | How tall the picture is in the Full layout |
| **Camera refresh** | How often the camera's picture is fetched again while a print runs. 0 leaves it to Home Assistant |
| **Controls** | Shown and asking before a stop, asking before every action, never asking, or hidden for a card that only shows |
| **Pause**, **Resume**, **Stop** | A button, a script or a switch for each |
| **Light**, **Power** | A light and a smart plug to toggle from the card. The light's button shows a lit bulb while the light is on. Turning the power off during a print asks first |
| **Readings** | Your own readings, each with a label, an icon and a target for a temperature. The temperatures found on the printer when left empty |
| **Buttons** | Your own buttons, each for a script, a scene, a switch or a button entity, with an option to ask first |
| **Accent** | The color of the ring, the bar and what is on. Blue when none is picked |

Every entity setting can stay empty. What is neither picked nor found is left off the card.

## Plugin settings

### Status words

Integrations word their states differently. The four lists name the states that count as printing, paused, finished and failed, separated by commas. Any other state counts as idle. Add your printer's words here when a card shows the wrong status.

### Printers

**Find printers** looks every printer up again and lists the entity found for each part of the card, and the parts not found. Run it after a printer's integration adds or renames entities.

## Known limits

- The camera is a picture fetched again every few seconds, not a video stream. A tap on it opens Home Assistant's own view of the camera.
- Entities are found by their kind and unit first and by name second, in English and a few other languages. A printer whose entities were named in another language may need its pickers set by hand.
- Filament spools, an AMS, skipping objects, jogging and macros are not part of the card. A reading or a button of your own covers single entities of those.
- The card's own words, such as "Layer" and "left", are English.

## Build

Install Python 3, JDK 17 or newer and an Android SDK with a platform and build-tools. Set `ANDROID_HOME` and `JAVA_HOME` as needed.

```sh
python3 tools/gen_templates.py
python3 tools/test.py
python3 tools/build.py
```

`tools/gen_templates.py` writes the templates under `assets/` and the settings and cards in `kiosk-satellite-plugin.json`. Change the generator and run it instead of editing those. `tools/test.py` fails while they are out of date.

The icon is `tools/icon.svg`, rendered with `rsvg-convert -w 256 -h 256 tools/icon.svg -o assets/icon.png`.

### Look at a kiosk from your computer

`tools/kiosk.py` opens a dashboard on a kiosk and takes a screenshot of it, through the kiosk's remote admin API.

```sh
export KS_URL=http://kiosk.local:2324
python3 tools/kiosk.py login
python3 tools/kiosk.py open printer
python3 tools/kiosk.py screenshot shot.jpg
```

## How it works

The card is one template for all three layouts. It reads the printer's entities and calls Home Assistant itself, so it keeps working while the plugin's code does nothing.

The code runs once for each printer. It renders a template in Home Assistant that lists the entities of the printer's device with their device class and unit, asks the entity registry for their translation keys, and works out which entity is the progress, the status and the rest in `Roles.java`. It publishes the answer as card data, which the template reads for every picker left empty.

## License

[Apache-2.0](LICENSE)
