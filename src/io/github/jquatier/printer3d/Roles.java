// SPDX-License-Identifier: Apache-2.0
package io.github.jquatier.printer3d;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Works out which of a printer's entities is its progress, its status, its camera and the rest, so a card needs
 * only one entity of the printer to fill in the others.
 *
 * <p>An entity is told by what it is before what it is called: its domain, its device class and its unit narrow
 * the choice, and a word then picks among what is left. The word is looked for in the entity's translation key
 * first, which is the same in every language, and in its ID second, which is written in the language Home
 * Assistant ran in when the entity was made. The words cover the Bambu Lab, OctoPrint, Moonraker and PrusaLink
 * integrations and a few languages. Whatever this gets wrong, the card's own pickers put right.
 */
final class Roles {
    private Roles() {}

    /** One entity of the printer's device. */
    static final class Entity {
        final String id, deviceClass, unit;
        /** The entity's translation key, or empty text when Home Assistant named none. */
        String key = "";

        Entity(String id, String deviceClass, String unit) {
            this.id = id;
            this.deviceClass = deviceClass == null ? "" : deviceClass;
            this.unit = unit == null ? "" : unit;
        }
    }

    private static final class Rule {
        final String role;
        final List<String> domains, words, also, not;
        /** The device class the entity must have, "" for none at all, or null for any. */
        final String deviceClass;
        /** The units the entity may have, with "" for none. Null takes any. */
        final List<String> units;

        Rule(String role, String domains, String deviceClass, String units, String words, String also, String not) {
            this.role = role;
            this.domains = list(domains);
            this.deviceClass = deviceClass;
            this.units = units == null ? null : Arrays.asList(units.split(",", -1));
            this.words = list(words);
            this.also = list(also);
            this.not = list(not);
        }

        private static List<String> list(String words) {
            return words == null || words.isEmpty() ? new ArrayList<>() : Arrays.asList(words.split(","));
        }
    }

    private static final String TIME_UNITS = "min,h,s,d";
    private static final String NOZZLE = "nozzle,hotend,hot_end,extruder,tool_0,tool0,duese";
    private static final String BED = "heatbed,bed,druckbett,heizbett";
    private static final String TARGET = "target,soll,ziel,cible,doel";

    /** The roles in the order they are published. Each rule's words are tried in order, the first that matches wins. */
    private static final Rule[] RULES = {
        new Rule("progress", "sensor", null, "%",
            "print_progress,job_percentage,progress,percent_complete,percentage,fortschritt,voortgang,progression,progreso", null,
            "download,ams,humidity,fan,battery"),
        new Rule("status", "sensor", null, "",
            "print_status,print_state,current_print_state,current_state,printer_state,printer_status,job_state,druckstatus,status,state,zustand", null,
            "ams,sd_card,filament,speed,door,wifi,wi_fi,mqtt,firmware,update,stage,tray,spool"),
        new Rule("job", "sensor", null, "",
            "task_name,job_name,print_name,filename,file_name,gcode_file,current_file,dateiname,file", null,
            "downloaded,size,path"),
        new Rule("remaining", "sensor", null, TIME_UNITS,
            "remaining_time,time_remaining,time_left,print_time_left,remaining,restzeit,verbleibend,resterend,restant", null,
            "filament,length,weight"),
        new Rule("finish", "sensor", "timestamp", null,
            "end_time,finish_time,estimated_finish,print_finish,print_eta,finish,eta,endzeit,ende", null,
            "start"),
        new Rule("layer", "sensor", null, "",
            "current_layer,layer_current,aktuelle_schicht,layer,schicht", null,
            "total,count,height,max"),
        new Rule("layers", "sensor", null, "",
            "total_layer,layer_count,total_layers,layers_total,max_layer,gesamtschicht", null, null),
        new Rule("camera", "camera", null, null, "", null, "thumbnail,cover,preview"),
        new Rule("cover", "image,camera", null, null, "cover,thumbnail,preview,titelbild,vorschau", null, null),
        new Rule("pause", "button", null, null, "pause,pausieren", null, null),
        new Rule("resume", "button", null, null, "resume,fortsetzen,continue,hervatten,reprendre", null, null),
        new Rule("stop", "button", null, null, "stop,cancel,abort,abbrechen,annuler", null, "emergency,firmware,restart,klipper"),
        new Rule("light", "light", null, null, "", null, "logo,status"),
        new Rule("nozzle", "sensor", "temperature", null, NOZZLE, null, TARGET + ",bed,chamber,ams"),
        new Rule("nozzle_target", "sensor,number", null, null, NOZZLE, TARGET, "bed,chamber,ams"),
        new Rule("bed", "sensor", "temperature", null, BED, null, TARGET + ",chamber,ams,type"),
        new Rule("bed_target", "sensor,number", null, null, BED, TARGET, "chamber,ams,type"),
        new Rule("chamber", "sensor", "temperature", null, "chamber,enclosure,bauraum", null, TARGET + ",ams"),
    };

