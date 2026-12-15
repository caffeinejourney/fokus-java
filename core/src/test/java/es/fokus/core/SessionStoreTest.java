package es.fokus.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class SessionStoreTest {
    static final LocalDateTime T0 = LocalDateTime.of(2026, 12, 10, 10, 0, 0);

    @Test
    void avisaGuardaYTermina() {
        Store store = new Store();
        Settings s = new Settings();
        s.persistS = 3;
        Session sess = new Session(store, s, "SIMULATED", T0);
        SimSource sim = new SimSource(false, new Random(1));
        sim.d = 40; // muy cerca
        List<String> raised = new ArrayList<>();
        Session.TickResult r = null;
        for (int i = 0; i < 10; i++) {
            r = sess.tick(sim.read(i), i, T0.plusSeconds(i));
            raised.addAll(r.raised);
        }
        assertTrue(raised.contains("dist"));
        assertEquals("SIMULATED", r.payload.get("sourceMode"));
        assertNotNull(r.payload.get("fatigueScore"));
        assertTrue(sess.end(T0.plusSeconds(10)).saved());
        List<Store.SessionRow> rows = store.sessionsSince(T0.minusDays(1));
        assertEquals(1, rows.size());
        assertTrue(rows.get(0).counts().get("dist") >= 1);
        assertEquals(10, rows.get(0).durationS());
    }

    @Test
    void sigueLaAusencia() {
        Store store = new Store();
        Settings s = new Settings();
        s.awayS = 5;
        Session sess = new Session(store, s, "SIMULATED", T0);
        Reading away = new Reading(null, 50.0, null, false, null, Map.of());
        List<Session.TickResult> res = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            res.add(sess.tick(away, i, T0));
        }
        assertFalse(res.get(3).away);
        assertTrue(res.get(5).away);
        assertEquals(6, sess.awayS);
        assertEquals(0, sess.presentS);
    }

    @Test
    void unaSesionCortaSeDescarta() {
        Store store = new Store();
        Session sess = new Session(store, new Settings(), "SIMULATED", T0);
        assertFalse(sess.end(T0).saved());
        assertTrue(store.sessionsSince(T0.minusDays(1)).isEmpty());
    }

    @Test
    void ajustesIdaYVueltaYEjemplos() {
        Store store = new Store();
        Settings s = new Settings();
        s.minDist = 55;
        s.source = "cam";
        store.saveSettings(s);
        assertEquals(55, store.loadSettings().minDist);
        assertEquals("cam", store.loadSettings().source);
        store.seedSamplesIfEmpty(T0);
        assertEquals(6, store.sessionsSince(T0.minusDays(7)).size());
        store.deleteSamples();
        assertFalse(store.hasSamples());
    }

    @Test
    void avisaSiLaCabezaSigueGiradaYDaLosAngulos() {
        Store store = new Store();
        Settings s = new Settings();
        s.persistS = 3;
        Session sess = new Session(store, s, "SIMULATED", T0);
        SimSource sim = new SimSource(false, new Random(2));
        sim.yaw = 35;
        List<String> raised = new ArrayList<>();
        Session.TickResult r = null;
        for (int i = 0; i < 25; i++) {
            r = sess.tick(sim.read(i), i, T0.plusSeconds(i));
            raised.addAll(r.raised);
        }
        assertTrue(raised.contains("head")); // espera al menos 20 s aunque persist sea menor
        assertEquals("turn", r.payload.get("headPose"));
        assertTrue(((Number) r.payload.get("headYawDeg")).doubleValue() > 25);
        assertNotNull(r.payload.get("headToCameraDeg"));
        assertTrue(((Number) sess.stats().get("front_pct")).doubleValue() < 50);
    }

    @Test
    void laSesionEnCursoSeGuardaYSeVeEnEstadisticas() {
        Store store = new Store();
        Session sess = new Session(store, new Settings(), "SIMULATED", T0);
        SimSource sim = new SimSource(false, new Random(3));
        for (int i = 0; i < 12; i++) {
            sess.tick(sim.read(i), i, T0.plusSeconds(i));
        }
        Store.SessionRow row = store.sessionsSince(T0.minusDays(1)).get(0); // sin pulsar «Terminar»
        assertTrue(row.live());
        assertEquals(10, row.durationS());
        assertNotNull(row.avgDist());
        Store.LastMinutes lm = store.lastSessionMinutes();
        assertTrue(lm.info().live());
        assertFalse(lm.minutes().isEmpty());
        assertNotNull(lm.minutes().get(0).h());
        store.closeOpenSessions(); // simulamos un cierre inesperado
        row = store.sessionsSince(T0.minusDays(1)).get(0);
        assertFalse(row.live());
        assertEquals(10, row.durationS());
    }

    @Test
    void seMigraUnaBaseDeDatosDeLaV01(@TempDir Path tmp) throws Exception {
        Path path = tmp.resolve("old.db");
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + path); Statement st = c.createStatement()) {
            st.execute("CREATE TABLE session (id INTEGER PRIMARY KEY, start_at TEXT NOT NULL, end_at TEXT,"
                    + " source_mode TEXT NOT NULL, alert_count INTEGER NOT NULL DEFAULT 0, duration_s INTEGER,"
                    + " present_s INTEGER, posture_fav REAL, sample INTEGER NOT NULL DEFAULT 0)");
            st.execute("INSERT INTO session (start_at, end_at, source_mode, duration_s) VALUES"
                    + " ('2026-12-09T10:00:00', '2026-12-09T11:00:00', 'WEBCAM', 3600)");
        }
        try (Store store = new Store(path)) {
            List<Store.SessionRow> rows = store.sessionsSince(LocalDateTime.of(2026, 12, 1, 0, 0));
            assertEquals(1, rows.size());
            assertEquals(3600, rows.get(0).durationS());
            assertNull(rows.get(0).frontPct());
            Path out = tmp.resolve("out.csv");
            assertEquals(1, store.exportCsv(out));
            String text = Files.readString(out, StandardCharsets.UTF_8);
            assertTrue(text.startsWith("﻿"));
            assertTrue(text.contains("cabeza_frente_pct"));
            assertTrue(text.contains("2026-12-09T10:00:00,WEBCAM,3600"));
        }
    }

    @Test
    void daElAnimoGuardaLaMezclaYAvisaSiHayTension() {
        Store store = new Store();
        Session sess = new Session(store, new Settings(), "SIMULATED", T0);
        SimSource sim = new SimSource(false, new Random(4));
        sim.mood = "happy";
        Session.TickResult r = null;
        for (int i = 0; i < 20; i++) {
            r = sess.tick(sim.read(i), i, T0.plusSeconds(i));
        }
        assertEquals("happy", r.payload.get("moodLabel"));
        assertTrue(((Number) r.payload.get("moodValence")).doubleValue() > 60);
        sim.mood = "tense";
        List<String> raised = new ArrayList<>();
        for (int i = 20; i < 160; i++) {
            r = sess.tick(sim.read(i), i, T0.plusSeconds(i));
            raised.addAll(r.raised);
        }
        assertEquals("tense", r.payload.get("moodLabel"));
        assertEquals(1, raised.stream().filter("mood"::equals).count());
        sess.end(T0.plusSeconds(160));
        Store.SessionRow row = store.sessionsSince(T0.minusDays(1)).get(0);
        assertEquals("tense", row.topMood());
        assertTrue(row.moodMix().get("happy") >= 15);
        assertNotNull(row.avgMood());
        assertTrue(store.lastSessionMinutes().minutes().stream().anyMatch(m -> m.a() != null));
        assertTrue(Mood.MOODS.keySet().containsAll(row.moodMix().keySet()));
    }

    @Test
    void laCalibracionSeGuardaYSeBorra() {
        Store store = new Store();
        assertNull(store.loadCalibration());
        Face.Geo g = Face.analyze(FaceTest.landmarks(100), 640, 480, null, null);
        store.saveCalibration(new Face.Calibration(60, 100, g, "2026-12-10T10:00:00"));
        Face.Calibration c = store.loadCalibration();
        assertEquals(60, c.distanceCm());
        assertEquals(g.ipd(), c.base().ipd(), 1e-9);
        store.saveCalibration(null);
        assertNull(store.loadCalibration());
    }
}
