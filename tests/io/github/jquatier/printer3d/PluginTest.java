// SPDX-License-Identifier: Apache-2.0
package io.github.jquatier.printer3d;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import me.jxl.kiosk.plugins.PluginHost;

/** Checks the lifecycle, the lookups sent to Home Assistant and what is published for the templates, without a device. */
public final class PluginTest {
    static final class Host implements PluginHost {
        /** What the template answers for each printer entity. One without an answer is refused. */
        final Map<String, String> devices = new HashMap<>();
        /** The translation key the registry names for an entity. */
        final Map<String, String> keys = new HashMap<>();
        final List<String> templates = new ArrayList<>();
        final List<String> subscribed = new ArrayList<>(), unsubscribed = new ArrayList<>(), events = new ArrayList<>();
        final List<List<?>> registryCalls = new ArrayList<>();
        final List<String> results = new ArrayList<>();
        /** The cards on the dashboards, by card key. */
        final Map<String, List<Map<String, Object>>> cards = new LinkedHashMap<>();
        PrinterPlugin plugin;
        Map<String, Object> data;
        int published;
        boolean registry = true;
        /** While true the registry's answers wait in held, as they do over a network. */
        boolean hold;
        final List<Runnable> held = new ArrayList<>();
        /** What every template fails with, or null. */
        String templateError;

        @Override public void haSubscribe(String key, Map<String, Object> message, CommandCallback callback) {
            assert "render_template".equals(message.get("type")) : message;
            String template = (String) message.get("template");
            templates.add(template);
            subscribed.add(key);
            String printer = template.substring(template.indexOf("device_id('") + 11, template.indexOf("')"));
            String answer = devices.get(printer);
            if (answer == null) {
                callback.onResult(false, null, "unreachable: Home Assistant did not answer");
                return;
            }
            callback.onResult(true, null, null);
            Map<String, Object> payload = new HashMap<>();
            payload.put("type", "event");
            payload.put("event", templateError != null ? Collections.singletonMap("error", templateError) : Collections.singletonMap("result", answer));
            plugin.onEvent("ks.ha.subscription." + key, payload);
        }

        @Override public void haUnsubscribe(String key) {
            unsubscribed.add(key);
        }

        @Override public void haCall(Map<String, Object> message, CommandCallback callback) {
            assert "config/entity_registry/get_entries".equals(message.get("type")) : message;
            List<?> ids = (List<?>) message.get("entity_ids");
            registryCalls.add(ids);
            if (!registry) {
                callback.onResult(false, null, "unknown_command: Unknown command.");
                return;
            }
            Map<String, Object> entries = new HashMap<>();
            for (Object id : ids) entries.put((String) id, keys.containsKey(id) ? Collections.singletonMap("translation_key", keys.get(id)) : new HashMap<>());
            if (hold) held.add(() -> callback.onResult(true, entries, null));
            else callback.onResult(true, entries, null);
        }

        @Override public void executeCommand(String command, Map<String, Object> arguments, CommandCallback callback) {
            if (!"getCardSettings".equals(command)) throw new IllegalArgumentException(command);
            callback.onResult(true, Collections.singletonMap("cards", cards), null);
        }

        @Override public void publishCardData(String key, Map<String, Object> value) {
            assert "printer".equals(key);
            data = value;
            published++;
        }

        @Override public void subscribe(String event) {
            events.add(event);
        }

        @Override public boolean setupResult(String run, String state, String message) {
            results.add(run + " " + state + " " + message);
            return true;
        }

        @Override public void status(String message, boolean error) {}
        @Override public void showWindow(String title, String message, String button) {}
        @Override public void hideWindow() {}
        @Override public void log(String message) {}

        void card(String key, String printer) {
            Map<String, Object> settings = new HashMap<>();
            if (printer != null) settings.put("printer", printer);
            cards.computeIfAbsent(key, k -> new ArrayList<>()).add(settings);
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> printer(String entity) {
            return (Map<String, Object>) ((Map<String, Object>) data.get("printers")).get(entity);
        }
    }

    static final String A1 = "Bambu A1\nsensor.a1_print_progress||%\nsensor.a1_print_status|enum|\nbutton.a1_pause_printing||\n"
        + "sensor.a1_nozzle_temperature|temperature|°C\nsensor.a1_nozzle_target_temperature|temperature|°C\ncamera.a1_camera||\n"
        + "sensor.a1_wifi||dBm\nsensor.a1_ip||\nsensor.a1_serial||\nsensor.a1_x||\n";

    public static void main(String[] args) throws Exception {
        findsThePrinterOfEachCard();
        wordsComeFromTheSettings();
        survivesWhatHomeAssistantRefuses();
        findButtonReports();
        fillsInBeforeTheRegistryAnswers();
        triesAgainAfterAFailure();
        System.out.println("PluginTest passed");
    }

