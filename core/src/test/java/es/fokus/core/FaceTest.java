package es.fokus.core;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FaceTest {
    static float[][] landmarks(double ipdPx) {
        int w = 640;
        float[][] p = new float[478][];
        for (int i = 0; i < p.length; i++) {
            p[i] = new float[]{0.5f, 0.5f, 0f};
        }
        double cx = 0.5, cy = 0.45;
        p[468] = pt(cx - ipdPx / 2 / w, cy);
        p[473] = pt(cx + ipdPx / 2 / w, cy);
        p[1] = pt(cx, cy + 0.08);
        p[10] = pt(cx, cy - 0.15);
        p[152] = pt(cx, cy + 0.25);
        for (int[] ab : new int[][]{{33, 133}, {263, 362}, {61, 291}}) {
            p[ab[0]] = pt(cx - 0.05, cy);
            p[ab[1]] = pt(cx + 0.05, cy);
        }
        for (int[] ab : new int[][]{{159, 145}, {386, 374}}) {
            p[ab[0]] = pt(cx, cy - 0.01);
            p[ab[1]] = pt(cx, cy + 0.01);
        }
        p[13] = pt(cx, cy + 0.15);
        p[14] = pt(cx, cy + 0.16);
        return p;
    }

    private static float[] pt(double x, double y) {
        return new float[]{(float) x, (float) y, 0f};
    }

    @Test
    void laDistanciaEsInversaALaSeparacionDePupilas() {
        Face.Calibration cal = new Face.Calibration(60, 100, null, null);
        assertEquals(60, Face.distanceCm(100, 640, cal), 1e-9);
        assertEquals(40, Face.distanceCm(150, 640, cal), 1e-9);
        assertEquals(0.75 * 640 * 6.3 / 100, Face.distanceCm(100, 640, null), 1e-9);
    }

    @Test
    void analizaYPuntuaLaPostura() {
        Face.Geo g = Face.analyze(landmarks(100), 640, 480,
                Map.of("eyeBlinkLeft", 0.1f, "eyeBlinkRight", 0.3f, "jawOpen", 0.2f), null);
        assertEquals(100, g.ipd(), 1e-3);
        assertEquals(0.2, g.lid(), 1e-6);
        assertEquals(0.2, g.jaw(), 1e-6);
        assertEquals(100, Face.postureScore(g, g));
        Face.Geo closer = Face.analyze(landmarks(130), 640, 480, null, null);
        assertTrue(Face.postureScore(closer, g) < 100);
    }

    private static Face.Geo with(Face.Geo g, double off, double yaw, boolean matrix) {
        return new Face.Geo(g.ipd(), g.ypos(), g.pitchRatio(), g.roll(), off, g.ear(), g.lid(), g.jaw(),
                g.pitch(), yaw, matrix);
    }

    @Test
    void elSentidoDelGiroSaleDeLosPuntosYElTamanoDeLaMatriz() {
        Face.Geo a = Face.analyze(landmarks(100), 640, 480, null, null);
        Face.Geo base = new Face.Geo(a.ipd(), a.ypos(), a.pitchRatio(), a.roll(), a.off(), a.ear(), a.lid(),
                a.jaw(), 0.0, 0.0, true);
        Face.HeadPose left = Face.headPose(with(base, base.off() + 0.3, -30, true), base);
        Face.HeadPose right = Face.headPose(with(base, base.off() - 0.3, 30, true), base);
        assertEquals(30, left.yaw(), 1e-9);
        assertEquals(-30, right.yaw(), 1e-9);
        assertEquals(0, Face.headPose(base, base).yaw(), 1e-9);
        // sin matriz se estima con los puntos
        Face.Geo nomat = with(base, base.off(), base.yaw(), false);
        assertEquals(30, Face.headPose(with(nomat, nomat.off() + 0.45, nomat.yaw(), false), nomat).yaw(), 0.5);
    }

    @Test
    void clasificaLaOrientacion() {
        assertNull(Face.headInfo(null, 0.0, 0.0, 25));
        assertEquals("front", Face.headInfo(2.0, 3.0, 1.0, 25).key());
        Face.HeadInfo t = Face.headInfo(32.0, 0.0, 0.0, 25);
        assertEquals("turn", t.key());
        assertTrue(t.bad());
        assertEquals("Girada a la izquierda", t.text());
        assertEquals("Girada a la derecha", Face.headInfo(-32.0, 0.0, 0.0, 25).text());
        Face.HeadInfo tilt = Face.headInfo(0.0, 0.0, 18.0, 25);
        assertEquals("tilt", tilt.key());
        assertTrue(tilt.bad());
        Face.HeadInfo down = Face.headInfo(0.0, 25.0, 0.0, 25);
        assertEquals("down", down.key());   // mirar el teclado no es un problema
        assertFalse(down.bad());
        assertEquals("turn", Face.headInfo(20.0, 0.0, 0.0, 15).key());
    }
}
