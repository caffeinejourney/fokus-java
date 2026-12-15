package es.fokus.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Motor de reglas: avisa cuando un problema dura {@code persist} s, como mucho una vez cada
 * {@code cooldown} s. Un problema solo se da por resuelto al cruzar el umbral con margen
 * (histéresis): entre «mal» y «bien» el contador sigue donde estaba.
 */
public class Rules {
    private static final class State {
        Double since;
        Double last;
        double persist;
    }

    private final Map<String, State> state = new HashMap<>();
    private final Map<String, Double> muted = new HashMap<>(); // tipo -> silenciado hasta
    /** «No molestar»: todo salvo el aviso de sueño. */
    public double dndUntil = 0.0;

    public void mute(String key, double until) {
        muted.put(key, until);
    }

    public boolean isMuted(String key, double now) {
        return !key.equals("sleep") && (muted.getOrDefault(key, 0.0) > now || dndUntil > now);
    }

    public boolean check(String key, Object value, boolean bad, boolean ok, double now, double persist,
                         double cooldown) {
        State st = state.computeIfAbsent(key, k -> new State());
        st.persist = persist;
        if (value == null || isMuted(key, now)) {
            st.since = null;
            return false;
        }
        if (bad) {
            if (st.since == null) {
                st.since = now;
            }
            if (now - st.since >= persist && (st.last == null || now - st.last >= cooldown)) {
                st.last = now;
                return true;
            }
        } else if (ok) {
            st.since = null;
        }
        return false;
    }

    /** Segundos que lleva un problema sin haber avisado aún (para mostrar «6/10 s»), o null. */
    public Double watching(String key, double now) {
        State st = state.get(key);
        if (st == null || st.since == null) {
            return null;
        }
        if (st.last != null && st.last >= st.since) {
            return null;
        }
        return now - st.since;
    }

    /** Cuándo saltó por última vez el aviso de un tipo, o null. */
    public Double lastOf(String key) {
        State st = state.get(key);
        return st == null ? null : st.last;
    }

    /** Hasta cuándo está silenciado un tipo (0 si no lo está). */
    public double mutedUntil(String key) {
        return muted.getOrDefault(key, 0.0);
    }

    /** Segundos de espera configurados para un tipo, o null si aún no se ha comprobado. */
    public Double persistOf(String key) {
        State st = state.get(key);
        return st == null ? null : st.persist;
    }

    static Double num(Map<String, Object> p, String key) {
        Object v = p.get(key);
        return v instanceof Number n ? n.doubleValue() : null;
    }

    public List<String> evaluate(Map<String, Object> p, Settings s, double now, boolean present) {
        List<String> raised = new ArrayList<>();
        Double d = num(p, "distanceCm");
        Double lt = num(p, "lightEstimate");
        Double ps = num(p, "postureScore");
        Double ec = num(p, "eyesClosedSec");
        Double fs = num(p, "fatigueScore");
        String hp = (String) p.get("headPose");
        boolean headBad = "turn".equals(hp) || "tilt".equals(hp);
        String ml = (String) p.get("moodLabel");

        record C(String key, Object value, boolean bad, boolean ok, double persist, double cooldown) {
        }
        List<C> checks = List.of(
                new C("dist", d, d != null && d < s.minDist, d != null && d >= s.minDist + 3,
                        s.persistS, s.cooldownS),
                new C("light", present ? lt : null, lt != null && lt < s.minLight,
                        lt != null && lt >= s.minLight + 5, s.persistS, s.cooldownS),
                new C("post", ps, ps != null && ps < s.posMin, ps != null && ps >= s.posMin + 5,
                        s.persistS, s.cooldownS),
                new C("head", hp, headBad, hp != null && !headBad, Math.max(20, s.persistS), s.cooldownS),
                new C("sleep", ec, ec != null && ec >= s.sleepS, ec != null && ec < 0.3, 0, 15),
                new C("fatigue", fs, fs != null && fs >= s.fatMax, fs != null && fs < s.fatMax - 10, 20, 300),
                // gesto tenso mantenido 2 minutos; como mucho un aviso cada 15 minutos
                new C("mood", ml, Objects.equals(ml, "tense"), ml != null && !ml.equals("tense"), 120, 900));
        for (C c : checks) {
            if (check(c.key(), c.value(), c.bad(), c.ok(), now, c.persist(), c.cooldown())) {
                raised.add(c.key());
            }
        }
        return raised;
    }

    /** Pomodoro: trabajo y descanso alternos, avanza un segundo por tick. */
    public static class Pomodoro {
        public int workS;
        public int breakS;
        public String phase = "work";
        public int left;

        public Pomodoro(int workMin, int breakMin) {
            workS = workMin * 60;
            breakS = breakMin * 60;
            left = workS;
        }

        /** Avanza un segundo. Devuelve «break» o «work» cuando cambia de fase, o null. */
        public String tick() {
            left--;
            if (left > 0) {
                return null;
            }
            if (phase.equals("work")) {
                phase = "break";
                left = breakS;
                return "break";
            }
            phase = "work";
            left = workS;
            return "work";
        }
    }
}
