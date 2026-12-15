package es.fokus.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Detección de cansancio a partir de párpados, boca y pose de la cabeza.
 *
 * <ol>
 *   <li>Línea base personal: los primeros segundos mirando la pantalla con normalidad.</li>
 *   <li>El cierre del ojo se mide respecto a esa base (gafas u ojos rasgados no cuentan como cerrados).</li>
 *   <li>Se descartan los fotogramas con la cabeza girada o mirando al teclado: ahí los párpados engañan.</li>
 *   <li>Señales: PERCLOS ponderado en el tiempo, parpadeos lentos, duración media del parpadeo,
 *       microsueños, bostezos, cabezadas (los ojos se cierran y luego cae la cabeza) y tiempo seguido.</li>
 * </ol>
 */
public final class Fatigue {
    private Fatigue() {
    }

    public static final double CAL_S = 30.0;
    public static final double WINDOW_S = 60.0;
    public static final double LONG_WINDOW_S = 300.0;

    /** Una muestra de los ojos: párpado (0 abierto, 1 cerrado, o null), EAR, boca, pitch y yaw en grados. */
    public record EyeSample(Double lid, double ear, double jaw, double pitch, double yaw) {
    }

    /** Lectura del cansancio en un momento dado. */
    public static class Reading {
        public int calibLeft;      // segundos que faltan para tener línea base (0 = lista)
        public double closedFor;   // segundos seguidos con los ojos cerrados
        public double perclos;     // % del último minuto con los ojos casi cerrados
        public double blinkRate;   // parpadeos por minuto
        public double blinkMs;     // duración media del parpadeo
        public double longBlinks;  // parpadeos de 300 ms o más, por minuto
        public int micro;          // microsueños en 5 minutos
        public int yawns;          // bostezos en 5 minutos
        public int nods;           // cabezadas en 5 minutos
        public double valid = 1.0; // fracción de fotogramas útiles (mirando a la pantalla)
    }

    private record Hist(double t, double dt, boolean valid, boolean closed) {
    }

    private record Blink(double t, double d) {
    }

    private record Base(Double lid, double ear, double pitch, double yaw) {
    }

    /** Sigue los ojos fotograma a fotograma. */
    public static class Tracker {
        private final double calS;
        private Double t0;
        private final List<EyeSample> cal = new ArrayList<>();
        private Base base;
        private final List<Hist> hist = new ArrayList<>();
        private final List<Blink> blinks = new ArrayList<>();
        private final List<Double> yawns = new ArrayList<>();
        private final List<Double> nods = new ArrayList<>();
        private final List<Double> micro = new ArrayList<>();
        private Double closedSince;
        private Double jawSince;
        private boolean jawCounted;
        private Double last;
        private Double nodStart;

        public Tracker() {
            this(CAL_S);
        }

        public Tracker(double calS) {
            this.calS = calS;
        }

        public void reset() {
            t0 = null;
            cal.clear();
            base = null;
            hist.clear();
            blinks.clear();
            yawns.clear();
            nods.clear();
            micro.clear();
            closedSince = null;
            jawSince = null;
            jawCounted = false;
            last = null;
            nodStart = null;
        }

        public void lostFace() {
            closedSince = null;
            jawSince = null;
            last = null;
            nodStart = null;
        }

        double closure(EyeSample s) {
            if (base.lid() != null && s.lid() != null) {
                return Num.clamp01((s.lid() - base.lid()) / Math.max(0.2, 1 - base.lid()));
            }
            return Num.clamp01((base.ear() - s.ear()) / (base.ear() * 0.8));
        }

