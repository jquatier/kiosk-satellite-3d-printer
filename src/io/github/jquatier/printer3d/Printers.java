// SPDX-License-Identifier: Apache-2.0
package io.github.jquatier.printer3d;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Timer;
import java.util.TimerTask;
import me.jxl.kiosk.plugins.PluginHost;

/**
 * The printers this kiosk's cards name. For each, it asks Home Assistant for the entities of the same device,
 * works out which is which and publishes the answer as the card data {@code printer}, where a card reads it for
 * every picker its user left empty.
 *
 * <p>A lookup has two steps. A template lists the device's entities, and what their IDs, device classes and units
 * tell is published at once, so the card fills in without waiting. The entity registry is then asked for the
 * entities' translation keys, a few at a time, and the answer is published again if they change it.
 *
 * <p>The cards read the entities' states themselves. Nothing here runs while a print does: a printer is looked
 * up once, again when the Find button asks, and again every so often for as long as a lookup fails.
 */
final class Printers {
    /** The card data the templates read as data.printer. */
    static final String DATA_KEY = "printer";
    /** What the key of each card in the manifest starts with, and the setting that names an entity of the printer. */
    static final String CARD_KEY = "printer", SETTING = "printer";
    /** Kiosk Satellite takes ten changes of card data a second. Changes closer together than this wait for the next. */
    static final long PUBLISH_GAP_MS = 150;
    /** A lookup that failed is tried again no sooner than this. */
    static long retryMs = 15_000;
    /** A published map holds 256 entries under keys of up to 64 characters, and a plugin 16 subscriptions. */
    private static final int MAX_PRINTERS = 32, MAX_ID = 64, MAX_ENTITIES = 200, MAX_LOOKUPS = 8;
    /** The registry answers for this many entities at a time, to stay under the 32 KB a result may be. */
    private static final int CHUNK = 8;
    /** The states that count as each kind when the plugin's settings name none. tools/gen_templates.py holds the same. */
    static final String[][] WORDS = {
        {"printing", "wordsPrinting", "printing, running, prepare, preparing, slicing, init, busy, heating, resuming, pausing, cancelling, on"},
        {"paused", "wordsPaused", "pause, paused"},
        {"finished", "wordsFinished", "finish, finished, complete, completed, done"},
        {"failed", "wordsFailed", "failed, error, cancelled, canceled, stopped"},
    };

    /** A lookup on its way: the template's answer, then the registry's a chunk at a time. */
    private static final class Lookup {
        final String printer, key;
        final long started = System.currentTimeMillis();
        String name = "";
        List<Roles.Entity> entities = new ArrayList<>();
        /** The next entity the registry is asked about. */
        int next;

        Lookup(String printer, String key) {
            this.printer = printer;
            this.key = key;
        }
    }

    private final PluginHost host;
    /** What was found for each printer: its roles, its name and its readings. */
    private final Map<String, Map<String, Object>> known = new LinkedHashMap<>();
    /** Lookups that wait for the template's answer, by the key of their subscription. */
    private final Map<String, Lookup> looking = new HashMap<>();
    /** Lookups whose entities are listed and published, and that now ask the registry, by printer. */
    private final Map<String, Lookup> refining = new HashMap<>();
    private Timer retry;
    private final Map<String, Long> failedAt = new HashMap<>();
    private final Map<String, String> errors = new HashMap<>();
    private List<String> printers = new ArrayList<>();
    private Map<String, Object> words = new LinkedHashMap<>();
    private Map<String, Object> published;
    private long publishedAt;
    private int lookups;
    /** The run of the Find button that waits for its report, or null. */
    private String checkRun;
    private boolean checkAwaitsCards;
    private boolean stopped;

    Printers(PluginHost host) {
        this.host = host;
    }

    /** Reads the words for each kind of state from the plugin's settings. */
    synchronized void configure(Map<String, Object> settings) {
        Map<String, Object> read = new LinkedHashMap<>();
        for (String[] kind : WORDS) {
            String text = Ha.text(settings == null ? null : settings.get(kind[1]));
            List<String> list = split(text);
            read.put(kind[0], list.isEmpty() ? split(kind[2]) : list);
        }
        words = read;
        refresh();
    }

