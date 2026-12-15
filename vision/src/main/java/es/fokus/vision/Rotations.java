package es.fokus.vision;

/** Álgebra pequeña para la pose: rotación óptima por cuaterniones (Horn, 1987). */
final class Rotations {
    private Rotations() {
    }

    /**
     * Rotación R que mejor lleva los puntos a a los puntos b, dada S = Σ w·a·bᵀ (ya centrados).
     * Siempre es una rotación propia (sin reflexión), igual que Kabsch con la corrección del signo.
     */
    static double[][] horn(double[][] s) {
        double sxx = s[0][0], sxy = s[0][1], sxz = s[0][2];
        double syx = s[1][0], syy = s[1][1], syz = s[1][2];
        double szx = s[2][0], szy = s[2][1], szz = s[2][2];
        double[][] n = {
            {sxx + syy + szz, syz - szy, szx - sxz, sxy - syx},
            {syz - szy, sxx - syy - szz, sxy + syx, szx + sxz},
            {szx - sxz, sxy + syx, -sxx + syy - szz, syz + szy},
            {sxy - syx, szx + sxz, syz + szy, -sxx - syy + szz}};
        double[] q = largestEigenvector(n);
        double w = q[0], x = q[1], y = q[2], z = q[3];
        return new double[][]{
            {w * w + x * x - y * y - z * z, 2 * (x * y - w * z), 2 * (x * z + w * y)},
            {2 * (x * y + w * z), w * w - x * x + y * y - z * z, 2 * (y * z - w * x)},
            {2 * (x * z - w * y), 2 * (y * z + w * x), w * w - x * x - y * y + z * z}};
    }

    /** Vector propio (normalizado) del mayor valor propio de una matriz simétrica, por Jacobi. */
    static double[] largestEigenvector(double[][] m) {
        int n = m.length;
        double[][] a = new double[n][];
        for (int i = 0; i < n; i++) {
            a[i] = m[i].clone();
        }
        double[][] v = new double[n][n];
        for (int i = 0; i < n; i++) {
            v[i][i] = 1;
        }
        for (int sweep = 0; sweep < 100; sweep++) {
            double off = 0;
            for (int p = 0; p < n; p++) {
                for (int q = p + 1; q < n; q++) {
                    off += a[p][q] * a[p][q];
                }
            }
            if (off < 1e-22) {
                break;
            }
            for (int p = 0; p < n; p++) {
                for (int q = p + 1; q < n; q++) {
                    if (Math.abs(a[p][q]) < 1e-300) {
                        continue;
                    }
                    double theta = (a[q][q] - a[p][p]) / (2 * a[p][q]);
                    double t = Math.signum(theta) / (Math.abs(theta) + Math.sqrt(theta * theta + 1));
                    if (theta == 0) {
                        t = 1;
                    }
                    double c = 1 / Math.sqrt(t * t + 1);
                    double s = t * c;
                    for (int k = 0; k < n; k++) {
                        double akp = a[k][p], akq = a[k][q];
                        a[k][p] = c * akp - s * akq;
                        a[k][q] = s * akp + c * akq;
                    }
                    for (int k = 0; k < n; k++) {
                        double apk = a[p][k], aqk = a[q][k];
                        a[p][k] = c * apk - s * aqk;
                        a[q][k] = s * apk + c * aqk;
                    }
                    for (int k = 0; k < n; k++) {
                        double vkp = v[k][p], vkq = v[k][q];
                        v[k][p] = c * vkp - s * vkq;
                        v[k][q] = s * vkp + c * vkq;
                    }
                }
            }
        }
        int best = 0;
        for (int i = 1; i < n; i++) {
            if (a[i][i] > a[best][best]) {
                best = i;
            }
        }
        double[] out = new double[n];
        double norm = 0;
        for (int k = 0; k < n; k++) {
            out[k] = v[k][best];
            norm += out[k] * out[k];
        }
        norm = Math.sqrt(norm);
        for (int k = 0; k < n; k++) {
            out[k] /= norm;
        }
        return out;
    }
}