        public void feed(EyeSample s, double t) {
            double dt = last != null ? Math.min(0.25, t - last) : 0.125;
            last = t;
            if (base == null) {
                if (t0 == null) {
                    t0 = t;
                }
                cal.add(s);
                if (t - t0 >= calS && cal.size() >= 20) {
                    List<Double> lids = cal.stream().map(EyeSample::lid).filter(x -> x != null).toList();
                    base = new Base(
                            cal.get(0).lid() == null || lids.isEmpty() ? null : Num.median(lids),
                            Num.median(cal.stream().map(EyeSample::ear).toList()),
                            Num.median(cal.stream().map(EyeSample::pitch).toList()),
                            Num.median(cal.stream().map(EyeSample::yaw).toList()));
                    cal.clear();
                }
                return;
            }

            double dp = Math.abs(s.pitch() - base.pitch());
            double dy = Math.abs(s.yaw() - base.yaw());
            boolean valid = dp < 15 && dy < 25;
            double clo = closure(s);

            hist.add(new Hist(t, dt, valid, valid && clo >= 0.75));
            while (!hist.isEmpty() && hist.get(0).t() < t - WINDOW_S) {
                hist.remove(0);
            }

            // parpadeo / microsueño: el cierre solo puede empezar mirando a la pantalla
            if (clo >= 0.55 && (valid || closedSince != null)) {
                if (closedSince == null) {
                    closedSince = t;
                }
            } else if (closedSince != null) {
                double d = t - closedSince;
                if (d >= 0.06 && d <= 4) {
                    blinks.add(new Blink(t, d));
                }
                if (d >= 0.5 && d <= 4) {
                    micro.add(t);
                }
                closedSince = null;
            }

            // bostezo: boca muy abierta 1,5 s o más
            if (s.jaw() > 0.55) {
                if (jawSince == null) {
                    jawSince = t;
                    jawCounted = false;
                }
                if (!jawCounted && t - jawSince >= 1.5) {
                    yawns.add(t);
                    jawCounted = true;
                }
            } else {
                jawSince = null;
            }

            // cabezada: ojos ya cerrados ≥0,3 s, la cabeza cae >12° y vuelve en ≤4 s
            if (nodStart == null) {
                if (dp > 12 && closedSince != null && t - closedSince >= 0.3) {
                    nodStart = t;
                }
            } else if (dp < 6) {
                if (t - nodStart <= 4) {
                    nods.add(t);
                }
                nodStart = null;
            } else if (t - nodStart > 4) {
                nodStart = null;
            }

            blinks.removeIf(b -> b.t() <= t - WINDOW_S);
            yawns.removeIf(x -> x <= t - LONG_WINDOW_S);
            nods.removeIf(x -> x <= t - LONG_WINDOW_S);
            micro.removeIf(x -> x <= t - LONG_WINDOW_S);
        }

        public Reading reading(double t) {
            Reading r = new Reading();
            if (base == null) {
                double left = calS - (t0 == null ? 0 : t - t0);
                r.calibLeft = Math.max(1, (int) (left + 0.999));
                return r;
            }
            double tv = 0, tc = 0, ta = 0;
            for (Hist h : hist) {
                ta += h.dt();
                if (h.valid()) {
                    tv += h.dt();
                    if (h.closed()) {
                        tc += h.dt();
                    }
                }
            }
            double span = hist.isEmpty() ? WINDOW_S : Math.min(WINDOW_S, Math.max(10.0, t - hist.get(0).t()));
            r.calibLeft = 0;
            r.closedFor = closedSince == null ? 0.0 : t - closedSince;
            r.perclos = tv > 3 ? tc / tv * 100 : 0.0;
            r.blinkRate = blinks.size() * 60 / span;
            r.blinkMs = blinks.isEmpty() ? 0.0
                    : blinks.stream().mapToDouble(b -> Math.min(b.d(), 1.5)).sum() / blinks.size() * 1000;
            r.longBlinks = blinks.stream().filter(b -> b.d() >= 0.3).count() * 60 / span;
            r.micro = (int) micro.stream().filter(x -> x > t - LONG_WINDOW_S).count();
            r.yawns = (int) yawns.stream().filter(x -> x > t - LONG_WINDOW_S).count();
            r.nods = (int) nods.stream().filter(x -> x > t - LONG_WINDOW_S).count();
            r.valid = ta > 0 ? tv / ta : 1.0;
            return r;
        }
    }

    /** Puntuación 0-100 y los dos motivos que más pesan. */
    public record Score(double score, List<String> why) {
    }

    private record Part(String name, double w) {
    }

    private static String plural(int n, String one, String many) {
        return n + " " + (n == 1 ? one : many);
    }

    public static Score score(Reading f, double onTaskMin) {
        List<Part> parts = List.of(
                new Part("PERCLOS " + Num.round(f.perclos) + " %", 30 * Num.clamp01((f.perclos - 4) / 21)),
                new Part("parpadeos lentos", 20 * Num.clamp01(f.longBlinks / 6)),
                new Part("parpadeo de " + Num.round(f.blinkMs) + " ms", 10 * Num.clamp01((f.blinkMs - 180) / 240)),
                new Part(plural(f.yawns, "bostezo", "bostezos"), 15 * Num.clamp01(f.yawns / 3.0)),
                new Part(plural(f.micro, "microsueño", "microsueños"), 10 * Num.clamp01(f.micro / 2.0)),
                new Part(plural(f.nods, "cabezada", "cabezadas"), 10 * Num.clamp01(f.nods)),
                new Part(Num.round(onTaskMin) + " min sin parar", 5 * Num.clamp01((onTaskMin - 60) / 60)));
        double total = parts.stream().mapToDouble(Part::w).sum();
        List<String> why = parts.stream()
                .sorted(Comparator.comparingDouble(Part::w).reversed())
                .filter(p -> p.w() >= 3)
                .limit(2)
                .map(Part::name)
                .toList();
        return new Score(total, why);
    }

    public static String level(double score) {
        if (score < 30) {
            return "Atento";
        }
        if (score < 50) {
            return "Algo cansado";
        }
        if (score < 70) {
            return "Cansado";
        }
        return "Muy cansado";
    }
}
