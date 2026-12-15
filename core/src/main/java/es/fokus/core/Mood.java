package es.fokus.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Estado de ánimo aproximado a partir de la expresión de la cara (blendshapes de MediaPipe).
 *
 * <p>No es un diagnóstico: lee gestos (sonrisa, ceño, labios apretados, comisuras hacia abajo,
 * cejas levantadas) comparados con tu cara en reposo, y los suaviza durante unos segundos.
 * La misma lógica está en la web para que todas las versiones digan lo mismo.
 */
public final class Mood {
    private Mood() {
    }

    /** Nombre y explicación corta de cada ánimo. */
    public record Info(String name, String text) {
    }

    public static final Map<String, Info> MOODS = new LinkedHashMap<>();
    public static final List<String> MOOD_ORDER = List.of("happy", "calm", "focus", "tense", "low", "surprise");
    public static final Map<String, String> MOOD_COLORS = new LinkedHashMap<>();

    static {
        MOODS.put("happy", new Info("Contento", "Sonríes: se te ve de buen humor."));
        MOODS.put("calm", new Info("Tranquilo", "Expresión relajada, sin gestos de tensión."));
        MOODS.put("focus", new Info("Concentrado", "Frunces un poco el ceño, como cuando te concentras."));
        MOODS.put("tense", new Info("Tenso",
                "Ceño fruncido y labios apretados. Suelta los hombros y respira hondo."));
        MOODS.put("low", new Info("Desanimado",
                "Comisuras hacia abajo y cejas caídas. Una pausa corta puede ayudar."));
        MOODS.put("surprise", new Info("Sorprendido", "Cejas arriba y ojos muy abiertos."));
        MOOD_COLORS.put("happy", "#0c8f86");
        MOOD_COLORS.put("calm", "#7fb8d6");
        MOOD_COLORS.put("focus", "#2a4a68");
        MOOD_COLORS.put("tense", "#d0607a");
        MOOD_COLORS.put("low", "#6a4cc0");
        MOOD_COLORS.put("surprise", "#b86e0b");
    }

    public static final List<String> FEATURES =
            List.of("smile", "frown", "bdown", "binner", "bouter", "press", "sneer", "wide");
    public static final double CAL_S = 10;     // segundos para aprender tu cara en reposo
    public static final int CAL_MIN = 30;      // fotogramas mínimos para la referencia
    public static final double ALPHA = 0.08;   // suavizado por fotograma
    public static final double MIN_SCORE = 0.35; // por debajo, «Tranquilo»
    public static final int HOLD_TICKS = 3;    // lecturas que una emoción nueva debe mantenerse

    private static double get(Map<String, ? extends Number> m, String k) {
        Number v = m.get(k);
        return v == null ? 0.0 : v.doubleValue();
    }

    private static double avg(Map<String, ? extends Number> m, String a, String b) {
        return (get(m, a) + get(m, b)) / 2;
    }

    /** Rasgos del gesto (0-1) a partir de los blendshapes, o null si no hay blendshapes. */
    public static Map<String, Double> features(Map<String, ? extends Number> blend) {
        if (blend == null || !blend.containsKey("mouthSmileLeft")) {
            return null;
        }
        Map<String, Double> f = new LinkedHashMap<>();
        f.put("smile", avg(blend, "mouthSmileLeft", "mouthSmileRight"));
        f.put("frown", avg(blend, "mouthFrownLeft", "mouthFrownRight"));
        f.put("bdown", avg(blend, "browDownLeft", "browDownRight"));
        f.put("binner", get(blend, "browInnerUp"));
        f.put("bouter", avg(blend, "browOuterUpLeft", "browOuterUpRight"));
        f.put("press", avg(blend, "mouthPressLeft", "mouthPressRight"));
        f.put("sneer", avg(blend, "noseSneerLeft", "noseSneerRight"));
        f.put("wide", avg(blend, "eyeWideLeft", "eyeWideRight"));
        return f;
    }

