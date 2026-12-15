package es.fokus.vision;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import java.io.IOException;
import java.io.InputStream;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * La cadena del Face Landmarker de MediaPipe, con sus tres modelos convertidos a ONNX:
 * detector de caras (BlazeFace, 128 px) → 478 puntos de la cara (256 px) → 52 gestos (blendshapes).
 *
 * <p>Con los puntos del fotograma anterior se sigue la cara sin volver a detectarla, como MediaPipe.
 * No es seguro usarla desde varios hilos a la vez.
 */
public class FaceLandmarker implements AutoCloseable {
    /** Índices de los 146 puntos que usa el modelo de gestos. */
    static final int[] SUBSET = {0, 1, 4, 5, 6, 7, 8, 10, 13, 14, 17, 21, 33, 37, 39, 40, 46, 52, 53, 54, 55, 58, 61,
        63, 65, 66, 67, 70, 78, 80, 81, 82, 84, 87, 88, 91, 93, 95, 103, 105, 107, 109, 127, 132, 133, 136, 144, 145,
        146, 148, 149, 150, 152, 153, 154, 155, 157, 158, 159, 160, 161, 162, 163, 168, 172, 173, 176, 178, 181, 185,
        191, 195, 197, 234, 246, 249, 251, 263, 267, 269, 270, 276, 282, 283, 284, 285, 288, 291, 293, 295, 296, 297,
        300, 308, 310, 311, 312, 314, 317, 318, 321, 323, 324, 332, 334, 336, 338, 356, 361, 362, 365, 373, 374, 375,
        377, 378, 379, 380, 381, 382, 384, 385, 386, 387, 388, 389, 390, 397, 398, 400, 402, 405, 409, 415, 454, 466,
        468, 469, 470, 471, 472, 473, 474, 475, 476, 477};

    /** Nombres de los 52 gestos, en el orden del modelo. */
    public static final String[] NAMES = {"_neutral", "browDownLeft", "browDownRight", "browInnerUp",
        "browOuterUpLeft", "browOuterUpRight", "cheekPuff", "cheekSquintLeft", "cheekSquintRight", "eyeBlinkLeft",
        "eyeBlinkRight", "eyeLookDownLeft", "eyeLookDownRight", "eyeLookInLeft", "eyeLookInRight", "eyeLookOutLeft",
        "eyeLookOutRight", "eyeLookUpLeft", "eyeLookUpRight", "eyeSquintLeft", "eyeSquintRight", "eyeWideLeft",
        "eyeWideRight", "jawForward", "jawLeft", "jawOpen", "jawRight", "mouthClose", "mouthDimpleLeft",
        "mouthDimpleRight", "mouthFrownLeft", "mouthFrownRight", "mouthFunnel", "mouthLeft", "mouthLowerDownLeft",
        "mouthLowerDownRight", "mouthPressLeft", "mouthPressRight", "mouthPucker", "mouthRight", "mouthRollLower",
        "mouthRollUpper", "mouthShrugLower", "mouthShrugUpper", "mouthSmileLeft", "mouthSmileRight",
        "mouthStretchLeft", "mouthStretchRight", "mouthUpperUpLeft", "mouthUpperUpRight", "noseSneerLeft",
        "noseSneerRight"};

    static final int DET = 128;
    static final int LM = 256;
    static final float[][] ANCHORS = anchors();

    /** Cara detectada: puntuación, caja y 6 puntos clave, en coordenadas normalizadas de la imagen. */
    public record Detection(float score, float x0, float y0, float x1, float y1, float[][] kps) {
    }

    /** Región girada de la cara: centro y tamaño normalizados, giro en radianes. */
    public record Roi(double cx, double cy, double w, double h, double rot) {
    }

    /**
     * Resultado de un fotograma.
     *
     * @param lm       478 puntos [x, y, z] normalizados
     * @param presence confianza de que hay una cara (0-1)
     * @param blend    52 gestos por nombre (0-1)
     * @param matrix   rotación 3×3 de la cabeza
     * @param roi      región usada para recortar la cara
     */
    public record Result(float[][] lm, float presence, Map<String, Float> blend, double[][] matrix, Roi roi) {
    }