    static Host started(Host host, Map<String, Object> settings) {
        host.plugin = new PrinterPlugin();
        host.plugin.start(host, settings);
        return host;
    }

    static void findsThePrinterOfEachCard() {
        Host host = new Host();
        host.devices.put("sensor.a1_print_progress", A1);
        host.devices.put("sensor.loose", "");
        host.card("printer", "sensor.a1_print_progress");
        host.card("printer-tile", "sensor.a1_print_progress");
        host.card("printer-compact", "sensor.loose");
        // A card with no printer picked yet, and what a dashboard's author could have typed.
        host.card("printer", null);
        host.card("printer", "sensor.x') %}{{ states | list }}{% set y = ('");
        started(host, new HashMap<>());

        assert host.events.contains("cards.settings") : host.events;
        assert host.templates.size() == 2 : host.templates;
        assert host.templates.get(0).contains("device_id('sensor.a1_print_progress')");
        // Each subscription ends with its first answer.
        assert host.unsubscribed.containsAll(host.subscribed) : host.unsubscribed;
        // Ten entities are asked for in chunks of eight.
        assert host.registryCalls.size() == 2 && host.registryCalls.get(0).size() == 8 && host.registryCalls.get(1).size() == 2 : host.registryCalls;

        Map<String, Object> a1 = host.printer("sensor.a1_print_progress");
        assert "Bambu A1".equals(a1.get("name"));
        assert "sensor.a1_print_progress".equals(a1.get("progress")) && "sensor.a1_print_status".equals(a1.get("status"));
        assert "button.a1_pause_printing".equals(a1.get("pause")) && "camera.a1_camera".equals(a1.get("camera"));
        assert !a1.containsKey("stop") : a1;
        List<?> readings = (List<?>) a1.get("readings");
        assert readings.size() == 1 && "sensor.a1_nozzle_target_temperature".equals(((Map<?, ?>) readings.get(0)).get("target")) : readings;
        // An entity of no device is known, with nothing found, so the card stops waiting for it.
        Map<String, Object> loose = host.printer("sensor.loose");
        assert "".equals(loose.get("name")) && ((List<?>) loose.get("readings")).isEmpty() && !loose.containsKey("progress") : loose;

        // A card set to another printer drops the old one and looks up the new.
        host.cards.clear();
        host.devices.put("sensor.mk4_progress", "MK4\nsensor.mk4_progress||%\n");
        host.card("printer", "sensor.mk4_progress");
        host.plugin.onEvent("ks.cards.settings", new HashMap<>());
        assert host.printer("sensor.a1_print_progress") == null && "MK4".equals(host.printer("sensor.mk4_progress").get("name")) : host.data;
        assert host.templates.size() == 3;

        // The same cards again publish nothing new.
        int published = host.published;
        host.plugin.onEvent("ks.cards.settings", new HashMap<>());
        assert host.published == published && host.templates.size() == 3;

        host.plugin.stop();
        host.plugin.onEvent("ks.cards.settings", new HashMap<>());
        host.plugin.configure(new HashMap<>());
    }

    static void wordsComeFromTheSettings() {
        Host host = started(new Host(), new HashMap<>());
        Map<?, ?> words = (Map<?, ?>) host.data.get("words");
        assert ((List<?>) words.get("printing")).contains("running") && ((List<?>) words.get("paused")).contains("pause") : words;
        assert words.keySet().containsAll(Arrays.asList("printing", "paused", "finished", "failed"));

        Map<String, Object> settings = new HashMap<>();
        settings.put("wordsPrinting", " Druckt, HEIZT ,, druckt");
        settings.put("wordsPaused", "   ");
        host.plugin.configure(settings);
        words = (Map<?, ?>) host.data.get("words");
        assert Arrays.asList("druckt", "heizt").equals(words.get("printing")) : words;
        // An emptied setting falls back on the words the plugin came with.
        assert ((List<?>) words.get("paused")).contains("paused") : words;
    }

    static void survivesWhatHomeAssistantRefuses() {
        // No answer at all: nothing is known and nothing breaks.
        Host host = new Host();
        host.card("printer", "sensor.a1_print_progress");
        started(host, new HashMap<>());
        assert host.printer("sensor.a1_print_progress") == null && host.data.containsKey("words");

        // A Home Assistant without the registry command still finds entities by their IDs.
        host = new Host();
        host.registry = false;
        host.devices.put("sensor.a1_print_progress", A1);
        host.card("printer", "sensor.a1_print_progress");
        started(host, new HashMap<>());
        assert "sensor.a1_print_status".equals(host.printer("sensor.a1_print_progress").get("status")) : host.data;

        // With the registry, a translation key finds what the ID does not tell.
        host = new Host();
        host.devices.put("sensor.d_x", "Drucker\nsensor.d_fortschritt_x||%\nsensor.d_y|enum|\n");
        host.keys.put("sensor.d_y", "print_status");
        host.card("printer", "sensor.d_x");
        started(host, new HashMap<>());
        assert "sensor.d_y".equals(host.printer("sensor.d_x").get("status")) && "sensor.d_fortschritt_x".equals(host.printer("sensor.d_x").get("progress")) : host.data;

        // A template that fails is a failure, not an empty printer.
        host = new Host();
        host.devices.put("sensor.bad", "");
        host.templateError = "UndefinedError: 'd' is undefined";
        host.card("printer", "sensor.bad");
        started(host, new HashMap<>());
        assert host.printer("sensor.bad") == null : host.data;
    }

