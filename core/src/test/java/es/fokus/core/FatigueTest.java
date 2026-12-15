package es.fokus.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FatigueTest {
    private static double feed(Fatigue.Tracker tr, double t, double seconds, double lid, double jaw, double pitch) {
        int fps = 10;
        for (int i = 0; i < (int) (seconds * fps); i++) {
            tr.feed(new Fatigue.EyeSample(lid, 0.3, jaw, pitch, 0.0), t + (double) i / fps);
        }
        return t + seconds;
    }

    private static double feed(Fatigue.Tracker tr, double t, double seconds) {
        return feed(tr, t, seconds, 0.1, 0.0, 0.0);
    }

    private static double feedLid(Fatigue.Tracker tr, double t, double seconds, double lid) {
        return feed(tr, t, seconds, lid, 0.0, 0.0);
    }

    @Test
    void necesitaLineaBasePrimero() {
        Fatigue.Tracker tr = new Fatigue.Tracker(5);
        feed(tr, 0, 2);
        assertEquals(3, tr.reading(2).calibLeft);
    }

    @Test
    void cuentaParpadeosYParpadeosLentos() {
        Fatigue.Tracker tr = new Fatigue.Tracker(2);
        double t = feed(tr, 0, 3);
        for (int i = 0; i < 6; i++) {
            t = feedLid(tr, t, 0.2, 0.95);  // parpadeo normal
            t = feed(tr, t, 2);
        }
        t = feedLid(tr, t, 0.5, 0.95);      // parpadeo lento / microsueño
        t = feed(tr, t, 1);
        Fatigue.Reading f = tr.reading(t);
        assertTrue(f.blinkRate > 0);
        assertTrue(f.longBlinks > 0);
        assertEquals(1, f.micro);
    }

    @Test
    void mirarAbajoNoCuentaComoOjosCerrados() {
        Fatigue.Tracker tr = new Fatigue.Tracker(2);
        double t = feed(tr, 0, 3);
        t = feed(tr, t, 10, 0.9, 0.0, 25);  // mirando al teclado: párpados bajos
        Fatigue.Reading f = tr.reading(t);
        assertEquals(0, f.closedFor);
        assertEquals(0, f.perclos);
        assertTrue(f.valid < 0.5);
    }

    @Test
    void cierreContinuoDaSegundosCerrados() {
        Fatigue.Tracker tr = new Fatigue.Tracker(2);
        double t = feed(tr, 0, 3);
        t = feedLid(tr, t, 3, 0.95);
        assertTrue(tr.reading(t).closedFor >= 2.5);
    }

    @Test
    void bostezoYCabezada() {
        Fatigue.Tracker tr = new Fatigue.Tracker(2);
        double t = feed(tr, 0, 3);
        t = feed(tr, t, 2, 0.1, 0.8, 0);     // bostezo
        t = feedLid(tr, t, 0.5, 0.95);       // ojos cerrados...
        t = feed(tr, t, 1, 0.95, 0.0, 20);   // ...y cae la cabeza
        t = feed(tr, t, 1);                  // vuelve
        Fatigue.Reading f = tr.reading(t);
        assertEquals(1, f.yawns);
        assertEquals(1, f.nods);
    }

    @Test
    void puntuacionYNiveles() {
        Fatigue.Reading calm = new Fatigue.Reading();
        calm.perclos = 3;
        calm.blinkRate = 15;
        calm.blinkMs = 150;
        Fatigue.Score a = Fatigue.score(calm, 10);
        assertTrue(a.score() < 5);
        assertTrue(a.why().isEmpty());

        Fatigue.Reading tired = new Fatigue.Reading();
        tired.perclos = 25;
        tired.longBlinks = 6;
        tired.blinkMs = 420;
        tired.yawns = 3;
        tired.micro = 2;
        tired.nods = 1;
        Fatigue.Score b = Fatigue.score(tired, 120);
        assertEquals(100, b.score(), 1e-9);
        assertEquals(2, b.why().size());
        assertEquals("Atento", Fatigue.level(10));
        assertEquals("Muy cansado", Fatigue.level(80));
    }
}
