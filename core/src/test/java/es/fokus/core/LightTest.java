package es.fokus.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LightTest {
    @Test
    void habitacionBienIluminadaCuentaComoBuena() {
        // con exposición automática una habitación con mucha luz da ~45 de brillo medio
        Light.Estimate e = Light.estimate(45, null);
        assertTrue(e.level() >= 90);
        assertFalse(e.backlit());
    }

    @Test
    void habitacionOscuraAvisa() {
        assertTrue(Light.estimate(15, null).level() < 35);
    }

    @Test
    void contraluzDetectado() {
        Light.Estimate e = Light.estimate(60, 25.0);
        assertTrue(e.backlit());
        assertTrue(e.level() <= 30);
    }

    @Test
    void caraBienIluminadaSinContraluz() {
        Light.Estimate e = Light.estimate(45, 50.0);
        assertFalse(e.backlit());
        assertTrue(e.level() >= 90);
    }
}
