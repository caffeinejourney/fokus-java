package es.fokus.vision;

/**
 * Operaciones de imagen que necesita el detector, con el mismo criterio de píxel que OpenCV
 * (centros de píxel en +0,5 al redimensionar; coordenadas enteras en la transformación afín).
 */
public final class ImageOps {
    private ImageOps() {
    }

    /** Redimensiona con interpolación bilineal (como cv2.resize con INTER_LINEAR). Devuelve w·h·3 valores 0-255. */
    public static float[] resize(Image src, int nw, int nh) {
        float[] out = new float[nw * nh * 3];
        double sx = (double) src.w() / nw;
        double sy = (double) src.h() / nh;
        int[] x0 = new int[nw];
        int[] x1 = new int[nw];
        float[] fx = new float[nw];
        for (int x = 0; x < nw; x++) {
            double v = (x + 0.5) * sx - 0.5;
            int i = (int) Math.floor(v);
            float f = (float) (v - i);
            if (i < 0) {
                i = 0;
                f = 0;
            }
            if (i >= src.w() - 1) {
                i = src.w() - 1;
                f = 0;
            }
            x0[x] = i;
            x1[x] = Math.min(i + 1, src.w() - 1);
            fx[x] = f;
        }
        byte[] p = src.rgb();
        int w = src.w();
        for (int y = 0; y < nh; y++) {
            double v = (y + 0.5) * sy - 0.5;
            int j = (int) Math.floor(v);
            float fy = (float) (v - j);
            if (j < 0) {
                j = 0;
                fy = 0;
            }
            if (j >= src.h() - 1) {
                j = src.h() - 1;
                fy = 0;
            }
            int j1 = Math.min(j + 1, src.h() - 1);
            for (int x = 0; x < nw; x++) {
                int a = (j * w + x0[x]) * 3;
                int b = (j * w + x1[x]) * 3;
                int c = (j1 * w + x0[x]) * 3;
                int d = (j1 * w + x1[x]) * 3;
                float f = fx[x];
                int o = (y * nw + x) * 3;
                for (int k = 0; k < 3; k++) {
                    float top = (p[a + k] & 0xff) * (1 - f) + (p[b + k] & 0xff) * f;
                    float bot = (p[c + k] & 0xff) * (1 - f) + (p[d + k] & 0xff) * f;
                    out[o + k] = top * (1 - fy) + bot * fy;
                }
            }
        }
        return out;
    }

    /**
     * Recorte con transformación afín inversa (como cv2.warpAffine con WARP_INVERSE_MAP y borde negro):
     * el píxel (u, v) del resultado sale del punto (a00·u + a01·v + a02, a10·u + a11·v + a12) del original.
     * Devuelve size·size·3 valores 0-255.
     */
    public static float[] warpInverse(Image src, double[][] a, int size) {
        float[] out = new float[size * size * 3];
        byte[] p = src.rgb();
        int w = src.w();
        int h = src.h();
        for (int v = 0; v < size; v++) {
            for (int u = 0; u < size; u++) {
                double x = a[0][0] * u + a[0][1] * v + a[0][2];
                double y = a[1][0] * u + a[1][1] * v + a[1][2];
                int i = (int) Math.floor(x);
                int j = (int) Math.floor(y);
                float fx = (float) (x - i);
                float fy = (float) (y - j);
                int o = (v * size + u) * 3;
                if (i < -1 || j < -1 || i >= w || j >= h) {
                    continue; // fuera: negro
                }
                for (int k = 0; k < 3; k++) {
                    float p00 = px(p, w, h, i, j, k);
                    float p10 = px(p, w, h, i + 1, j, k);
                    float p01 = px(p, w, h, i, j + 1, k);
                    float p11 = px(p, w, h, i + 1, j + 1, k);
                    out[o + k] = (p00 * (1 - fx) + p10 * fx) * (1 - fy) + (p01 * (1 - fx) + p11 * fx) * fy;
                }
            }
        }
        return out;
    }

    private static float px(byte[] p, int w, int h, int x, int y, int k) {
        if (x < 0 || y < 0 || x >= w || y >= h) {
            return 0f;
        }
        return p[(y * w + x) * 3 + k] & 0xff;
    }

    /** Luminancia (0-100) de cada píxel de una imagen ya redimensionada: w·h valores. */
    public static float[] luminance(float[] rgb) {
        float[] out = new float[rgb.length / 3];
        for (int i = 0; i < out.length; i++) {
            out[i] = (0.2126f * rgb[i * 3] + 0.7152f * rgb[i * 3 + 1] + 0.0722f * rgb[i * 3 + 2]) / 2.55f;
        }
        return out;
    }
}
