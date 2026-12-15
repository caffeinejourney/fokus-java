package es.fokus.core;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class MoodTest {
    static final Map<String, Double> NEUTRAL = new LinkedHashMap<>();

    static {
        Object[] kv = {"mouthSmileLeft", 0.05, "mouthSmileRight", 0.05, "mouthFrownLeft", 0.02, "mouthFrownRight", 0.02,
            "browDownLeft", 0.05, "browDownRight", 0.05, "browInnerUp", 0.08, "browOuterUpLeft", 0.03,
            "browOuterUpRight", 0.03, "mouthPressLeft", 0.05, "mouthPressRight", 0.05, "noseSneerLeft", 0.0,
            "noseSneerRight", 0.0, "eyeWideLeft", 0.03, "eyeWideRight", 0.03};
        for (int i = 0; i < kv.length; i += 2) {
            NEUTRAL.put((String) kv[i], (Double) kv[i + 1]);
        }
    }

    static Map<String, Double> face(Object... kv) {
        Map<String, Double> b = new HashMap<>(NEUTRAL);
        for (int i = 0; i < kv.length; i += 2) {
            b.put((String) kv[i], (Double) kv[i + 1]);
        }
        return b;
    }

    static double feed(Mood.Tracker tr, double t, double seconds, Map<String, Double> blend, double jaw) {
        int fps = 10;
        for (int i = 0; i < (int) (seconds * fps); i++) {
            tr.feed(blend, jaw, t + (double) i / fps);
        }
        return t + seconds;
    }

    static double feed(Mood.Tracker tr, double t, double seconds, Map<String, Double> blend) {
        return feed(tr, t, seconds, blend, 0.05);
    }

    @Test
    void necesitaReferenciaNeutraYLuegoLeeGestos() {
        Mood.Tracker tr = new Mood.Tracker();
        double t = feed(tr, 0, 3, NEUTRAL);
        assertTrue(tr.reading(t).calibLeft() > 0);
        t = feed(tr, t, 8, NEUTRAL);
        assertEquals("calm", Mood.topMood(tr.reading(t).scores()));
        t = feed(tr, t, 4, face("mouthSmileLeft", 0.6, "mouthSmileRight", 0.6));
        assertEquals("happy", Mood.topMood(tr.reading(t).scores()));
        t = feed(tr, t, 4, face("browDownLeft", 0.45, "browDownRight", 0.45, "mouthPressLeft", 0.35,
                "mouthPressRight", 0.35));
        assertEquals("tense", Mood.topMood(tr.reading(t).scores()));
    }

    @Test
    void laReferenciaEsPersonal() {
        Mood.Tracker tr = new Mood.Tracker();
        Map<String, Double> resting = face("mouthFrownLeft", 0.3, "mouthFrownRight", 0.3);
        double t = feed(tr, 0, 12, resting);
        t = feed(tr, t, 4, resting);
        assertEquals("calm", Mood.topMood(tr.reading(t).scores()));
    }

    @Test
    void ignoraLosBostezos() {
        Mood.Tracker tr = new Mood.Tracker();
        double t = feed(tr, 0, 12, NEUTRAL);
        t = feed(tr, t, 4, face("eyeWideLeft", 0.6, "eyeWideRight", 0.6, "browInnerUp", 0.5), 0.8);
        assertEquals("calm", Mood.topMood(tr.reading(t).scores()));
    }

    static Map<String, Double> z(Object... kv) {
        Map<String, Double> m = new LinkedHashMap<>();
        for (String k : Mood.FEATURES) {
            m.put(k, 0.0);
        }
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], (Double) kv[i + 1]);
        }
        return m;
    }

    @Test
    void intensidadesYValencia() {
        assertEquals("focus", Mood.topMood(Mood.scores(z("bdown", 0.15))));
        assertEquals("low", Mood.topMood(Mood.scores(z("frown", 0.25, "binner", 0.1))));
        assertEquals("surprise", Mood.topMood(Mood.scores(z("wide", 0.3, "binner", 0.2, "bouter", 0.2))));
        long happy = Mood.valence(Mood.scores(z("smile", 0.4)));
        long neutral = Mood.valence(Mood.scores(z()));
        long low = Mood.valence(Mood.scores(z("frown", 0.3)));
        assertTrue(happy > 80);
        assertEquals(50, neutral);
        assertTrue(neutral > low);
    }

    @Test
    void laEtiquetaTardaUnosSegundosEnCambiar() {
        Mood.Labeler lab = new Mood.Labeler();
        Map<String, Double> calm = Map.of("happy", 0.1);
        Map<String, Double> happy = Map.of("happy", 0.9);
        assertEquals("calm", lab.update(calm));
        List<String> seq = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            seq.add(lab.update(happy));
        }
        assertEquals(List.of("calm", "calm", "happy"), seq);
        assertEquals("happy", lab.update(calm)); // un instante no basta para volver
    }

    @Test
    void losSensoresNoDanAnimo() {
        assertNull(new SimSource(true, new Random(5)).read(0).mood());
    }
}
