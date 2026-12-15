package es.fokus.core;

import java.util.List;
import java.util.Locale;

/** Utilidades numéricas con el mismo comportamiento que la versión Python. */
public final class Num {
    private Num() {
    }

    public static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    public static double clamp01(double v) {
        return clamp(v, 0, 1);
    }

    /** Redondeo al par más cercano, como round() de Python. */
    public static long round(double v) {
        return (long) Math.rint(v);
    }

    /** Redondeo a un decimal. */
    public static double round1(double v) {
        return Math.rint(v * 10) / 10;
    }

    /** Redondeo a dos decimales. */
    public static double round2(double v) {
        return Math.rint(v * 100) / 100;
    }

    /** Mediana de una lista (media de los dos centrales si hay un número par). */
    public static double median(List<Double> xs) {
        double[] a = xs.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        if (a.length == 0) {
            throw new IllegalArgumentException("lista vacía");
        }
        int m = a.length / 2;
        return a.length % 2 == 1 ? a[m] : (a[m - 1] + a[m]) / 2;
    }

    /** Número sin decimales sobrantes: 60.0 → «60», 2.5 → «2.5» (como {:g} en Python). */
    public static String g(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) {
            return Long.toString((long) v);
        }
        String s = String.format(Locale.ROOT, "%.6g", v);
        if (s.contains(".") && !s.contains("e")) {
            s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        }
        return s;
    }
}
