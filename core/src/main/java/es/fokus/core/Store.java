package es.fokus.core;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Persistencia local en SQLite, siguiendo el modelo de datos del diseño.
 *
 * <p>session 1:N measurement 1:N alert; app_settings y calibration son filas únicas.
 * El archivo es compatible con el de la versión Python: se pueden abrir los mismos datos.
 */
public class Store implements AutoCloseable {
    static final String[] SCHEMA = {
        """
        CREATE TABLE IF NOT EXISTS session (
            id          INTEGER PRIMARY KEY,
            start_at    TEXT NOT NULL,
            end_at      TEXT,
            source_mode TEXT NOT NULL,
            alert_count INTEGER NOT NULL DEFAULT 0,
            duration_s  INTEGER,
            present_s   INTEGER,
            posture_fav REAL,
            sample      INTEGER NOT NULL DEFAULT 0
        )""",
        """
        CREATE TABLE IF NOT EXISTS measurement (
            id             INTEGER PRIMARY KEY,
            session_id     INTEGER NOT NULL REFERENCES session(id) ON DELETE CASCADE,
            captured_at    TEXT NOT NULL,
            distance_cm    REAL,
            light_estimate REAL,
            posture_score  REAL,
            fatigue_score  REAL,
            quality_flags  TEXT
        )""",
        """
        CREATE TABLE IF NOT EXISTS alert (
            id             INTEGER PRIMARY KEY,
            session_id     INTEGER NOT NULL REFERENCES session(id) ON DELETE CASCADE,
            measurement_id INTEGER REFERENCES measurement(id) ON DELETE SET NULL,
            type           TEXT NOT NULL,
            raised_at      TEXT NOT NULL,
            recommendation TEXT
        )""",
        "CREATE TABLE IF NOT EXISTS app_settings (id INTEGER PRIMARY KEY CHECK (id = 1), data TEXT NOT NULL)",
        "CREATE TABLE IF NOT EXISTS calibration (id INTEGER PRIMARY KEY CHECK (id = 1), data TEXT NOT NULL)",
        "CREATE INDEX IF NOT EXISTS ix_alert_session ON alert(session_id)",
        "CREATE INDEX IF NOT EXISTS ix_session_start ON session(start_at)",
        "CREATE INDEX IF NOT EXISTS ix_measurement_session ON measurement(session_id)",
    };

    /** Columnas añadidas en la v0.2 y la v0.3 (las bases de datos antiguas se migran al abrirlas). */
    static final String[][] MIGRATIONS = {
        {"session", "avg_dist", "REAL"}, {"session", "avg_light", "REAL"}, {"session", "avg_post", "REAL"},
        {"session", "avg_fat", "REAL"}, {"session", "front_pct", "REAL"}, {"session", "turned_s", "INTEGER"},
        {"session", "live", "INTEGER NOT NULL DEFAULT 0"},
        {"measurement", "present", "INTEGER"}, {"measurement", "head_yaw", "REAL"},
        {"measurement", "head_pitch", "REAL"}, {"measurement", "head_roll", "REAL"},
        {"measurement", "head_pose", "TEXT"},
        // v0.3: estado de ánimo
        {"session", "avg_mood", "REAL"}, {"session", "top_mood", "TEXT"}, {"session", "mood_mix", "TEXT"},
        {"measurement", "mood", "TEXT"}, {"measurement", "mood_valence", "REAL"},
    };

    /** Ánimo de las sesiones de ejemplo: medio, dominante y segundos por ánimo. */
    record SampleMood(int avg, String top, Map<String, Integer> mix) {
    }

    static final List<SampleMood> SAMPLE_MOODS = List.of(
            new SampleMood(58, "calm", ordered("calm", 3600, "happy", 1500, "focus", 1200, "tense", 180)),
            new SampleMood(47, "focus", ordered("focus", 3900, "calm", 2600, "tense", 1100, "happy", 500)),
            new SampleMood(63, "happy", ordered("happy", 2500, "calm", 2300, "focus", 800)),
            new SampleMood(50, "calm", ordered()),
            new SampleMood(66, "happy", ordered("happy", 1900, "calm", 1500, "surprise", 200)),
            new SampleMood(44, "focus", ordered("focus", 3000, "tense", 1700, "calm", 1900, "low", 600)));