    /** Lowercase words from a list written with commas. */
    static List<String> split(String text) {
        List<String> list = new ArrayList<>();
        for (String part : text.split(",")) {
            String word = part.trim().toLowerCase(Locale.ROOT);
            if (!word.isEmpty() && word.length() <= 64 && !list.contains(word) && list.size() < 32) list.add(word);
        }
        return list;
    }

    void start() {
        try {
            host.subscribe("cards.settings");
        } catch (RuntimeException unavailable) {
            // Without it the cards are read once, which is enough until one is set to another printer.
        }
        readCards();
    }

    synchronized void stop() {
        stopped = true;
        if (retry != null) retry.cancel();
        retry = null;
    }

    /** Reads which printers the cards name. Called at the start and whenever a card is added, removed or changed. */
    void readCards() {
        try {
            host.executeCommand("getCardSettings", Collections.emptyMap(), (ok, data, error) -> cards(ok ? data : null));
        } catch (RuntimeException unavailable) {
            cards(null);
        }
    }

    /** Answers the Find button: looks every printer up again and reports what was found for each. */
    synchronized void check(String run) {
        if (stopped || run == null) return;
        checkRun = run;
        checkAwaitsCards = true;
        known.clear();
        refining.clear();
        failedAt.clear();
        errors.clear();
        result(run, "running", "Asking Home Assistant about each printer.");
        readCards();
    }

    private synchronized void cards(Object data) {
        checkAwaitsCards = false;
        if (data != null) {
            List<String> named = new ArrayList<>();
            Object cards = data instanceof Map ? ((Map<?, ?>) data).get("cards") : null;
            // The three cards differ only in their layout, and their keys all start alike.
            if (cards instanceof Map) {
                for (Map.Entry<?, ?> kind : ((Map<?, ?>) cards).entrySet()) {
                    if (!String.valueOf(kind.getKey()).startsWith(CARD_KEY) || !(kind.getValue() instanceof List)) continue;
                    for (Object card : (List<?>) kind.getValue()) {
                        String entity = card instanceof Map ? Ha.text(((Map<?, ?>) card).get(SETTING)) : "";
                        if (Ha.validEntity(entity) && entity.length() <= MAX_ID && !named.contains(entity) && named.size() < MAX_PRINTERS) named.add(entity);
                    }
                }
            }
            printers = named;
        }
        refresh();
    }

    /** Home Assistant answered a subscription of this plugin. */
    synchronized void event(String key, Map<String, Object> payload) {
        Lookup lookup = looking.get(key);
        if (lookup == null || payload == null) return;
        Object type = payload.get("type");
        if ("ended".equals(type)) {
            failed(lookup, "Home Assistant ended the request");
        } else if ("event".equals(type) && payload.get("event") instanceof Map) {
            Map<?, ?> render = (Map<?, ?>) payload.get("event");
            // One answer is all that is wanted. The template is rendered again with every change of a state, and a
            // second answer that was already on its way finds the lookup gone.
            looking.remove(key);
            unsubscribe(key);
            if (render.containsKey("error")) failed(lookup, String.valueOf(render.get("error")));
            else listed(lookup, render.get("result"));
        }
    }

    /** Looks up the printers not yet known and publishes the rest as it stands. */
    private void refresh() {
        if (stopped) return;
        long now = System.currentTimeMillis();
        known.keySet().retainAll(printers);
        refining.keySet().retainAll(printers);
        // A template Home Assistant never answered is given up, to be asked again.
        for (Lookup lookup : new ArrayList<>(looking.values())) {
            if (now - lookup.started <= 2 * retryMs) continue;
            looking.remove(lookup.key);
            unsubscribe(lookup.key);
            failedAt.put(lookup.printer, now - retryMs);
            errors.put(lookup.printer, "no answer");
            log("The lookup of " + lookup.printer + " got no answer");
        }
        boolean waiting = !looking.isEmpty();
        for (String printer : printers) {
            if (known.containsKey(printer) || isLooking(printer)) continue;
            Long failed = failedAt.get(printer);
            if (looking.size() >= MAX_LOOKUPS || (failed != null && now - failed < retryMs)) {
                waiting = true;
                continue;
            }
            lookUp(printer);
            // A lookup refused on the spot is tried again later too.
            if (!known.containsKey(printer) && !isLooking(printer)) waiting = true;
        }
        if (waiting) retryLater();
        publish(looking.isEmpty());
        if (checkRun != null && !checkAwaitsCards && looking.isEmpty() && refining.isEmpty()) {
            String run = checkRun;
            checkRun = null;
            report(run);
        }
    }

