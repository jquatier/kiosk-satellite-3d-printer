// SPDX-License-Identifier: Apache-2.0
package io.github.jquatier.printer3d;

import java.util.Map;
import me.jxl.kiosk.plugins.KioskPlugin;
import me.jxl.kiosk.plugins.PluginHost;

/**
 * 3D Printer: a native dashboard card for a 3D printer of any make, from the entities its Home Assistant
 * integration brings.
 *
 * <p>The card is a template that reads the printer's entities and calls Home Assistant itself. This code only
 * saves its user the pickers: given one entity of the printer, it finds the others on the same device.
 */
public final class PrinterPlugin implements KioskPlugin {
    private static final String SUBSCRIPTION = "ks.ha.subscription.";

    private Printers printers;

    @Override public void start(PluginHost host, Map<String, Object> settings) {
        Printers found = new Printers(host);
        printers = found;
        found.configure(settings);
        found.start();
    }

    @Override public void configure(Map<String, Object> settings) {
        if (printers != null) printers.configure(settings);
    }

    /** The plugin has no commands: the card's buttons call Home Assistant themselves. */
    @Override public void execute(String command, Map<String, Object> arguments) {}

    @Override public void onEvent(String event, Map<String, Object> payload) {
        if (printers == null || event == null) return;
        if ("ks.cards.settings".equals(event)) {
            printers.readCards();
        } else if ("settings.button".equals(event)) {
            if (payload != null && "findPrinters".equals(payload.get("id")) && payload.get("run") instanceof String) printers.check((String) payload.get("run"));
        } else if (event.startsWith(SUBSCRIPTION)) {
            printers.event(event.substring(SUBSCRIPTION.length()), payload);
        }
    }

    @Override public void stop() {
        if (printers != null) printers.stop();
        printers = null;
    }
}
