package es.fokus.vision;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VisionTest {
    @Test
    void hay896Anclas() {
        assertEquals(896, FaceLandmarker.ANCHORS.length);
        assertArrayEquals(new float[]{0.5f / 16, 0.5f / 16}, FaceLandmarker.ANCHORS[0]);
        assertArrayEquals(new float[]{7.5f / 8, 7.5f / 8}, FaceLandmarker.ANCHORS[895]);
    }

    private static double[][] rot(double ax, double ay, double az) {
        double[][] x = {{1, 0, 0}, {0, Math.cos(ax), -Math.sin(ax)}, {0, Math.sin(ax), Math.cos(ax)}};
        double[][] y = {{Math.cos(ay), 0, Math.sin(ay)}, {0, 1, 0}, {-Math.sin(ay), 0, Math.cos(ay)}};
        double[][] z = {{Math.cos(az), -Math.sin(az), 0}, {Math.sin(az), Math.cos(az), 0}, {0, 0, 1}};
        return mul(z, mul(y, x));
    }

    private static double[][] mul(double[][] a, double[][] b) {
        double[][] c = new double[3][3];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                for (int k = 0; k < 3; k++) {
                    c[i][j] += a[i][k] * b[k][j];
                }
            }
        }
        return c;
    }

    @Test
    void hornRecuperaUnaRotacionConocida() {
        double[][] r = rot(0.3, -0.5, 0.2);
        double[][] pts = {{1, 0, 0}, {0, 2, 0}, {0, 0, 3}, {1, 1, 1}, {-2, 0.5, 1}, {0.3, -1, 2}};
        double[] mean = new double[3];
        for (double[] p : pts) {
            for (int k = 0; k < 3; k++) {
                mean[k] += p[k] / pts.length;
            }
        }
        double[][] s = new double[3][3];
        for (double[] p : pts) {
            double[] a = {p[0] - mean[0], p[1] - mean[1], p[2] - mean[2]};
            double[] b = new double[3];
            for (int i = 0; i < 3; i++) {
                for (int k = 0; k < 3; k++) {
                    b[i] += r[i][k] * a[k] * 2.5; // con escala: no debe afectar a la rotación
                }
            }
            for (int i = 0; i < 3; i++) {
                for (int j = 0; j < 3; j++) {
                    s[i][j] += a[i] * b[j];
                }
            }
        }
        double[][] got = Rotations.horn(s);
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                assertEquals(r[i][j], got[i][j], 1e-9);
            }
        }
        double[] ang = HeadGeometry.angles(got);
        assertEquals(Math.toDegrees(0.3), ang[0], 1e-6);
        assertEquals(Math.toDegrees(-0.5), ang[1], 1e-6);
        assertEquals(Math.toDegrees(0.2), ang[2], 1e-6);
    }

    @Test
    void laCorreccionDeInclinacionSoloTocaLaInclinacion() {
        HeadGeometry g = HeadGeometry.load();
        float[][] lm = new float[478][3];
        // cara de referencia proyectada sin girar: la pose debe salir a cero (más la corrección)
        double[][] can = new double[468][];
        try {
            var f = HeadGeometry.class.getDeclaredField("canonical");
            f.setAccessible(true);
            can = (double[][]) f.get(g);
        } catch (ReflectiveOperationException e) {
            fail(e);
        }
        int w = 640;
        int h = 480;
        for (int i = 0; i < 468; i++) {
            lm[i][0] = (float) (can[i][0] * 10 / w + 0.5);
            lm[i][1] = (float) (-can[i][1] * 10 / h + 0.5);
            lm[i][2] = (float) (-can[i][2] * 10 / w);
        }
        double[] ang = HeadGeometry.angles(g.rotation(lm, w, h));
        assertEquals(HeadGeometry.PITCH_OFFSET_DEG, ang[0], 1e-3);
        assertEquals(0, ang[1], 1e-3);
        assertEquals(0, ang[2], 1e-3);
    }

    @Test
    void redimensionarAlMismoTamanoNoCambiaNada() {
        byte[] px = new byte[4 * 3 * 3];
        for (int i = 0; i < px.length; i++) {
            px[i] = (byte) (i * 7);
        }
        Image img = new Image(4, 3, px);
        float[] out = ImageOps.resize(img, 4, 3);
        for (int i = 0; i < px.length; i++) {
            assertEquals(px[i] & 0xff, out[i], 1e-4);
        }
        assertEquals(img.rgb()[0], img.mirrored().mirrored().rgb()[0]);
    }

    @Test
    void elRecorteConIdentidadCopiaYFueraEsNegro() {
        byte[] px = new byte[2 * 2 * 3];
        java.util.Arrays.fill(px, (byte) 200);
        Image img = new Image(2, 2, px);
        float[] out = ImageOps.warpInverse(img, new double[][]{{1, 0, 0}, {0, 1, 0}}, 4);
        assertEquals(200, out[0], 1e-4);
        assertEquals(0, out[(3 * 4 + 3) * 3], 1e-4);
    }

    @Test
    void nmsFusionaLasQueSolapan() {
        float[][] k = new float[6][2];
        FaceLandmarker.Detection a = new FaceLandmarker.Detection(0.9f, 0f, 0f, 1f, 1f, k);
        FaceLandmarker.Detection b = new FaceLandmarker.Detection(0.6f, 0.1f, 0.1f, 1.1f, 1.1f, k);
        FaceLandmarker.Detection c = new FaceLandmarker.Detection(0.8f, 5f, 5f, 6f, 6f, k);
        FaceLandmarker.Detection m = FaceLandmarker.weightedNms(List.of(b, c, a), 0.3f);
        assertEquals(0.9f, m.score());
        assertEquals(0.6f * 0.1f / 1.5f, m.x0(), 1e-6);
    }

    @Test
    void sinCaraNoDevuelveNada() throws Exception {
        try (FaceLandmarker fl = new FaceLandmarker()) {
            assertNull(fl.process(new Image(320, 240, new byte[320 * 240 * 3]), null));
        }
    }
}