    /** Looks again once a failed lookup may be repeated. Home Assistant may have been restarting or out of reach. */
    private void retryLater() {
        if (retry != null || stopped) return;
        Timer timer = new Timer("printer-3d-retry", true);
        retry = timer;
        timer.schedule(new TimerTask() {
            @Override public void run() {
                synchronized (Printers.this) {
                    if (retry != timer) return;
                    retry = null;
                    timer.cancel();
                    refresh();
                }
            }
        }, retryMs + 50);
    }

    private boolean isLooking(String printer) {
        for (Lookup lookup : looking.values()) if (lookup.printer.equals(printer)) return true;
        return false;
    }

    /**
     * The template that lists the printer's device: its name on the first line, then each entity with its device
     * class and unit. The entity ID was checked to hold only letters, digits, underscores and one dot.
     */
    static String template(String printer) {
        return "{% set d = device_id('" + printer + "') %}{% if d %}"
            + "{{ device_attr(d, 'name_by_user') or device_attr(d, 'name') or '' }}\n"
            + "{% for e in device_entities(d) %}{% if state_attr(e, 'friendly_name') is not none %}"
            + "{{ e }}|{{ state_attr(e, 'device_class') or '' }}|{{ state_attr(e, 'unit_of_measurement') or '' }}\n"
            + "{% endif %}{% endfor %}{% endif %}";
    }

    private void lookUp(String printer) {
        Lookup lookup = new Lookup(printer, "printer" + (++lookups));
        Map<String, Object> message = new HashMap<>();
        message.put("type", "render_template");
        message.put("template", template(printer));
        message.put("report_errors", true);
        message.put("timeout", 10);
        looking.put(lookup.key, lookup);
        try {
            host.haSubscribe(lookup.key, message, (ok, data, error) -> {
                if (!ok) refused(lookup, error);
            });
        } catch (RuntimeException unavailable) {
            looking.remove(lookup.key);
            failedAt.put(printer, System.currentTimeMillis());
            errors.put(printer, Ha.text(unavailable.getMessage()));
        }
    }

    private synchronized void refused(Lookup lookup, String error) {
        if (looking.get(lookup.key) == lookup) failed(lookup, error);
    }

    private void failed(Lookup lookup, String error) {
        looking.remove(lookup.key);
        unsubscribe(lookup.key);
        log("The lookup of " + lookup.printer + " failed: " + error);
        failedAt.put(lookup.printer, System.currentTimeMillis());
        errors.put(lookup.printer, error == null ? "" : error);
        refresh();
    }

    private void unsubscribe(String key) {
        try {
            host.haUnsubscribe(key);
        } catch (RuntimeException gone) {
            // The subscription ended on its own, or the host is gone.
        }
    }

    /**
     * The template's answer: the device's name and its entities. What they tell as they are is published at once.
     * The registry is then asked for their translation keys.
     */
    private void listed(Lookup lookup, Object result) {
        String[] lines = String.valueOf(result == null ? "" : result).split("\n");
        lookup.name = lines.length > 0 ? lines[0].trim() : "";
        for (int i = 1; i < lines.length && lookup.entities.size() < MAX_ENTITIES; i++) {
            String[] parts = lines[i].trim().split("\\|", -1);
            if (parts.length >= 3 && Ha.validEntity(parts[0])) lookup.entities.add(new Roles.Entity(parts[0], parts[1], parts[2]));
        }
        failedAt.remove(lookup.printer);
        errors.remove(lookup.printer);
        if (!printers.contains(lookup.printer)) return;
        // An entity that belongs to no device has nothing to ask about. The card still works with its own pickers.
        if (!lookup.entities.isEmpty()) refining.put(lookup.printer, lookup);
        store(lookup);
        refresh();
        if (!lookup.entities.isEmpty()) askRegistry(lookup);
    }

    /** Asks the registry about the next few entities. One request waits at a time: a plugin may have eight. */
    private void askRegistry(Lookup lookup) {
        List<String> ids = new ArrayList<>();
        for (Roles.Entity entity : lookup.entities.subList(lookup.next, Math.min(lookup.next + CHUNK, lookup.entities.size()))) ids.add(entity.id);
        lookup.next += ids.size();
        Map<String, Object> message = new HashMap<>();
        message.put("type", "config/entity_registry/get_entries");
        message.put("entity_ids", ids);
        try {
            host.haCall(message, (ok, data, error) -> entries(lookup, ok ? data : null, error));
        } catch (RuntimeException unavailable) {
            entries(lookup, null, unavailable.getMessage());
        }
    }

