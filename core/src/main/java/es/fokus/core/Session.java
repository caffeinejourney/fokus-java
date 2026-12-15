package es.fokus.core;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedList;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Una sesión de trabajo: lectura → adaptador (JSON) → reglas → persistencia.
 *
 * <p>No depende de la interfaz: la ventana llama a {@link #tick} una vez por segundo.
 */
public class Session {
    public static final int MEASURE_EVERY_S = 5;
    public static final int SAVE_EVERY_S = 10;
    public static final int SERIES_MAX = 180;

    private static final DateTimeFormatter WITH_OFFSET = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX");

    /** Lo que pasa en un segundo: el JSON de la medida, los avisos y el estado para la interfaz. */
    public static class TickResult {
        public Map<String, Object> payload = new LinkedHashMap<>();
        public List<String> raised = new ArrayList<>();
        public boolean away;
        public List<String> why = new ArrayList<>();
        public Double returnedAfter;
        public boolean breakOver;
        public Face.HeadInfo head;
        public Double headCamYaw;
        public Double headCamPitch;
        public int moodCalib;
    }

    /** Un aviso, cuándo saltó y si ya lo has marcado como «Entendido». */
    public record AlertAt(String key, LocalDateTime at, boolean ack) {
    }

    /** Marca como «Entendido» el aviso de la posición i de {@link #alerts}. */
    public void ack(int i) {
        if (i >= 0 && i < alerts.size()) {
            AlertAt a = alerts.get(i);
            alerts.set(i, new AlertAt(a.key(), a.at(), true));
        }
    }

    public final Store store;
    public final Settings settings;
    public final String mode;
    public final LocalDateTime start;
    public final long id;
    public int sec;
    public final Rules.Pomodoro pomo;
    public final Rules rules = new Rules();
    public final Map<String, Integer> counts = new LinkedHashMap<>();
    public final List<AlertAt> alerts = new ArrayList<>();
    public final Deque<Double> series = new LinkedList<>(); // admite null: huecos sin medida
    public int n;
    public int fav;
    public int presentS;
    public int awayS;
    public Double awaySince;
    public int streak;
    public Double fs;
    private final Map<String, Double> ema = new HashMap<>();
    public boolean paused;
    // sumas para las medias que se guardan con la sesión
    private double sumD, sumL, sumP, sumF, sumM;
    private int nD, nL, nP, nF, nM, nH, front, turned;
    public final Map<String, Integer> moodS = new LinkedHashMap<>(); // segundos con cada ánimo
    private final Mood.Labeler moodLabel = new Mood.Labeler();
    private Map<String, Double> moodSc;

    public Session(Store store, Settings settings, String mode, LocalDateTime start) {
        this.store = store;
        this.settings = settings;
        this.mode = mode;
        this.start = start;
        this.id = store.startSession(start, mode);
        this.pomo = new Rules.Pomodoro(settings.pomoMin, settings.breakMin);
        for (String k : Alerts.ALL.keySet()) {
            counts.put(k, 0);
        }
        for (String k : Mood.MOODS.keySet()) {
            moodS.put(k, 0);
        }
    }

    private static Double avg(double s, int n) {
        return n > 0 ? Num.round1(s / n) : null;
    }

    public Map<String, Object> stats() {
        Map<String, Object> st = new LinkedHashMap<>();
        st.put("avg_dist", avg(sumD, nD));
        st.put("avg_light", avg(sumL, nL));
        st.put("avg_post", avg(sumP, nP));
        st.put("avg_fat", avg(sumF, nF));
        st.put("front_pct", nH > 0 ? Num.round(front * 100.0 / nH) : null);
        st.put("turned_s", turned);
        st.put("avg_mood", avg(sumM, nM));
        st.put("top_mood", topMood());
        Map<String, Integer> mix = new LinkedHashMap<>();
        moodS.forEach((k, v) -> {
            if (v > 0) {
                mix.put(k, v);
            }
        });
        st.put("mood_mix", mix);
        return st;
    }

    /** El ánimo con más segundos, o null si aún no hay ninguno. */
    public String topMood() {
        String best = null;
        int bv = -1;
        for (Map.Entry<String, Integer> e : moodS.entrySet()) {
            if (e.getValue() > bv) {
                best = e.getKey();
                bv = e.getValue();
            }
        }
        return bv > 0 ? best : null;
    }

    /** Porcentaje de medidas con buena postura, o null si aún no hay. */
    public Long favPct() {
        return n > 0 ? Num.round(fav * 100.0 / n) : null;
    }

    public void save(LocalDateTime wall) {
        save(wall, true);
    }

    public void save(LocalDateTime wall, boolean live) {
        if (sec >= 5) {
            Long fp = favPct();
            store.updateSession(id, wall, sec, presentS, fp == null ? null : fp.doubleValue(), stats(), live);
        }
    }

    private Double smooth(String key, Double v) {
        if (v == null) {
            ema.put(key, null);
            return null;
        }
        Double prev = ema.get(key);
        double next = prev == null ? v : prev * 0.6 + v * 0.4;
        ema.put(key, next);
        return next;
    }

    private static Object r0(Double v) {
        return v == null ? null : Num.round(v);
    }

    public TickResult tick(Reading r, double now, LocalDateTime wall) {
        Settings s = settings;
        sec++;
        List<String> raised = new ArrayList<>();
        TickResult res = new TickResult();

        String ev = pomo.tick();
        if ("break".equals(ev)) {
            raised.add("brk");
        } else if ("work".equals(ev)) {
            res.breakOver = true;
        }

        if (r.present()) {
            presentS++;
            streak++;
            if (awaySince != null && now - awaySince >= 60) {
                res.returnedAfter = now - awaySince;
            }
            awaySince = null;
        } else {
            awayS++;
            if (awaySince == null) {
                awaySince = now;
            }
        }
        res.away = awaySince != null && now - awaySince >= s.awayS;
        if (res.away) {
            streak = 0;
        }

        Double dist = smooth("d", r.dist());
        Double light = smooth("l", r.light());
        Double post = smooth("p", r.post());
        Face.HeadPose h = r.head();
        Double hy = smooth("hy", h == null ? null : h.yaw());
        Double hp = smooth("hp", h == null ? null : h.pitch());
        Double hr = smooth("hr", h == null ? null : h.roll());
        Double hcy = smooth("hcy", h == null ? null : h.camYaw());
        Double hcp = smooth("hcp", h == null ? null : h.camPitch());
        Face.HeadInfo info = Face.headInfo(hy, hp, hr, s.headMax);
        res.head = info;
        res.headCamYaw = hcy;
        res.headCamPitch = hcp;
        Fatigue.Reading f = r.fatigue();

        Map<String, Object> p = new LinkedHashMap<>();
        p.put("sessionId", id);
        p.put("capturedAt", WITH_OFFSET.format(wall.atZone(ZoneId.systemDefault())));
        p.put("sourceMode", mode);
        p.put("present", r.present());
        p.put("distanceCm", dist == null ? null : Num.round1(dist));
        p.put("lightEstimate", r0(light));
        p.put("postureScore", r0(post));
        p.put("headYawDeg", r0(hy));
        p.put("headPitchDeg", r0(hp));
        p.put("headRollDeg", r0(hr));
        p.put("headToCameraDeg", hcy == null ? null
                : Num.round(Math.sqrt(hcy * hcy + (hcp == null ? 0 : hcp * hcp))));
        p.put("headPose", info == null ? null : info.key());
        for (String k : List.of("fatigueScore", "eyesClosedSec", "perclos", "blinkRate", "blinkMs",
                "longBlinksMin", "microsleeps5m", "yawns5m", "nods5m", "moodLabel", "moodValence", "moodScores")) {
            p.put(k, null);
        }
        Map<String, Object> flags = new LinkedHashMap<>(r.flags());
        p.put("qualityFlags", flags);

        if (f != null && f.calibLeft == 0) {
            Fatigue.Score sc = Fatigue.score(f, streak / 60.0);
            res.why = new ArrayList<>(sc.why());
            fs = fs == null ? sc.score() : fs * 0.9 + sc.score() * 0.1;
            p.put("fatigueScore", Num.round(fs));
            p.put("eyesClosedSec", Num.round1(f.closedFor));
            p.put("perclos", Num.round(f.perclos));
            p.put("blinkRate", Num.round(f.blinkRate));
            p.put("blinkMs", Num.round(f.blinkMs));
            p.put("longBlinksMin", Num.round1(f.longBlinks));
            p.put("microsleeps5m", f.micro);
            p.put("yawns5m", f.yawns);
            p.put("nods5m", f.nods);
            flags.put("eyeDataValid", Num.round2(f.valid));
        }
        Mood.Reading m = r.present() ? r.mood() : null;
        if (m != null && m.calibLeft() > 0) {
            res.moodCalib = m.calibLeft();
        } else if (m != null && !m.scores().isEmpty()) {
            Map<String, Double> prev = moodSc;
            Map<String, Double> next = new LinkedHashMap<>();
            m.scores().forEach((k, v) -> next.put(k, prev == null ? v : prev.get(k) * 0.5 + v * 0.5));
            moodSc = next;
            String lab = moodLabel.update(moodSc);
            Map<String, Double> rounded = new LinkedHashMap<>();
            moodSc.forEach((k, v) -> rounded.put(k, Num.round2(v)));
            p.put("moodLabel", lab);
            p.put("moodValence", Mood.valence(moodSc));
            p.put("moodScores", rounded);
        }
        res.payload = p;

        raised.addAll(rules.evaluate(p, s, now, r.present()));
        series.addLast(Rules.num(p, "distanceCm"));
        while (series.size() > SERIES_MAX) {
            series.removeFirst();
        }
        Double ps = Rules.num(p, "postureScore");
        if (ps != null) {
            n++;
            if (ps >= s.posMin) {
                fav++;
            }
        }
        Double v;
        if ((v = Rules.num(p, "distanceCm")) != null) {
            sumD += v;
            nD++;
        }
        if ((v = Rules.num(p, "lightEstimate")) != null && r.present()) {
            sumL += v;
            nL++;
        }
        if (ps != null) {
            sumP += ps;
            nP++;
        }
        if ((v = Rules.num(p, "fatigueScore")) != null) {
            sumF += v;
            nF++;
        }
        if ((v = Rules.num(p, "moodValence")) != null) {
            sumM += v;
            nM++;
        }
        if (info != null) {
            nH++;
            if (info.key().equals("front") || info.key().equals("down")) {
                front++;
            }
            if (info.bad()) {
                turned++;
            }
        }
        String ml = (String) p.get("moodLabel");
        if (ml != null) {
            moodS.merge(ml, 1, Integer::sum);
        }

        Long mid = null;
        if (!raised.isEmpty() || sec % MEASURE_EVERY_S == 0) {
            mid = store.addMeasurement(id, wall, p);
        }
        for (String k : raised) {
            counts.merge(k, 1, Integer::sum);
            alerts.add(0, new AlertAt(k, wall, false));
            store.addAlert(id, k, wall, mid);
        }
        while (alerts.size() > 20) {
            alerts.remove(alerts.size() - 1);
        }
        if (!raised.isEmpty() || sec % SAVE_EVERY_S == 0) {
            save(wall);
        }
        res.raised = raised;
        return res;
    }

    /** Resultado al terminar: si se guardó, cuánto duró y cuántos avisos hubo. */
    public record EndResult(boolean saved, int durationS, int alerts) {
    }

    public EndResult end(LocalDateTime wall) {
        if (sec < 5) {
            store.discardSession(id);
            return new EndResult(false, 0, 0);
        }
        save(wall, false);
        return new EndResult(true, sec, counts.values().stream().mapToInt(Integer::intValue).sum());
    }
}