    /** Intensidad (0-1) de cada emoción a partir de los rasgos ya restada tu cara en reposo. */
    public static Map<String, Double> scores(Map<String, Double> d) {
        double happy = Num.clamp01(get(d, "smile") / 0.30);
        double tense = Num.clamp01((get(d, "bdown") + 0.8 * get(d, "press") + get(d, "sneer")) / 0.40);
        double focus = Num.clamp01(get(d, "bdown") / 0.15) * (1 - tense);
        double low = Num.clamp01((get(d, "frown") + 0.6 * get(d, "binner")) / 0.25) * (1 - happy);
        double surprise = Num.clamp01((get(d, "wide") + 0.6 * get(d, "binner") + 0.6 * get(d, "bouter")) / 0.40)
                * (1 - tense);
        Map<String, Double> sc = new LinkedHashMap<>();
        sc.put("happy", happy);
        sc.put("focus", focus);
        sc.put("tense", tense);
        sc.put("low", low);
        sc.put("surprise", surprise);
        return sc;
    }

    /** La emoción más intensa, o «calm» si ninguna llega a MIN_SCORE (en empate gana la primera). */
    public static String topMood(Map<String, Double> sc) {
        String best = null;
        double bv = Double.NEGATIVE_INFINITY;
        for (Map.Entry<String, Double> e : sc.entrySet()) {
            if (e.getValue() > bv) {
                best = e.getKey();
                bv = e.getValue();
            }
        }
        return best != null && bv >= MIN_SCORE ? best : "calm";
    }

    /** Ánimo de 0 (bajo) a 100 (bueno); 50 es neutro. */
    public static long valence(Map<String, Double> sc) {
        double v = 50 + 45 * get(sc, "happy") - 30 * get(sc, "tense") - 40 * get(sc, "low") + 5 * get(sc, "surprise");
        return Num.round(Num.clamp(v, 0, 100));
    }

    /** Lectura: segundos que faltan para la referencia (0 = lista) y las intensidades. */
    public record Reading(int calibLeft, Map<String, Double> scores) {
        public static Reading of(Map<String, Double> scores) {
            return new Reading(0, scores);
        }
    }

    /** Aprende tu cara en reposo durante unos segundos y suaviza las emociones fotograma a fotograma. */
    public static class Tracker {
        private Double t0;
        private final List<Map<String, Double>> cal = new ArrayList<>();
        private Map<String, Double> base;
        private Map<String, Double> ema;

        public void reset() {
            t0 = null;
            cal.clear();
            base = null;
            ema = null;
        }

        public void feed(Map<String, ? extends Number> blend, Double jaw, double now) {
            Map<String, Double> f = features(blend);
            if (f == null || (jaw != null && jaw > 0.5)) { // bostezo o boca muy abierta: no cuenta
                return;
            }
            if (base == null) {
                if (t0 == null) {
                    t0 = now;
                }
                cal.add(f);
                if (now - t0 >= CAL_S && cal.size() >= CAL_MIN) {
                    base = new LinkedHashMap<>();
                    for (String k : FEATURES) {
                        base.put(k, Num.median(cal.stream().map(x -> x.get(k)).toList()));
                    }
                    cal.clear();
                }
                return;
            }
            // si ahora estás más relajado que en la referencia, la referencia baja poco a poco
            Map<String, Double> d = new LinkedHashMap<>();
            for (String k : FEATURES) {
                double b = base.get(k);
                if (f.get(k) < b) {
                    b += (f.get(k) - b) * 0.01;
                    base.put(k, b);
                }
                d.put(k, Math.max(0.0, f.get(k) - b));
            }
            Map<String, Double> sc = scores(d);
            if (ema == null) {
                ema = sc;
            } else {
                Map<String, Double> next = new LinkedHashMap<>();
                for (Map.Entry<String, Double> e : sc.entrySet()) {
                    next.put(e.getKey(), ema.get(e.getKey()) * (1 - ALPHA) + e.getValue() * ALPHA);
                }
                ema = next;
            }
        }

        public Reading reading(double now) {
            if (base == null) {
                double left = CAL_S - (t0 == null ? 0 : now - t0);
                return new Reading(Math.max(1, (int) (left + 0.999)), Map.of());
            }
            return new Reading(0, ema == null ? Map.of() : new LinkedHashMap<>(ema));
        }
    }

    /** Convierte las intensidades en una etiqueta estable: solo cambia si la nueva dura HOLD_TICKS lecturas. */
    public static class Labeler {
        private String label;
        private String cand;
        private int n;

        public String update(Map<String, Double> sc) {
            String k = topMood(sc);
            if (label == null || k.equals(label)) {
                label = k;
                cand = null;
                n = 0;
            } else if (k.equals(cand)) {
                n++;
                if (n >= HOLD_TICKS) {
                    label = k;
                    cand = null;
                    n = 0;
                }
            } else {
                cand = k;
                n = 1;
            }
            return label;
        }
    }
}