    static void findButtonReports() {
        Host host = new Host();
        host.devices.put("sensor.a1_print_progress", A1);
        host.card("printer", "sensor.a1_print_progress");
        host.card("printer", "sensor.gone");
        started(host, new HashMap<>());
        int lookups = host.templates.size();

        Map<String, Object> press = new HashMap<>();
        press.put("id", "findPrinters");
        press.put("run", "run1");
        host.plugin.onEvent("settings.button", press);
        // Every printer is looked up again, the one that failed a moment ago included.
        assert host.templates.size() == lookups + 2 : host.templates.size();
        assert host.results.get(0).startsWith("run1 running") : host.results;
        String report = host.results.get(host.results.size() - 1);
        assert report.startsWith("run1 error") : report;
        assert report.contains("sensor.a1_print_progress: Bambu A1: found progress sensor.a1_print_progress, status sensor.a1_print_status") && report.contains("Not found:") : report;
        assert report.contains("sensor.gone: Home Assistant did not answer (unreachable") : report;

        Host empty = started(new Host(), new HashMap<>());
        press.put("run", "run2");
        empty.plugin.onEvent("settings.button", press);
        assert empty.results.get(empty.results.size() - 1).startsWith("run2 error No printer yet") : empty.results;
    }

    /** The card must not wait for the registry: what the entity IDs tell is published as soon as they are listed. */
    static void fillsInBeforeTheRegistryAnswers() {
        Host host = new Host();
        host.hold = true;
        host.devices.put("sensor.d_x", "Drucker\nsensor.d_print_progress||%\nsensor.d_y|enum|\n" + A1.substring(A1.indexOf('\n') + 1));
        host.keys.put("sensor.d_y", "print_status");
        host.card("printer", "sensor.d_x");
        started(host, new HashMap<>());

        // Listed, and one request to the registry waits. Nothing has answered, and the card already has its entities.
        assert host.registryCalls.size() == 1 && host.held.size() == 1 : host.registryCalls;
        assert "sensor.d_print_progress".equals(host.printer("sensor.d_x").get("progress")) : host.data;
        assert "sensor.a1_print_status".equals(host.printer("sensor.d_x").get("status")) : host.data;

        // A second answer of the template, on its way before the subscription ended, changes nothing.
        Map<String, Object> again = new HashMap<>();
        again.put("type", "event");
        again.put("event", Collections.singletonMap("result", "Other\nsensor.other_progress||%\n"));
        host.plugin.onEvent("ks.ha.subscription." + host.subscribed.get(0), again);
        assert "Drucker".equals(host.printer("sensor.d_x").get("name")) && host.registryCalls.size() == 1;

        // The registry is asked one chunk at a time, and its translation keys then decide.
        host.held.remove(0).run();
        assert host.registryCalls.size() == 2 && host.held.size() == 1 : host.registryCalls;
        host.held.remove(0).run();
        assert host.held.isEmpty();
        assert "sensor.d_y".equals(host.printer("sensor.d_x").get("status")) : host.data;

        // An answer that arrives after the plugin stopped is dropped.
        Host late = new Host();
        late.hold = true;
        late.devices.put("sensor.a1_print_progress", A1);
        late.card("printer", "sensor.a1_print_progress");
        started(late, new HashMap<>());
        int published = late.published;
        late.plugin.stop();
        late.held.remove(0).run();
        assert late.published == published && late.held.isEmpty();
    }

    /** A lookup Home Assistant refused is repeated by itself, without a card having to change. */
    static void triesAgainAfterAFailure() throws InterruptedException {
        long before = Printers.retryMs;
        Printers.retryMs = 40;
        try {
            Host host = new Host();
            host.card("printer", "sensor.a1_print_progress");
            started(host, new HashMap<>());
            assert host.printer("sensor.a1_print_progress") == null && host.templates.size() == 1;
            // Home Assistant comes back.
            synchronized (host) { host.devices.put("sensor.a1_print_progress", A1); }
            for (int i = 0; i < 100 && host.published < 2; i++) Thread.sleep(20);
            assert "Bambu A1".equals(host.printer("sensor.a1_print_progress").get("name")) : host.data;
            int lookups = host.templates.size();
            Thread.sleep(200);
            // Once it is found nothing more is asked.
            assert host.templates.size() == lookups : host.templates.size();
            host.plugin.stop();
        } finally {
            Printers.retryMs = before;
        }
    }
}