    private final OrtEnvironment env = OrtEnvironment.getEnvironment();
    private final OrtSession det;
    private final OrtSession lm;
    private final OrtSession bs;
    private final HeadGeometry geometry = HeadGeometry.load();

    public FaceLandmarker() {
        try {
            OrtSession.SessionOptions o = new OrtSession.SessionOptions();
            o.setIntraOpNumThreads(2);
            det = env.createSession(resource("face_detector.onnx"), o);
            lm = env.createSession(resource("face_landmarks_detector.onnx"), o);
            bs = env.createSession(resource("face_blendshapes.onnx"), o);
        } catch (OrtException e) {
            throw new IllegalStateException("No se pudieron cargar los modelos de la cara", e);
        }
    }

    private static byte[] resource(String name) {
        try (InputStream in = FaceLandmarker.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalStateException("Falta el modelo " + name);
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void close() {
        try {
            det.close();
            lm.close();
            bs.close();
        } catch (OrtException ignored) {
            // al cerrar no hay nada más que hacer
        }
    }

    static float[][] anchors() {
        List<float[]> out = new ArrayList<>();
        int[][] layers = {{8, 2}, {16, 6}};
        for (int[] l : layers) {
            int f = DET / l[0];
            for (int y = 0; y < f; y++) {
                for (int x = 0; x < f; x++) {
                    for (int k = 0; k < l[1]; k++) {
                        out.add(new float[]{(x + 0.5f) / f, (y + 0.5f) / f});
                    }
                }
            }
        }
        return out.toArray(new float[0][]);
    }

    private static float sigmoid(float v) {
        return (float) (1 / (1 + Math.exp(-v)));
    }

    private float[] run(OrtSession s, String input, float[] data, long[] shape, String output) throws OrtException {
        try (OnnxTensor t = OnnxTensor.createTensor(env, FloatBuffer.wrap(data), shape);
             OrtSession.Result r = s.run(Map.of(input, t))) {
            FloatBuffer fb = ((OnnxTensor) r.get(output).orElseThrow()).getFloatBuffer();
            float[] out = new float[fb.remaining()];
            fb.get(out);
            return out;
        }
    }

    // ---------- detección ----------

    /** Busca la cara más clara de la imagen, o null si no hay ninguna. */
    public Detection detect(Image img) throws OrtException {
        int w = img.w();
        int h = img.h();
        double s = (double) DET / Math.max(w, h);
        int nw = (int) Math.rint(w * s);
        int nh = (int) Math.rint(h * s);
        int x0 = (int) ((DET - nw) / 2.0);
        int y0 = (int) ((DET - nh) / 2.0);
        float[] small = ImageOps.resize(img, nw, nh);
        float[] t = new float[DET * DET * 3];
        java.util.Arrays.fill(t, -1f); // relleno negro ya normalizado a [-1, 1]
        for (int y = 0; y < nh; y++) {
            for (int x = 0; x < nw; x++) {
                int src = (y * nw + x) * 3;
                int dst = ((y + y0) * DET + (x + x0)) * 3;
                for (int k = 0; k < 3; k++) {
                    t[dst + k] = small[src + k] / 127.5f - 1;
                }
            }
        }
        long[] shape = {1, DET, DET, 3};
        float[] reg;
        float[] cls;
        try (OnnxTensor in = OnnxTensor.createTensor(env, FloatBuffer.wrap(t), shape);
             OrtSession.Result r = det.run(Map.of("input", in))) {
            reg = floats(r, "regressors");
            cls = floats(r, "classificators");
        }
        List<Detection> dets = new ArrayList<>();
        for (int i = 0; i < ANCHORS.length; i++) {
            float sc = sigmoid(Math.max(-100f, Math.min(100f, cls[i])));
            if (sc < 0.5f) {
                continue;
            }
            float ax = ANCHORS[i][0];
            float ay = ANCHORS[i][1];
            int o = i * 16;
            float cx = reg[o] / DET + ax;
            float cy = reg[o + 1] / DET + ay;
            float bw = reg[o + 2] / DET;
            float bh = reg[o + 3] / DET;
            float[][] kps = new float[6][2];
            for (int k = 0; k < 6; k++) {
                kps[k][0] = reg[o + 4 + 2 * k] / DET + ax;
                kps[k][1] = reg[o + 5 + 2 * k] / DET + ay;
            }
            dets.add(new Detection(sc, cx - bw / 2, cy - bh / 2, cx + bw / 2, cy + bh / 2, kps));
        }
        if (dets.isEmpty()) {
            return null;
        }
        Detection best = weightedNms(dets, 0.3f);
        // quitar el letterbox: coordenadas normalizadas de la imagen original
        float ox = (float) x0 / DET;
        float oy = (float) y0 / DET;
        float sx = (float) nw / DET;
        float sy = (float) nh / DET;
        float[][] kps = new float[6][2];
        for (int k = 0; k < 6; k++) {
            kps[k][0] = (best.kps()[k][0] - ox) / sx;
            kps[k][1] = (best.kps()[k][1] - oy) / sy;
        }
        return new Detection(best.score(), (best.x0() - ox) / sx, (best.y0() - oy) / sy, (best.x1() - ox) / sx,
                (best.y1() - oy) / sy, kps);
    }

    private static float[] floats(OrtSession.Result r, String name) throws OrtException {
        FloatBuffer fb = ((OnnxTensor) r.get(name).orElseThrow()).getFloatBuffer();
        float[] out = new float[fb.remaining()];
        fb.get(out);
        return out;
    }

    static float iou(Detection a, Detection b) {
        float ix = Math.max(0, Math.min(a.x1(), b.x1()) - Math.max(a.x0(), b.x0()));
        float iy = Math.max(0, Math.min(a.y1(), b.y1()) - Math.max(a.y0(), b.y0()));
        float inter = ix * iy;
        float u = (a.x1() - a.x0()) * (a.y1() - a.y0()) + (b.x1() - b.x0()) * (b.y1() - b.y0()) - inter;
        return u > 0 ? inter / u : 0;
    }

    /** Fusiona las detecciones que solapan con la mejor, ponderadas por su puntuación. */
    static Detection weightedNms(List<Detection> dets, float thr) {
        List<Detection> sorted = new ArrayList<>(dets);
        sorted.sort(Comparator.comparingDouble(d -> -d.score()));
        Detection first = sorted.get(0);
        float tot = 0;
        float x0 = 0, y0 = 0, x1 = 0, y1 = 0;
        float[][] kps = new float[6][2];
        for (Detection d : sorted) {
            if (iou(first, d) <= thr) {
                continue;
            }
            float s = d.score();
            tot += s;
            x0 += s * d.x0();
            y0 += s * d.y0();
            x1 += s * d.x1();
            y1 += s * d.y1();
            for (int k = 0; k < 6; k++) {
                kps[k][0] += s * d.kps()[k][0];
                kps[k][1] += s * d.kps()[k][1];
            }
        }
        for (int k = 0; k < 6; k++) {
            kps[k][0] /= tot;
            kps[k][1] /= tot;
        }
        return new Detection(first.score(), x0 / tot, y0 / tot, x1 / tot, y1 / tot, kps);
    }

    // ---------- región de la cara ----------

    static Roi rect(double cx, double cy, double bw, double bh, float[] p0, float[] p1, int w, int h) {
        double ang = -Math.atan2(-(p1[1] - p0[1]) * h, (p1[0] - p0[0]) * w);
        ang = ((ang + Math.PI) % (2 * Math.PI) + 2 * Math.PI) % (2 * Math.PI) - Math.PI;
        double side = Math.max(bw * w, bh * h) * 1.5;
        return new Roi(cx, cy, side / w, side / h, ang);
    }

    static Roi roiFromDetection(Detection d, int w, int h) {
        return rect((d.x0() + d.x1()) / 2, (d.y0() + d.y1()) / 2, d.x1() - d.x0(), d.y1() - d.y0(),
                d.kps()[0], d.kps()[1], w, h);
    }

    static Roi roiFromLandmarks(float[][] lm, int w, int h) {
        float x0 = Float.MAX_VALUE, x1 = -Float.MAX_VALUE, y0 = Float.MAX_VALUE, y1 = -Float.MAX_VALUE;
        for (float[] p : lm) {
            x0 = Math.min(x0, p[0]);
            x1 = Math.max(x1, p[0]);
            y0 = Math.min(y0, p[1]);
            y1 = Math.max(y1, p[1]);
        }
        return rect((x0 + x1) / 2.0, (y0 + y1) / 2.0, x1 - x0, y1 - y0, lm[33], lm[263], w, h);
    }

    // ---------- puntos y gestos ----------

    /** Recorta la región, la pasa por el modelo de puntos y devuelve los 478 puntos y la confianza. */
    public float[][] landmarks(Image img, Roi roi, float[] presence) throws OrtException {
        int w = img.w();
        int h = img.h();
        double cx = roi.cx() * w, cy = roi.cy() * h, rw = roi.w() * w, rh = roi.h() * h;
        double c = Math.cos(roi.rot()), s = Math.sin(roi.rot());
        double ux = rw / LM, uy = rh / LM;
        double[][] a = {
            {c * ux, -s * uy, cx - (c * rw - s * rh) / 2},
            {s * ux, c * uy, cy - (s * rw + c * rh) / 2}};
        float[] crop = ImageOps.warpInverse(img, a, LM);
        for (int i = 0; i < crop.length; i++) {
            crop[i] /= 255f;
        }
        float[] pts;
        float pres;
        try (OnnxTensor in = OnnxTensor.createTensor(env, FloatBuffer.wrap(crop), new long[]{1, LM, LM, 3});
             OrtSession.Result r = lm.run(Map.of("input_12", in))) {
            pts = floats(r, "Identity");
            pres = sigmoid(floats(r, "Identity_1")[0]);
        }
        if (presence != null) {
            presence[0] = pres;
        }
        float[][] out = new float[478][3];
        for (int i = 0; i < 478; i++) {
            double x = pts[i * 3] / LM - 0.5;
            double y = pts[i * 3 + 1] / LM - 0.5;
            out[i][0] = (float) ((c * x - s * y) * roi.w() + roi.cx());
            out[i][1] = (float) ((s * x + c * y) * roi.h() + roi.cy());
            out[i][2] = (float) (pts[i * 3 + 2] / LM * roi.w());
        }
        return out;
    }

    /** Los 52 gestos a partir de los puntos. */
    public Map<String, Float> blendshapes(float[][] pts, int w, int h) throws OrtException {
        float[] in = new float[SUBSET.length * 2];
        for (int i = 0; i < SUBSET.length; i++) {
            in[i * 2] = pts[SUBSET[i]][0] * w;
            in[i * 2 + 1] = pts[SUBSET[i]][1] * h;
        }
        float[] out = run(bs, "serving_default_input_points:0", in, new long[]{1, SUBSET.length, 2},
                "StatefulPartitionedCall:0");
        Map<String, Float> m = new LinkedHashMap<>();
        for (int i = 0; i < NAMES.length; i++) {
            m.put(NAMES[i], out[i]);
        }
        return m;
    }

    /**
     * Analiza un fotograma. Con los puntos del fotograma anterior (prev) sigue la cara sin detectarla de nuevo.
     *
     * @return el resultado, o null si no hay cara
     */
    public Result process(Image img, float[][] prev) throws OrtException {
        int w = img.w();
        int h = img.h();
        Roi roi;
        if (prev != null) {
            roi = roiFromLandmarks(prev, w, h);
        } else {
            Detection d = detect(img);
            if (d == null) {
                return null;
            }
            roi = roiFromDetection(d, w, h);
        }
        float[] pres = new float[1];
        float[][] pts = landmarks(img, roi, pres);
        if (pres[0] < 0.5f) {
            return null;
        }
        return new Result(pts, pres[0], blendshapes(pts, w, h), geometry.rotation(pts, w, h), roi);
    }

    /** Como {@link #process(Image, float[][])}, pero si se pierde la cara al seguirla, vuelve a buscarla. */
    public Result track(Image img, float[][] prev) throws OrtException {
        Result r = process(img, prev);
        if (r == null && prev != null) {
            r = process(img, null);
        }
        return r;
    }
}
