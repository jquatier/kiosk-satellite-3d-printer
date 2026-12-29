// SPDX-License-Identifier: Apache-2.0
package io.github.jquatier.printer3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Checks which entity of a printer is taken for what, for the integrations the card names and a translated one. */
public final class RolesTest {
    static List<Roles.Entity> entities(String... rows) {
        List<Roles.Entity> list = new ArrayList<>();
        for (String row : rows) {
            String[] parts = row.split("\\|", -1);
            Roles.Entity entity = new Roles.Entity(parts[0], parts[1], parts[2]);
            if (parts.length > 3) entity.key = parts[3];
            list.add(entity);
        }
        return list;
    }

    static void expect(Map<String, String> found, String role, String entity) {
        assert String.valueOf(entity).equals(String.valueOf(found.get(role))) : role + " is " + found.get(role) + ", not " + entity;
    }

    public static void main(String[] args) {
        bambu();
        octoprint();
        moonraker();
        translated();
        nothingToFind();
        System.out.println("RolesTest passed");
    }

    /** A Bambu Lab A1 as the ha-bambulab integration lists it, with the entities that could be mistaken for others. */
    static void bambu() {
        Map<String, String> found = Roles.find(entities(
            "sensor.bambu_a1_active_tray||", "sensor.bambu_a1_bed_target_temperature|temperature|°F", "sensor.bambu_a1_bed_temperature|temperature|°F",
            "camera.bambu_a1_camera||", "light.bambu_a1_chamber_light||", "sensor.bambu_a1_cooling_fan_speed||%", "image.bambu_a1_cover_image||",
            "sensor.bambu_a1_current_layer||", "sensor.bambu_a1_end_time|timestamp|", "button.bambu_a1_force_refresh_data||",
            "sensor.bambu_a1_nozzle_size|distance|in", "sensor.bambu_a1_nozzle_target_temperature|temperature|°F",
            "sensor.bambu_a1_nozzle_temperature|temperature|°F", "sensor.bambu_a1_nozzle_type||", "button.bambu_a1_pause_printing||",
            "sensor.bambu_a1_print_bed_type||", "sensor.bambu_a1_print_progress||%", "sensor.bambu_a1_print_status|enum|",
            "sensor.bambu_a1_remaining_time|duration|min", "button.bambu_a1_resume_printing||", "sensor.bambu_a1_speed_profile|enum|",
            "sensor.bambu_a1_start_time|timestamp|", "button.bambu_a1_stop_printing||", "sensor.bambu_a1_total_layer_count||",
            "sensor.bambu_a1_total_usage|duration|h", "number.bambu_a1_bed_target_temperature|temperature|°F",
            "number.bambu_a1_nozzle_target_temperature|temperature|°F", "image.bambu_a1_pick_image||", "sensor.bambu_a1_sd_card_status|enum|",
            "sensor.bambu_a1_model_download||%", "sensor.bambu_a1_current_stage|enum|", "sensor.bambu_a1_gcode_filename||",
            "sensor.bambu_a1_gcode_file_downloaded||", "sensor.bambu_a1_task_name||", "sensor.bambu_a1_print_type|enum|",
            "sensor.bambu_a1_heatbreak_fan_speed||%", "binary_sensor.bambu_a1_extruder_filament_state||"));
        expect(found, "progress", "sensor.bambu_a1_print_progress");
        expect(found, "status", "sensor.bambu_a1_print_status");
        expect(found, "job", "sensor.bambu_a1_task_name");
        expect(found, "remaining", "sensor.bambu_a1_remaining_time");
        expect(found, "finish", "sensor.bambu_a1_end_time");
        expect(found, "layer", "sensor.bambu_a1_current_layer");
        expect(found, "layers", "sensor.bambu_a1_total_layer_count");
        expect(found, "camera", "camera.bambu_a1_camera");
        expect(found, "cover", "image.bambu_a1_cover_image");
        expect(found, "pause", "button.bambu_a1_pause_printing");
        expect(found, "resume", "button.bambu_a1_resume_printing");
        expect(found, "stop", "button.bambu_a1_stop_printing");
        expect(found, "light", "light.bambu_a1_chamber_light");
        expect(found, "nozzle", "sensor.bambu_a1_nozzle_temperature");
        // The sensor is shown rather than the number that sets it.
        expect(found, "nozzle_target", "sensor.bambu_a1_nozzle_target_temperature");
        expect(found, "bed", "sensor.bambu_a1_bed_temperature");
        expect(found, "bed_target", "sensor.bambu_a1_bed_target_temperature");
        expect(found, "chamber", null);

        List<Map<String, Object>> readings = Roles.readings(found);
        assert readings.size() == 2 : readings;
        assert "Nozzle".equals(readings.get(0).get("label")) && "sensor.bambu_a1_nozzle_temperature".equals(readings.get(0).get("entity"));
        assert "sensor.bambu_a1_bed_target_temperature".equals(readings.get(1).get("target"));
        for (String field : new String[] {"label", "icon", "entity", "target"}) assert readings.get(0).containsKey(field) : field;
    }

