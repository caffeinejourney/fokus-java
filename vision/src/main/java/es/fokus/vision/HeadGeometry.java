package es.fokus.vision;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;

/**
 * Pose de la cabeza: rotación de la cara de referencia de MediaPipe a los puntos observados.
 *
 * <p>Se ajusta con Procrustes ponderado (método de cuaterniones de Horn) sobre los 33 puntos que usa
 * MediaPipe en su «geometry pipeline». Comparado con MediaPipe, el giro y el ladeo coinciden en ~1°;
 * la inclinación sale ~5,5° más baja de forma sistemática, así que se corrige.
 */
public final class HeadGeometry {
    /** Corrección de inclinación respecto a la matriz de MediaPipe, en grados. */
    public static final double PITCH_OFFSET_DEG = 5.5;

    private final double[][] canonical; // 468 × 3
    private final int[] ids;
    private final double[] weights;

    public HeadGeometry(double[][] canonical, int[] ids, double[] weights) {
        this.canonical = canonical;
        this.ids = ids;
        double sum = 0;
        for (double w : weights) {
            sum += w;
        }
        this.weights = new double[weights.length];
        for (int i = 0; i < weights.length; i++) {
            this.weights[i] = weights[i] / sum;
        }
    }

    /** Carga la cara de referencia que va dentro del programa (geometria.json). */
    public static HeadGeometry load() {
        try (InputStream in = HeadGeometry.class.getResourceAsStream("geometria.json")) {
            if (in == null) {
                throw new IllegalStateException("Falta geometria.json");
            }
            JsonNode g = new ObjectMapper().readTree(in);
            JsonNode v = g.get("vertices");
            double[][] can = new double[v.size()][3];
            for (int i = 0; i < v.size(); i++) {
                for (int k = 0; k < 3; k++) {
                    can[i][k] = v.get(i).get(k).asDouble();
                }
            }
            JsonNode b = g.get("basis");
            int[] ids = new int[b.size()];
            double[] w = new double[b.size()];
            for (int i = 0; i < b.size(); i++) {
                ids[i] = b.get(i).get(0).asInt();
                w[i] = b.get(i).get(1).asDouble();
            }
            return new HeadGeometry(can, ids, w);
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo leer geometria.json", e);
        }
    }

    /**
     * Matriz de rotación 3×3 de la cabeza (misma convención que la de MediaPipe), ya corregida.
     *
     * @param lm puntos normalizados [x, y, z] de la cara
     */
    public double[][] rotation(float[][] lm, int w, int h) {
        double[][] r = fit(lm, w, h);
        // R · Rx(δ): suma δ a la inclinación sin tocar el giro
        double d = Math.toRadians(PITCH_OFFSET_DEG);
        double c = Math.cos(d);
        double s = Math.sin(d);
        double[][] out = new double[3][3];
        for (int i = 0; i < 3; i++) {
            out[i][0] = r[i][0];
            out[i][1] = r[i][1] * c + r[i][2] * s;
            out[i][2] = -r[i][1] * s + r[i][2] * c;
        }
        return out;
    }

    /** Rotación óptima de la cara de referencia a los puntos (sin corrección). */
    double[][] fit(float[][] lm, int w, int h) {
        int n = ids.length;
        double[][] p = new double[n][3];
        double[][] c = new double[n][3];
        double[] mp = new double[3];
        double[] mc = new double[3];
        for (int i = 0; i < n; i++) {
            float[] q = lm[ids[i]];
            p[i][0] = (q[0] - 0.5) * w;
            p[i][1] = -(q[1] - 0.5) * h;
            p[i][2] = -q[2] * w;
            c[i] = canonical[ids[i]];
            for (int k = 0; k < 3; k++) {
                mp[k] += weights[i] * p[i][k];
                mc[k] += weights[i] * c[i][k];
            }
        }
        double[][] s = new double[3][3]; // S = Σ w · (c - mc)(p - mp)ᵀ
        for (int i = 0; i < n; i++) {
            for (int a = 0; a < 3; a++) {
                for (int b = 0; b < 3; b++) {
                    s[a][b] += weights[i] * (c[i][a] - mc[a]) * (p[i][b] - mp[b]);
                }
            }
        }
        return Rotations.horn(s);
    }

    /** Ángulos de una matriz de rotación en grados: inclinación, giro y ladeo (como en Fokus Python). */
    public static double[] angles(double[][] m) {
        return new double[]{
            Math.toDegrees(Math.atan2(m[2][1], m[2][2])),
            Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, -m[2][0])))),
            Math.toDegrees(Math.atan2(m[1][0], m[0][0]))};
    }
}
