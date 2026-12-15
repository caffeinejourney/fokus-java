package es.fokus.core;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;

/** Medidas a partir de los 478 puntos de la cara (coordenadas normalizadas 0-1). Sin dependencias de interfaz. */
public final class Face {
    private Face() {
    }

    /** Distancia media entre pupilas de un adulto, en cm. */
    public static final double IPD_CM = 6.3;

    /** Geometría de la cara en un fotograma. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Geo(
            double ipd,
            double ypos,
            @JsonProperty("pitch_ratio") double pitchRatio,
            double roll,
            double off,
            double ear,
            Double lid,
            double jaw,
            double pitch,
            double yaw,
            @JsonProperty("has_matrix") boolean hasMatrix) {
    }

    /** Orientación de la cabeza en grados: respecto a tu referencia y respecto a la cámara. */
    public record HeadPose(double yaw, double pitch, double roll, double camYaw, double camPitch) {
    }

    /** Clasificación de la orientación: clave, si hay que avisar, texto corto y explicación. */
    public record HeadInfo(String key, boolean bad, String text, String hint) {
    }

    /** Calibración: distancia medida con un metro, separación de pupilas en píxeles y postura de referencia. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Calibration(
            @JsonProperty("distance_cm") double distanceCm,
            @JsonProperty("ipd_px") double ipdPx,
            Geo base,
            @JsonProperty("updated_at") String updatedAt) {
    }

    private static double dist(float[][] lm, int i, int j, int w, int h) {
        double d = Math.hypot((lm[i][0] - lm[j][0]) * w, (lm[i][1] - lm[j][1]) * h);
        return d == 0 ? 1e-6 : d;
    }

    /**
     * Geometría de la cara: pupilas, giro, apertura de ojos y boca, y pose de la cabeza.
     *
     * @param lm     478 puntos [x, y, z] normalizados
     * @param blend  gestos (blendshapes) por nombre, o null
     * @param matrix matriz de rotación 3x3 de la cabeza, o null
     */
    public static Geo analyze(float[][] lm, int w, int h, Map<String, Float> blend, double[][] matrix) {
        double ax = lm[468][0] * w, ay = lm[468][1] * h;
        double bx = lm[473][0] * w, by = lm[473][1] * h;
        double noseX = lm[1][0] * w, noseY = lm[1][1] * h;
        double lcx = lm[234][0] * w, rcx = lm[454][0] * w;
        double halfW = Math.max(1.0, Math.abs(rcx - lcx) / 2);
        // desplazamiento horizontal de la nariz respecto al centro de la cara: + = giro hacia tu izquierda
        double off = (noseX - (lcx + rcx) / 2) / halfW;
        double ipd = Math.hypot(ax - bx, ay - by);
        if (ipd == 0) {
            ipd = 1e-6;
        }
        double eyeY = (ay + by) / 2;
        double faceH = dist(lm, 10, 152, w, h);
        double roll = Math.toDegrees(Math.atan2(by - ay, bx - ax));
        if (roll > 90) {
            roll -= 180;
        } else if (roll < -90) {
            roll += 180;
        }
        double ear = (dist(lm, 159, 145, w, h) / dist(lm, 33, 133, w, h)
                + dist(lm, 386, 374, w, h) / dist(lm, 263, 362, w, h)) / 2;

        Double lid = null;
        Double jaw = null;
        if (blend != null && blend.containsKey("eyeBlinkLeft") && blend.containsKey("eyeBlinkRight")) {
            lid = (blend.get("eyeBlinkLeft") + blend.get("eyeBlinkRight")) / 2.0;
        }
        if (blend != null && blend.containsKey("jawOpen")) {
            jaw = (double) blend.get("jawOpen");
        }
        if (jaw == null) {
            jaw = Math.min(1.0, dist(lm, 13, 14, w, h) / dist(lm, 61, 291, w, h) / 0.9);
        }

        double pitchRatio = (noseY - eyeY) / faceH;
        double pitch;
        double yaw;
        if (matrix != null) {
            pitch = Math.toDegrees(Math.atan2(matrix[2][1], matrix[2][2]));
            yaw = Math.toDegrees(Math.asin(Num.clamp(-matrix[2][0], -1, 1)));
        } else {
            pitch = pitchRatio * 200;
            yaw = 0.0;
        }
        return new Geo(ipd, eyeY / h, pitchRatio, roll, off, ear, lid, jaw, pitch, yaw, matrix != null);
    }

