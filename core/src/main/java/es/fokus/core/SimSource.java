package es.fokus.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Fuente simulada (para la demostración y para el modo ESP32 sin hardware): valores controlados con algo de ruido. */
public class SimSource {
    /** Gesto simulado para cada ánimo (rasgos ya restada la cara en reposo). */
    public static final Map<String, Map<String, Double>> FACES = new LinkedHashMap<>();

    static {
        FACES.put("calm", Map.of());
        FACES.put("happy", Map.of("smile", 0.4));
        FACES.put("focus", Map.of("bdown", 0.15));
        FACES.put("tense", Map.of("bdown", 0.3, "press", 0.25));
        FACES.put("low", Map.of("frown", 0.22, "binner", 0.15));
        FACES.put("surprise", Map.of("wide", 0.3, "binner", 0.2, "bouter", 0.2));
    }

    public final boolean esp;
    private final Random rng;
    public double d = 64.0;
    public double l = 58.0;
    public double p = 86.0;
    public double yaw = 0.0;
    public double roll = 0.0;
    public boolean away;
    public boolean drowsy;
    public Double sleepSince;
    public List<Double> yawns = new ArrayList<>();
    public List<Double> nods = new ArrayList<>();
    public String mood = "calm";

    public SimSource(boolean esp) {
        this(esp, new Random());
    }

    public SimSource(boolean esp, Random rng) {
        this.esp = esp;
        this.rng = rng;
        normal();
    }

    /** Vuelve a una situación normal: presente, despierto y tranquilo. */
    public void normal() {
        away = false;
        drowsy = false;
        sleepSince = null;
        yawns = new ArrayList<>();
        nods = new ArrayList<>();
        mood = "calm";
    }

    private double j(double v, double a) {
        return v + (rng.nextDouble() - 0.5) * a;
    }

    public Reading read(double now) {
        Map<String, Object> flags = new LinkedHashMap<>();
        if (esp) {
            flags.put("sensors", List.of("HC-SR04", "LDR", "flex"));
        }
        flags.put("simulated", true);
        yawns.removeIf(x -> x <= now - 300);
        nods.removeIf(x -> x <= now - 300);
        double light = Num.round(j(l, 4));
        if (away) {
            flags.put("faceDetected", false);
            return new Reading(null, light, null, false, null, flags);
        }
        Fatigue.Reading fat = null;
        if (!esp) {
            boolean dz = drowsy;
            double closed = sleepSince != null ? now - sleepSince : 0.0;
            fat = new Fatigue.Reading();
            fat.closedFor = closed;
            fat.perclos = sleepSince != null ? Math.min(100.0, 40 + closed * 5) : Math.max(0.0, j(dz ? 20 : 4, 3));
            fat.blinkRate = Num.round(j(dz ? 9 : 15, 3));
            fat.blinkMs = j(dz ? 390 : 170, 30);
            fat.longBlinks = dz ? j(5, 1.5) : Math.max(0.0, j(0.3, 0.4));
            fat.micro = dz ? 2 : 0;
            fat.yawns = yawns.size();
            fat.nods = nods.size();
        }
        double post = Num.clamp(j(p, 5), 0, 100);
        Face.HeadPose head = null;
        Mood.Reading m = null;
        if (!esp) {
            boolean nod = nods.stream().anyMatch(x -> x > now - 2.5);
            double y = j(yaw, 2.5);
            double pitch = j(nod ? 24 : (100 - p) / 4, 2);
            head = new Face.HeadPose(y, pitch, j(roll, 1.5), Math.abs(y + 3), Math.abs(pitch + 8));
            Map<String, Double> face = FACES.getOrDefault(mood, Map.of());
            Map<String, Double> dd = new LinkedHashMap<>();
            for (String k : Mood.FEATURES) {
                dd.put(k, Math.max(0.0, j(face.getOrDefault(k, 0.02), 0.04)));
            }
            m = Mood.Reading.of(Mood.scores(dd));
        }
        return new Reading(j(d, 2.4), light, post, true, fat, flags, head, m);
    }
}