    /** What the temperature readings are called on the card, with their icons. */
    private static final String[][] READINGS = {
        {"nozzle", "Nozzle", "mdi:printer-3d-nozzle-heat-outline"},
        {"bed", "Bed", "mdi:radiator"},
        {"chamber", "Chamber", "mdi:thermometer"},
    };

    /** Every role's name, for reports. */
    static List<String> names() {
        List<String> names = new ArrayList<>();
        for (Rule rule : RULES) names.add(rule.role);
        return names;
    }

    /** Each role with the entity found for it. A role nothing was found for is left out. */
    static Map<String, String> find(List<Entity> entities) {
        Map<String, String> found = new LinkedHashMap<>();
        for (Rule rule : RULES) {
            Entity best = null;
            long bestScore = Long.MAX_VALUE;
            for (Entity entity : entities) {
                long score = score(rule, entity);
                if (score < bestScore) {
                    best = entity;
                    bestScore = score;
                }
            }
            if (best != null) found.put(rule.role, best.id);
        }
        return found;
    }

    /**
     * The readings a card shows when its own list is empty: each temperature found with its target, as the rows
     * of the card's Readings setting.
     */
    static List<Map<String, Object>> readings(Map<String, String> found) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (String[] reading : READINGS) {
            String entity = found.get(reading[0]);
            if (entity == null) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("label", reading[1]);
            row.put("icon", reading[2]);
            row.put("entity", entity);
            row.put("target", found.containsKey(reading[0] + "_target") ? found.get(reading[0] + "_target") : "");
            rows.add(row);
        }
        return rows;
    }

    /** How well an entity fits a rule, lower being better, or Long.MAX_VALUE when it does not fit. */
    private static long score(Rule rule, Entity entity) {
        int domainAt = rule.domains.indexOf(Ha.domain(entity.id));
        if (domainAt < 0) return Long.MAX_VALUE;
        if (rule.deviceClass != null && !rule.deviceClass.equals(entity.deviceClass)) return Long.MAX_VALUE;
        if (rule.units != null && !rule.units.contains(entity.unit)) return Long.MAX_VALUE;
        String id = Ha.objectId(entity.id), key = entity.key.toLowerCase(Locale.ROOT);
        for (String word : rule.not) if (id.contains(word) || key.contains(word)) return Long.MAX_VALUE;
        if (!rule.also.isEmpty() && !any(rule.also, id) && !any(rule.also, key)) return Long.MAX_VALUE;
        // A rule without words takes any entity that passed the checks above.
        int wordAt = rule.words.isEmpty() ? 0 : -1;
        boolean byKey = false;
        for (int i = 0; i < rule.words.size() && wordAt < 0; i++) {
            String word = rule.words.get(i);
            if (!key.isEmpty() && key.contains(word)) {
                wordAt = i;
                byKey = true;
            } else if (id.contains(word)) {
                wordAt = i;
            }
        }
        if (wordAt < 0) return Long.MAX_VALUE;
        // The earlier word first, then a match on the translation key, the rule's first domain and the shorter ID.
        return ((wordAt * 2L + (byKey ? 0 : 1)) * 8 + domainAt) * 1024 + Math.min(id.length(), 1023);
    }

    private static boolean any(List<String> words, String text) {
        for (String word : words) if (text.contains(word)) return true;
        return false;
    }
}