    /** One chunk of the registry's answer. Without it the entities are told by their IDs alone, as they already are. */
    private synchronized void entries(Lookup lookup, Object data, String error) {
        if (stopped || refining.get(lookup.printer) != lookup) return;
        if (data instanceof Map) {
            for (Roles.Entity entity : lookup.entities) {
                Object entry = ((Map<?, ?>) data).get(entity.id);
                if (entry instanceof Map) entity.key = Ha.text(((Map<?, ?>) entry).get("translation_key"));
            }
        } else {
            // A Home Assistant without the command, or one that stopped answering: what is published stands.
            log("The entity registry did not answer for " + lookup.printer + ": " + error);
            lookup.next = lookup.entities.size();
        }
        if (lookup.next < lookup.entities.size()) {
            askRegistry(lookup);
            return;
        }
        refining.remove(lookup.printer);
        store(lookup);
        refresh();
    }

    /** Works out which entity is which from what is known so far. */
    private void store(Lookup lookup) {
        Map<String, String> found = Roles.find(lookup.entities);
        Map<String, Object> entry = new LinkedHashMap<>(found);
        entry.put("name", lookup.name.length() > 80 ? lookup.name.substring(0, 80) : lookup.name);
        entry.put("readings", Roles.readings(found));
        known.put(lookup.printer, entry);
    }

    private void log(String message) {
        try {
            host.log(message);
        } catch (RuntimeException gone) {
            // The host is gone.
        }
    }

    /**
     * Publishes the card data if it changed. Answers that arrive together are published together: a change that
     * comes too soon after the last waits, unless nothing more is on its way.
     */
    private void publish(boolean settled) {
        Map<String, Object> data = data();
        if (data.equals(published)) return;
        long now = System.currentTimeMillis();
        if (!settled && now - publishedAt < PUBLISH_GAP_MS) return;
        try {
            host.publishCardData(DATA_KEY, data);
            published = data;
            publishedAt = now;
        } catch (RuntimeException refused) {
            // Too many changes in a second, or a release without card data. The next change publishes again.
        }
    }

    /** What the templates read as data.printer. tools/gen_templates.py names the same fields. */
    synchronized Map<String, Object> data() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("printers", new LinkedHashMap<>(known));
        data.put("words", words);
        return data;
    }

    /** One line for each printer: what was found for it, and what was not. */
    private void report(String run) {
        if (printers.isEmpty()) {
            result(run, "error", "No printer yet. Add a 3D Printer card to a dashboard and pick an entity of the printer under Printer.");
            return;
        }
        StringBuilder lines = new StringBuilder();
        boolean good = true;
        for (String printer : printers) {
            Map<String, Object> entry = known.get(printer);
            String line;
            if (entry == null) {
                String error = errors.get(printer);
                line = "Home Assistant did not answer" + (error == null || error.isEmpty() ? "" : " (" + error + ")");
                good = false;
            } else {
                List<String> found = new ArrayList<>(), missing = new ArrayList<>();
                for (String role : Roles.names()) {
                    String label = role.replace('_', ' ');
                    // The entity itself is named: the card's pickers stay empty for what was found.
                    if (entry.containsKey(role)) found.add(label + " " + entry.get(role));
                    else missing.add(label);
                }
                if (found.isEmpty()) {
                    line = "it belongs to no device, or the device has nothing a printer has. Pick the entities on the card";
                    good = false;
                } else {
                    line = "found " + String.join(", ", found) + (missing.isEmpty() ? "" : ". Not found: " + String.join(", ", missing)) + ".";
                }
                String name = Ha.text(entry.get("name"));
                if (!name.isEmpty()) line = name + ": " + line;
            }
            if (lines.length() > 0) lines.append('\n');
            lines.append(printer).append(": ").append(line);
        }
        result(run, good ? "success" : "error", lines.length() > 3000 ? lines.substring(0, 3000) : lines.toString());
    }

    private void result(String run, String state, String message) {
        try {
            host.setupResult(run, state, message);
        } catch (RuntimeException | LinkageError unavailable) {
            // A release without settings buttons never sends the press either.
        }
    }
}