    /** Home Assistant's OctoPrint integration, which has no pause button of its own kind but names its sensors plainly. */
    static void octoprint() {
        Map<String, String> found = Roles.find(entities(
            "sensor.octoprint_current_state||", "sensor.octoprint_job_percentage||%", "sensor.octoprint_estimated_finish_time|timestamp|",
            "sensor.octoprint_start_time|timestamp|", "sensor.octoprint_actual_tool0_temp|temperature|°C",
            "sensor.octoprint_target_tool0_temp|temperature|°C", "sensor.octoprint_actual_bed_temp|temperature|°C",
            "sensor.octoprint_target_bed_temp|temperature|°C", "sensor.octoprint_current_file||", "sensor.octoprint_current_file_size||MB",
            "binary_sensor.octoprint_printing||", "binary_sensor.octoprint_printing_error||", "button.octoprint_pause_job||",
            "button.octoprint_resume_job||", "button.octoprint_stop_job||", "camera.octoprint_camera||",
            "button.octoprint_reboot_system||", "button.octoprint_shutdown_system||"));
        expect(found, "progress", "sensor.octoprint_job_percentage");
        expect(found, "status", "sensor.octoprint_current_state");
        expect(found, "job", "sensor.octoprint_current_file");
        expect(found, "finish", "sensor.octoprint_estimated_finish_time");
        expect(found, "remaining", null);
        expect(found, "nozzle", "sensor.octoprint_actual_tool0_temp");
        expect(found, "nozzle_target", "sensor.octoprint_target_tool0_temp");
        expect(found, "bed", "sensor.octoprint_actual_bed_temp");
        expect(found, "bed_target", "sensor.octoprint_target_bed_temp");
        expect(found, "pause", "button.octoprint_pause_job");
        expect(found, "stop", "button.octoprint_stop_job");
        expect(found, "camera", "camera.octoprint_camera");
    }

    /** A Klipper printer through the Moonraker integration: time left in hours, a thumbnail camera and an emergency stop. */
    static void moonraker() {
        Map<String, String> found = Roles.find(entities(
            "sensor.voron_current_print_state||", "sensor.voron_printer_state||", "sensor.voron_progress||%", "sensor.voron_filename||",
            "sensor.voron_print_time_left|duration|h", "sensor.voron_print_eta|timestamp|", "sensor.voron_print_duration|duration|min",
            "sensor.voron_current_layer||", "sensor.voron_total_layer||", "sensor.voron_extruder_temperature|temperature|°C",
            "sensor.voron_extruder_target|temperature|°C", "number.voron_extruder_target|temperature|°C",
            "sensor.voron_bed_temperature|temperature|°C", "sensor.voron_bed_target|temperature|°C", "sensor.voron_chamber_temp|temperature|°C",
            "camera.voron_thumbnail||", "camera.voron_webcam||", "button.voron_pause_print||", "button.voron_resume_print||",
            "button.voron_cancel_print||", "button.voron_emergency_stop||", "button.voron_firmware_restart||"));
        expect(found, "progress", "sensor.voron_progress");
        expect(found, "status", "sensor.voron_current_print_state");
        expect(found, "job", "sensor.voron_filename");
        expect(found, "remaining", "sensor.voron_print_time_left");
        expect(found, "finish", "sensor.voron_print_eta");
        expect(found, "layer", "sensor.voron_current_layer");
        expect(found, "layers", "sensor.voron_total_layer");
        expect(found, "camera", "camera.voron_webcam");
        expect(found, "cover", "camera.voron_thumbnail");
        // Never the emergency stop, which halts the firmware.
        expect(found, "stop", "button.voron_cancel_print");
        expect(found, "nozzle", "sensor.voron_extruder_temperature");
        expect(found, "nozzle_target", "sensor.voron_extruder_target");
        expect(found, "chamber", "sensor.voron_chamber_temp");
        assert Roles.readings(found).size() == 3;
    }

    /** Entity IDs made in German tell little. The translation keys Home Assistant's registry names still do. */
    static void translated() {
        Map<String, String> found = Roles.find(entities(
            "sensor.drucker_druckfortschritt||%|print_progress", "sensor.drucker_aktueller_status|enum||print_status",
            "sensor.drucker_verbleibende_zeit|duration|min|remaining_time", "sensor.drucker_dusentemperatur|temperature|°C|nozzle_temp",
            "sensor.drucker_solltemperatur_der_duse|temperature|°C|target_nozzle_temp", "sensor.drucker_druckbetttemperatur|temperature|°C|bed_temp",
            "button.drucker_druck_anhalten|||pause", "button.drucker_druck_fortsetzen|||resume", "button.drucker_druck_beenden|||stop",
            "sensor.drucker_luftfeuchtigkeit|humidity|%|humidity"));
        expect(found, "progress", "sensor.drucker_druckfortschritt");
        expect(found, "status", "sensor.drucker_aktueller_status");
        expect(found, "remaining", "sensor.drucker_verbleibende_zeit");
        expect(found, "nozzle", "sensor.drucker_dusentemperatur");
        expect(found, "nozzle_target", "sensor.drucker_solltemperatur_der_duse");
        expect(found, "bed", "sensor.drucker_druckbetttemperatur");
        expect(found, "pause", "button.drucker_druck_anhalten");
        expect(found, "resume", "button.drucker_druck_fortsetzen");
        expect(found, "stop", "button.drucker_druck_beenden");
    }

    /** A device that is no printer gives nothing rather than a guess. */
    static void nothingToFind() {
        Map<String, String> found = Roles.find(entities(
            "sensor.plug_power|power|W", "sensor.plug_energy|energy|kWh", "switch.plug||", "sensor.plug_signal|signal_strength|%",
            "sensor.plug_battery|battery|%", "binary_sensor.plug_update|update|"));
        assert found.isEmpty() : found;
        assert Roles.find(new ArrayList<>()).isEmpty();
    }
}
