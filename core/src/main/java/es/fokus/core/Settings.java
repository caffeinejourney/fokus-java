package es.fokus.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Ajustes del usuario. Se guardan como JSON con los mismos nombres que la versión Python. */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Settings {
    @JsonProperty("min_dist") public double minDist = 60;
    @JsonProperty("min_light") public double minLight = 35;
    @JsonProperty("pos_min") public double posMin = 70;
    @JsonProperty("pomo_min") public int pomoMin = 25;
    @JsonProperty("break_min") public int breakMin = 5;
    @JsonProperty("persist_s") public int persistS = 10;
    @JsonProperty("cooldown_s") public int cooldownS = 60;
    @JsonProperty("sleep_s") public double sleepS = 2;
    @JsonProperty("fat_max") public double fatMax = 60;
    @JsonProperty("away_s") public int awayS = 30;
    @JsonProperty("head_max") public double headMax = 25;
    public String sens = "normal";
    public boolean welcomed = false;
    public boolean alerts = true;
    public boolean sound = true;
    public String source = "sim";
    @JsonProperty("camera_index") public int cameraIndex = 0;

    /** Sensibilidad de los avisos: espera, repetición, nivel de cansancio y ojos cerrados. */
    public record Sensitivity(int persistS, int cooldownS, double fatMax, double sleepS) {
    }

    public static final Map<String, Sensitivity> SENS = new LinkedHashMap<>();
    public static final Map<String, String> SENS_NOTES = new LinkedHashMap<>();

    static {
        SENS.put("suave", new Sensitivity(20, 120, 70, 3));
        SENS.put("normal", new Sensitivity(10, 60, 60, 2));
        SENS.put("estricta", new Sensitivity(5, 30, 50, 1.5));
        SENS_NOTES.put("suave", "Avisa cuando un problema dura 20 s y repite como mucho cada 2 minutos.");
        SENS_NOTES.put("normal", "Avisa cuando un problema dura 10 s y repite como mucho cada minuto. Recomendado.");
        SENS_NOTES.put("estricta", "Avisa a los 5 s y repite cada 30 s. Útil para corregir un hábito concreto.");
        SENS_NOTES.put("custom", "Has cambiado valores en Opciones avanzadas.");
    }

    /** Bloques de concentración + descanso, en minutos. */
    public static final List<int[]> POMOS = List.of(new int[]{25, 5}, new int[]{50, 10}, new int[]{90, 15});

    public static final Map<String, String> SOURCE_MODES = Map.of("cam", "WEBCAM", "sim", "SIMULATED", "esp", "ESP32");
    public static final Map<String, String> SOURCE_TITLES = Map.of(
            "cam", "Con mi cámara", "sim", "Modo demostración", "esp", "Sensores ESP32");
    public static final Map<String, String> SOURCE_HELP = Map.of(
            "cam", "Recomendado. Mide distancia, luz, postura, cabeza, cansancio y ánimo con la webcam.",
            "sim", "Sin cámara. Simulas situaciones para ver cómo funciona.",
            "esp", "Distancia, luz y postura con sensores (aquí, simulados). No ve la cabeza ni los ojos.");
    public static final Map<String, String> SOURCE_SHORT = Map.of(
            "WEBCAM", "Cámara", "SIMULATED", "Demostración", "ESP32", "Sensores");

    public void applySensitivity(String key) {
        Sensitivity s = SENS.get(key);
        persistS = s.persistS();
        cooldownS = s.cooldownS();
        fatMax = s.fatMax();
        sleepS = s.sleepS();
        sens = key;
    }

    /** Vuelve a los valores recomendados conservando la fuente, la cámara y si ya vio la bienvenida. */
    public void resetKeeping() {
        Settings d = new Settings();
        d.source = source;
        d.cameraIndex = cameraIndex;
        d.welcomed = welcomed;
        copyFrom(d);
    }

    public void copyFrom(Settings o) {
        minDist = o.minDist;
        minLight = o.minLight;
        posMin = o.posMin;
        pomoMin = o.pomoMin;
        breakMin = o.breakMin;
        persistS = o.persistS;
        cooldownS = o.cooldownS;
        sleepS = o.sleepS;
        fatMax = o.fatMax;
        awayS = o.awayS;
        headMax = o.headMax;
        sens = o.sens;
        welcomed = o.welcomed;
        alerts = o.alerts;
        sound = o.sound;
        source = o.source;
        cameraIndex = o.cameraIndex;
    }
}