    private static int sgn(double v) {
        return v < 0 ? -1 : 1;
    }

    /**
     * Orientación de la cabeza respecto a la posición de referencia y respecto a la cámara.
     * La magnitud sale de la matriz de pose; el sentido, de los puntos (no depende de si el vídeo se ve en espejo).
     * + = hacia tu izquierda / hacia abajo.
     */
    public static HeadPose headPose(Geo g, Geo base) {
        double dOff = g.off() - base.off();
        double dYaw;
        double dPitch;
        double camYaw;
        double camPitch;
        if (g.hasMatrix() && base.hasMatrix()) {
            dYaw = Math.abs(g.yaw() - base.yaw());
            dPitch = Math.abs(g.pitch() - base.pitch());
            camYaw = Math.abs(g.yaw());
            camPitch = Math.abs(g.pitch());
        } else {
            dYaw = Math.abs(Math.toDegrees(Math.asin(Num.clamp(dOff / 0.9, -1, 1))));
            dPitch = Math.abs(g.pitchRatio() - base.pitchRatio()) * 200;
            camYaw = Math.abs(Math.toDegrees(Math.asin(Num.clamp(g.off() / 0.9, -1, 1))));
            camPitch = 0.0;
        }
        return new HeadPose(dYaw * sgn(dOff), dPitch * sgn(g.pitchRatio() - base.pitchRatio()),
                g.roll() - base.roll(), camYaw, camPitch);
    }

    /** Clasifica la orientación. Devuelve null si falta algún ángulo. */
    public static HeadInfo headInfo(Double yaw, Double pitch, Double roll, double headMax) {
        if (yaw == null || pitch == null || roll == null) {
            return null;
        }
        if (Math.abs(yaw) >= headMax) {
            return new HeadInfo("turn", true, "Girada a la " + side(yaw),
                    "Giras la cabeza " + Num.round(Math.abs(yaw)) + "° hacia tu " + side(yaw) + ".");
        }
        if (Math.abs(roll) >= 15) {
            return new HeadInfo("tilt", true, "Ladeada",
                    "Inclinas la cabeza " + Num.round(Math.abs(roll)) + "° hacia tu " + side(roll) + ".");
        }
        if (pitch >= 20) {
            return new HeadInfo("down", false, "Mirando abajo",
                    "Bajas la cabeza " + Num.round(pitch) + "°. Normal si miras el teclado.");
        }
        if (pitch <= -15) {
            return new HeadInfo("up", false, "Mirando arriba",
                    "Subes la cabeza " + Num.round(-pitch) + "°. ¿La pantalla está muy alta?");
        }
        return new HeadInfo("front", false, "De frente",
                "Giro " + Num.round(Math.abs(yaw)) + "° · inclinación " + Num.round(Math.abs(pitch))
                        + "° · ladeo " + Num.round(Math.abs(roll)) + "°.");
    }

    private static String side(double v) {
        return v > 0 ? "izquierda" : "derecha";
    }

    /** Con calibración, regla de tres con la distancia medida; sin ella, óptica típica de webcam. */
    public static double distanceCm(double ipdPx, int frameW, Calibration cal) {
        if (cal != null && cal.ipdPx() > 0) {
            return cal.distanceCm() * cal.ipdPx() / ipdPx;
        }
        return 0.75 * frameW * IPD_CM / ipdPx;
    }

    /** 100 = como en la posición de referencia; resta por ladeo, caída, avance e inclinación. */
    public static double postureScore(Geo g, Geo base) {
        double pen = Math.max(0.0, Math.abs(g.roll()) - 5) * 3
                + Math.max(0.0, g.ypos() - base.ypos() - 0.03) * 300
                + Math.max(0.0, g.ipd() / base.ipd() - 1.1) * 150
                + Math.max(0.0, Math.abs(g.pitchRatio() - base.pitchRatio()) - 0.03) * 400;
        return Num.clamp(100 - pen, 0, 100);
    }
}
