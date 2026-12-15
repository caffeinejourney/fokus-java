package es.fokus.core;

/**
 * Luz estimada a partir de la imagen de la webcam.
 *
 * <p>La cámara ajusta sola la exposición, así que el brillo medio de la imagen no mide la luz de la
 * habitación: con buena luz se queda en torno a 40-50 de 100. Solo baja de ahí cuando la cámara ya no
 * puede compensar (habitación oscura). Por eso el nivel se reescala para que ese punto cuente como luz
 * buena, se mira también el brillo de la cara y se detecta el contraluz (cara mucho más oscura que el fondo).
 */
public final class Light {
    private Light() {
    }

    public static final double DARK = 8.0;
    public static final double GOOD = 38.0;
    public static final double BACKLIT_RATIO = 0.6;
    public static final double BACKLIT_MIN_BG = 30.0;
    public static final int BACKLIT_CAP = 30;

    public record Estimate(int level, boolean backlit) {
    }

    public static int level(double bright) {
        return (int) Num.round(Num.clamp01((bright - DARK) / (GOOD - DARK)) * 100);
    }

    /** frameMean y faceMean de 0 a 100 (luminancia); faceMean puede ser null si no se ve la cara. */
    public static Estimate estimate(double frameMean, Double faceMean) {
        if (faceMean == null) {
            return new Estimate(level(frameMean), false);
        }
        boolean backlit = frameMean >= BACKLIT_MIN_BG && faceMean < BACKLIT_RATIO * frameMean;
        int lv = level((frameMean + faceMean) / 2);
        return new Estimate(backlit ? Math.min(lv, BACKLIT_CAP) : lv, backlit);
    }
}