    private static Map<String, Integer> ordered(Object... kv) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], (Integer) kv[i + 1]);
        }
        return m;
    }

    /** Una sesión guardada, con sus avisos por tipo y sus medias. */
    public record SessionRow(long id, LocalDateTime start, String source, int durationS, Integer presentS,
                             Double fav, Map<String, Integer> counts, boolean sample, boolean live,
                             Double avgDist, Double avgLight, Double avgPost, Double avgFat, Double frontPct,
                             Integer turnedS, Double avgMood, String topMood, Map<String, Integer> moodMix) {
        public int alertTotal() {
            return counts.values().stream().mapToInt(Integer::intValue).sum();
        }
    }

    /** Medias de un minuto de la última sesión: postura, cansancio, distancia, cabeza de frente y ánimo. */
    public record Minute(LocalDateTime t, Double p, Double f, Double d, Double h, Double a) {
    }

    /** La última sesión real. */
    public record LastInfo(LocalDateTime start, int durationS, boolean live) {
    }

    public record LastMinutes(LastInfo info, List<Minute> minutes) {
    }

    static final ObjectMapper JSON = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final Connection db;

    public Store() {
        this(":memory:");
    }

    public Store(String path) {
        try {
            db = DriverManager.getConnection("jdbc:sqlite:" + path);
            try (Statement st = db.createStatement()) {
                st.execute("PRAGMA foreign_keys = ON");
                for (String sql : SCHEMA) {
                    st.execute(sql);
                }
            }
            for (String[] m : MIGRATIONS) {
                Set<String> cols = new HashSet<>();
                try (Statement st = db.createStatement();
                     ResultSet rs = st.executeQuery("PRAGMA table_info(" + m[0] + ")")) {
                    while (rs.next()) {
                        cols.add(rs.getString("name"));
                    }
                }
                if (!cols.contains(m[1])) {
                    try (Statement st = db.createStatement()) {
                        st.execute("ALTER TABLE " + m[0] + " ADD COLUMN " + m[1] + " " + m[2]);
                    }
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("No se pudo abrir la base de datos " + path, e);
        }
    }

    public Store(Path path) {
        this(path.toString());
    }

    @Override
    public void close() {
        try {
            db.close();
        } catch (SQLException ignored) {
            // al cerrar no hay nada más que hacer
        }
    }

    private static final DateTimeFormatter ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    /** Fecha y hora local con segundos, como isoformat(timespec="seconds") de Python. */
    public static String iso(LocalDateTime dt) {
        return ISO.format(dt);
    }

    private static String json(Object o) {
        try {
            return JSON.writeValueAsString(o);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(e);
        }
    }

    // ---------- consultas genéricas ----------

    @FunctionalInterface
    private interface Rows<T> {
        T read(ResultSet rs) throws SQLException;
    }

    private <T> T query(String sql, Rows<T> fn, Object... args) {
        try (PreparedStatement ps = db.prepareStatement(sql)) {
            bind(ps, args);
            try (ResultSet rs = ps.executeQuery()) {
                return fn.read(rs);
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private long update(String sql, Object... args) {
        try (PreparedStatement ps = db.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            bind(ps, args);
            ps.executeUpdate();
            try (ResultSet k = ps.getGeneratedKeys()) {
                return k.next() ? k.getLong(1) : -1;
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void bind(PreparedStatement ps, Object... args) throws SQLException {
        for (int i = 0; i < args.length; i++) {
            Object a = args[i];
            if (a instanceof Boolean b) {
                a = b ? 1 : 0;
            }
            ps.setObject(i + 1, a);
        }
    }

    private static Double dbl(ResultSet rs, String col) throws SQLException {
        double v = rs.getDouble(col);
        return rs.wasNull() ? null : v;
    }

    private static Integer integer(ResultSet rs, String col) throws SQLException {
        int v = rs.getInt(col);
        return rs.wasNull() ? null : v;
    }

    // ---------- ajustes y calibración ----------

    public Settings loadSettings() {
        String data = query("SELECT data FROM app_settings WHERE id = 1",
                rs -> rs.next() ? rs.getString(1) : null);
        if (data == null) {
            return new Settings();
        }
        try {
            return JSON.readValue(data, Settings.class);
        } catch (JsonProcessingException e) {
            return new Settings();
        }
    }

    public void saveSettings(Settings s) {
        update("INSERT OR REPLACE INTO app_settings (id, data) VALUES (1, ?)", json(s));
    }

    public Face.Calibration loadCalibration() {
        String data = query("SELECT data FROM calibration WHERE id = 1",
                rs -> rs.next() ? rs.getString(1) : null);
        if (data == null) {
            return null;
        }
        try {
            return JSON.readValue(data, Face.Calibration.class);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    public void saveCalibration(Face.Calibration cal) {
        if (cal == null) {
            update("DELETE FROM calibration");
        } else {
            update("INSERT OR REPLACE INTO calibration (id, data) VALUES (1, ?)", json(cal));
        }
    }

    // ---------- sesiones ----------

    public long startSession(LocalDateTime start, String mode) {
        return startSession(start, mode, false);
    }

    public long startSession(LocalDateTime start, String mode, boolean sample) {
        return update("INSERT INTO session (start_at, source_mode, sample, live) VALUES (?, ?, ?, ?)",
                iso(start), mode, sample, !sample);
    }

    public long addMeasurement(long sessionId, LocalDateTime at, Map<String, Object> p) {
        Object present = p.get("present");
        Object flags = p.get("qualityFlags");
        return update("INSERT INTO measurement (session_id, captured_at, distance_cm, light_estimate,"
                        + " posture_score, fatigue_score, quality_flags, present, head_yaw, head_pitch, head_roll,"
                        + " head_pose, mood, mood_valence) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                sessionId, iso(at), p.get("distanceCm"), p.get("lightEstimate"), p.get("postureScore"),
                p.get("fatigueScore"), json(flags == null ? Map.of() : flags),
                present == null ? null : (Boolean.TRUE.equals(present) ? 1 : 0),
                p.get("headYawDeg"), p.get("headPitchDeg"), p.get("headRollDeg"), p.get("headPose"),
                p.get("moodLabel"), p.get("moodValence"));
    }

    public void addAlert(long sessionId, String kind, LocalDateTime at, Long measurementId) {
        update("INSERT INTO alert (session_id, measurement_id, type, raised_at, recommendation)"
                + " VALUES (?, ?, ?, ?, ?)", sessionId, measurementId, kind, iso(at), Alerts.get(kind).recommendation());
    }

    /**
     * Guarda el estado de la sesión. Se llama cada pocos segundos mientras dura (live) y al terminar:
     * si la app se cierra de golpe, lo medido no se pierde.
     */
    public void updateSession(long sessionId, LocalDateTime at, int durationS, Integer presentS, Double postureFav,
                              Map<String, Object> stats, boolean live) {
        Map<String, Object> st = stats == null ? Map.of() : stats;
        long n = query("SELECT COUNT(*) FROM alert WHERE session_id = ?", rs -> {
            rs.next();
            return rs.getLong(1);
        }, sessionId);
        Object mix = st.get("mood_mix");
        boolean hasMix = mix instanceof Map<?, ?> m && !m.isEmpty();
        update("UPDATE session SET end_at = ?, duration_s = ?, present_s = ?, posture_fav = ?, alert_count = ?,"
                        + " avg_dist = ?, avg_light = ?, avg_post = ?, avg_fat = ?, front_pct = ?, turned_s = ?,"
                        + " live = ?, avg_mood = ?, top_mood = ?, mood_mix = ? WHERE id = ?",
                iso(at), durationS, presentS, postureFav, n, st.get("avg_dist"), st.get("avg_light"),
                st.get("avg_post"), st.get("avg_fat"), st.get("front_pct"), st.get("turned_s"), live,
                st.get("avg_mood"), st.get("top_mood"), hasMix ? json(mix) : null, sessionId);
    }

    public void endSession(long sessionId, LocalDateTime end, int durationS, Integer presentS, Double postureFav,
                           Map<String, Object> stats) {
        updateSession(sessionId, end, durationS, presentS, postureFav, stats, false);
    }

    /**
     * Al arrancar: las sesiones que quedaron abiertas (cierre inesperado) se dan por terminadas;
     * las que no llegaron a guardar nada se borran.
     */
    public void closeOpenSessions() {
        update("DELETE FROM session WHERE live = 1 AND duration_s IS NULL");
        update("UPDATE session SET live = 0 WHERE live = 1");
    }

    public void discardSession(long sessionId) {
        update("DELETE FROM session WHERE id = ?", sessionId);
    }

    public List<SessionRow> sessionsSince(LocalDateTime since) {
        List<SessionRow> out = query("SELECT * FROM session WHERE start_at >= ? AND duration_s IS NOT NULL"
                + " ORDER BY start_at DESC", rs -> {
                    List<SessionRow> rows = new ArrayList<>();
                    while (rs.next()) {
                        String mix = rs.getString("mood_mix");
                        Integer dur = integer(rs, "duration_s");
                        rows.add(new SessionRow(rs.getLong("id"), LocalDateTime.parse(rs.getString("start_at")),
                                rs.getString("source_mode"), dur == null ? 0 : dur, integer(rs, "present_s"),
                                dbl(rs, "posture_fav"), null, rs.getInt("sample") != 0, rs.getInt("live") != 0,
                                dbl(rs, "avg_dist"), dbl(rs, "avg_light"), dbl(rs, "avg_post"), dbl(rs, "avg_fat"),
                                dbl(rs, "front_pct"), integer(rs, "turned_s"), dbl(rs, "avg_mood"),
                                rs.getString("top_mood"), mix == null ? new LinkedHashMap<>() : readMix(mix)));
                    }
                    return rows;
                }, iso(since));
        List<SessionRow> full = new ArrayList<>();
        for (SessionRow r : out) {
            Map<String, Integer> counts = new LinkedHashMap<>();
            for (String k : Alerts.ALL.keySet()) {
                counts.put(k, 0);
            }
            query("SELECT type, COUNT(*) n FROM alert WHERE session_id = ? GROUP BY type", rs -> {
                while (rs.next()) {
                    counts.put(rs.getString("type"), rs.getInt("n"));
                }
                return null;
            }, r.id());
            full.add(new SessionRow(r.id(), r.start(), r.source(), r.durationS(), r.presentS(), r.fav(), counts,
                    r.sample(), r.live(), r.avgDist(), r.avgLight(), r.avgPost(), r.avgFat(), r.frontPct(),
                    r.turnedS(), r.avgMood(), r.topMood(), r.moodMix()));
        }
        return full;
    }

    private static Map<String, Integer> readMix(String s) {
        try {
            return JSON.readValue(s, new TypeReference<LinkedHashMap<String, Integer>>() {
            });
        } catch (JsonProcessingException e) {
            return new LinkedHashMap<>();
        }
    }

    /** Última sesión real y sus medidas agrupadas por minuto (postura, cabeza de frente, cansancio…). */
    public LastMinutes lastSessionMinutes() {
        LastInfo[] info = new LastInfo[1];
        long id = query("SELECT * FROM session WHERE sample = 0 AND duration_s IS NOT NULL"
                + " ORDER BY start_at DESC LIMIT 1", rs -> {
                    if (!rs.next()) {
                        return -1L;
                    }
                    info[0] = new LastInfo(LocalDateTime.parse(rs.getString("start_at")), rs.getInt("duration_s"),
                            rs.getInt("live") != 0);
                    return rs.getLong("id");
                });
        if (id < 0) {
            return new LastMinutes(null, List.of());
        }
        List<Minute> mins = query("SELECT substr(captured_at, 1, 16) AS t, AVG(posture_score) AS p,"
                + " AVG(fatigue_score) AS f, AVG(mood_valence) AS a, AVG(distance_cm) AS d,"
                + " 100.0 * SUM(CASE WHEN head_pose IN ('front', 'down') THEN 1 ELSE 0 END)"
                + "   / NULLIF(SUM(CASE WHEN head_pose IS NOT NULL THEN 1 ELSE 0 END), 0) AS h"
                + " FROM measurement WHERE session_id = ? GROUP BY t ORDER BY t", rs -> {
                    List<Minute> l = new ArrayList<>();
                    while (rs.next()) {
                        l.add(new Minute(LocalDateTime.parse(rs.getString("t")), dbl(rs, "p"), dbl(rs, "f"),
                                dbl(rs, "d"), dbl(rs, "h"), dbl(rs, "a")));
                    }
                    return l;
                }, id);
        return new LastMinutes(info[0], mins);
    }

    public void deleteAll() {
        update("DELETE FROM session");
    }

    private static String cell(Object v) {
        if (v == null) {
            return "";
        }
        String s = v instanceof Double d ? pyFloat(d) : v.toString();
        if (s.contains(",") || s.contains("\"") || s.contains("\n")) {
            s = "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    /** Un número decimal como lo escribe Python: 82.0, 61.5. */
    private static String pyFloat(double d) {
        return d == Math.rint(d) && Math.abs(d) < 1e15 ? (long) d + ".0" : Double.toString(d);
    }

    /** Exporta todas las sesiones a CSV (separado por comas, UTF-8 con BOM para Excel). */
    public int exportCsv(Path path) throws IOException {
        List<SessionRow> rows = new ArrayList<>(sessionsSince(LocalDateTime.of(1970, 1, 1, 0, 0)));
        List<String> kinds = new ArrayList<>(Alerts.ALL.keySet());
        rows.sort(Comparator.comparing(SessionRow::start));
        try (OutputStream os = Files.newOutputStream(path);
             PrintWriter w = new PrintWriter(new OutputStreamWriter(os, StandardCharsets.UTF_8))) {
            w.print('﻿');
            List<String> head = new ArrayList<>(List.of("inicio", "fuente", "duracion_s", "presente_s", "avisos"));
            head.addAll(kinds);
            head.addAll(List.of("buena_postura_pct", "distancia_media_cm", "luz_media", "postura_media",
                    "cabeza_frente_pct", "cabeza_girada_s", "cansancio_medio", "animo_medio", "animo_dominante"));
            for (String k : Mood.MOODS.keySet()) {
                head.add("animo_" + k + "_s");
            }
            head.add("ejemplo");
            w.print(String.join(",", head) + "\r\n");
            for (SessionRow r : rows) {
                List<Object> c = new ArrayList<>(List.of(iso(r.start()), r.source(), r.durationS()));
                c.add(r.presentS());
                c.add(r.alertTotal());
                for (String k : kinds) {
                    c.add(r.counts().getOrDefault(k, 0));
                }
                c.add(r.fav());
                c.add(r.avgDist());
                c.add(r.avgLight());
                c.add(r.avgPost());
                c.add(r.frontPct());
                c.add(r.turnedS());
                c.add(r.avgFat());
                c.add(r.avgMood());
                c.add(r.topMood());
                for (String k : Mood.MOODS.keySet()) {
                    c.add(r.moodMix().getOrDefault(k, 0));
                }
                c.add(r.sample() ? 1 : 0);
                w.print(String.join(",", c.stream().map(Store::cell).toList()) + "\r\n");
            }
        }
        return rows.size();
    }

    public boolean hasSamples() {
        return query("SELECT 1 FROM session WHERE sample = 1 LIMIT 1", ResultSet::next);
    }

    public void deleteSamples() {
        update("DELETE FROM session WHERE sample = 1");
    }

    /** Seis sesiones de ejemplo en los días anteriores, marcadas como sample. */
    public void seedSamplesIfEmpty(LocalDateTime now) {
        if (query("SELECT 1 FROM session LIMIT 1", ResultSet::next)) {
            return;
        }
        int[][] data = {{3, 1, 2, 1, 108, 82, 66, 78, 22}, {5, 2, 1, 3, 135, 74, 61, 70, 31},
            {2, 0, 1, 2, 96, 88, 68, 84, 18}, {6, 3, 4, 4, 152, 69, 57, 63, 38},
            {1, 1, 0, 1, 64, 91, 70, 88, 15}, {4, 2, 2, 2, 121, 79, 63, 75, 27}};
        LocalDateTime midnight = now.toLocalDate().atStartOfDay();
        for (int i = 0; i < data.length; i++) {
            int[] r = data[i];
            int mins = r[4];
            int fav = r[5];
            LocalDateTime start = midnight.minusDays(6 - i).plusHours(9 + i % 3).plusMinutes(15);
            boolean esp = i % 4 == 3;
            long sid = startSession(start, esp ? "ESP32" : "WEBCAM", true);
            String[] kinds = {"dist", "light", "post", "brk", "head"};
            int[] counts = {r[0], r[1], r[2], r[3], i % 3};
            for (int k = 0; k < kinds.length; k++) {
                for (int j = 0; j < counts[k]; j++) {
                    addAlert(sid, kinds[k], start.plusMinutes(10 + j * 17L), null);
                }
            }
            Map<String, Object> stats = new LinkedHashMap<>();
            stats.put("avg_dist", r[6]);
            stats.put("avg_post", fav - 6);
            stats.put("front_pct", esp ? null : r[7]);
            stats.put("avg_fat", esp ? null : r[8]);
            if (!esp) {
                SampleMood sm = SAMPLE_MOODS.get(i);
                stats.put("avg_mood", sm.avg());
                stats.put("top_mood", sm.top());
                stats.put("mood_mix", sm.mix());
            }
            endSession(sid, start.plusMinutes(mins), mins * 60,
                    (int) Num.round(mins * 60 * (0.84 + i % 3 * 0.05)), (double) fav, stats);
        }
    }
}
