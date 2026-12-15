package es.fokus.vision;

import es.fokus.core.Face;
import es.fokus.core.Fatigue;
import es.fokus.core.Light;
import es.fokus.core.Mood;
import es.fokus.core.Reading;
import nu.pattern.OpenCV;
import org.opencv.core.Mat;
import org.opencv.videoio.VideoCapture;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Captura de la webcam y análisis de la cara en un hilo aparte.
 *
 * <p>El vídeo no se guarda ni se envía: de cada fotograma solo salen números.
 */
public class CameraWorker implements Runnable {
    public static final int FPS = 10;
    public static final int PREVIEW_W = 320;
    public static final int PREVIEW_H = 240;

    /** Estado para el asistente de calibración: ¿se ve la cara, de frente y con luz? */
    public record PreviewState(boolean ready, boolean face, Integer light, boolean front, boolean hasModel) {
    }

    private record Last(int light, boolean backlit, boolean face, Double dist, Double post, Face.Geo geo,
                        Face.HeadPose head) {
    }

    private final int index;
    private Face.Calibration cal;
    private Face.Geo base;
    private final Fatigue.Tracker tracker = new Fatigue.Tracker();
    private final Mood.Tracker mood = new Mood.Tracker();
    private final Object lock = new Object();
    private Last last;
    private volatile boolean hasModel;
    private volatile boolean stop;
    private Thread thread;

    /** Fotograma de vista previa, en espejo y a 320×240. */
    public Consumer<Image> onFrame = f -> { };
    public Consumer<String> onStatus = s -> { };
    public Consumer<String> onFailed = s -> { };

    public CameraWorker(int index, Face.Calibration calibration) {
        this.index = index;
        this.cal = calibration;
        // las calibraciones antiguas no tienen la referencia de la cabeza: se toma al ver la cara
        this.base = calibration != null ? calibration.base() : null;
    }

    public void start() {
        thread = new Thread(this, "fokus-camara");
        thread.setDaemon(true);
        thread.start();
    }

    public void stop() {
        stop = true;
        if (thread != null) {
            try {
                thread.join(3000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public boolean hasModel() {
        return hasModel;
    }

    private static double now() {
        return System.nanoTime() / 1e9;
    }

    /** Pasa un fotograma de OpenCV (BGR) a una imagen RGB. */
    static Image fromMat(Mat bgr) {
        int w = bgr.cols();
        int h = bgr.rows();
        byte[] b = new byte[w * h * 3];
        bgr.get(0, 0, b);
        for (int i = 0; i < b.length; i += 3) {
            byte t = b[i];
            b[i] = b[i + 2];
            b[i + 2] = t;
        }
        return new Image(w, h, b);
    }

    @Override
    public void run() {
        try {
            OpenCV.loadLocally();
        } catch (Throwable e) {
            onFailed.accept("No se pudo cargar OpenCV: " + e.getMessage());
            return;
        }
        VideoCapture cap = new VideoCapture(index);
        if (!cap.isOpened()) {
            onFailed.accept("No se pudo abrir la cámara. Revisa el permiso de cámara del sistema "
                    + "o prueba otro número de cámara en Configuración.");
            return;
        }
        onStatus.accept("Cargando modelo de la cara…");
        FaceLandmarker landmarker = null;
        try {
            landmarker = new FaceLandmarker();
            hasModel = true;
            onStatus.accept("Cámara activa · " + (cal != null ? "calibrada" : "sin calibrar"));
        } catch (RuntimeException e) {
            onStatus.accept("Sin modelo de la cara (" + e.getMessage() + "): solo se mide la luz");
        }
        Mat mat = new Mat();
        float[][] prev = null;
        try {
            while (!stop) {
                if (!cap.read(mat) || mat.empty()) {
                    sleep(50);
                    continue;
                }
                double t = now();
                Image rgb = fromMat(mat);
                prev = analyze(rgb, landmarker, prev, t);
                onFrame.accept(rgb.resized(PREVIEW_W, PREVIEW_H).mirrored());
                long spent = (long) ((now() - t) * 1000);
                sleep(Math.max(1, 1000 / FPS - spent));
            }
        } finally {
            cap.release();
            mat.release();
            if (landmarker != null) {
                landmarker.close();
            }
        }
    }

    /**
     * Analiza un fotograma: luz, cara, distancia, postura, cabeza, ojos y gestos.
     *
     * @return los puntos de la cara para seguirla en el fotograma siguiente, o null
     */
    float[][] analyze(Image rgb, FaceLandmarker landmarker, float[][] prev, double t) {
        int w = rgb.w();
        int h = rgb.h();
        float[] lum = ImageOps.luminance(ImageOps.resize(rgb, 64, 48));
        double mean = mean(lum, 0, 0, 64, 48);
        Light.Estimate le = Light.estimate(mean, null);
        Last r = new Last(le.level(), false, false, null, null, null, null);
        float[][] next = null;
        if (landmarker != null) {
            FaceLandmarker.Result res;
            try {
                res = landmarker.track(rgb, prev);
            } catch (Exception e) {
                res = null;
            }
            if (res != null) {
                next = res.lm();
                Face.Geo g = Face.analyze(res.lm(), w, h, res.blend(), res.matrix());
                float minX = 1, maxX = 0, minY = 1, maxY = 0;
                for (float[] p : res.lm()) {
                    minX = Math.min(minX, p[0]);
                    maxX = Math.max(maxX, p[0]);
                    minY = Math.min(minY, p[1]);
                    maxY = Math.max(maxY, p[1]);
                }
                int x0 = (int) (clamp01(minX) * 64), x1 = (int) (clamp01(maxX) * 64);
                int y0 = (int) (clamp01(minY) * 48), y1 = (int) (clamp01(maxY) * 48);
                int light = le.level();
                boolean backlit = false;
                if (x1 - x0 >= 2 && y1 - y0 >= 2) {
                    Light.Estimate fe = Light.estimate(mean, mean(lum, x0, y0, x1, y1));
                    light = fe.level();
                    backlit = fe.backlit();
                }
                synchronized (lock) {
                    if (base == null) {
                        base = g;
                    }
                    r = new Last(light, backlit, true, Face.distanceCm(g.ipd(), w, cal), Face.postureScore(g, base),
                            g, Face.headPose(g, base));
                    tracker.feed(new Fatigue.EyeSample(g.lid(), g.ear(), g.jaw(), g.pitch(), g.yaw()), t);
                    mood.feed(res.blend(), g.jaw(), t);
                }
            } else {
                synchronized (lock) {
                    tracker.lostFace();
                }
            }
        }
        synchronized (lock) {
            last = r;
        }
        return next;
    }

    private static double clamp01(double v) {
        return Math.max(0, Math.min(1, v));
    }

    private static double mean(float[] lum, int x0, int y0, int x1, int y1) {
        double s = 0;
        int n = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                s += lum[y * 64 + x];
                n++;
            }
        }
        return n == 0 ? 0 : s / n;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** La lectura de este segundo para la sesión. */
    public Reading snapshot(double now) {
        synchronized (lock) {
            Last r = last;
            if (r == null) {
                Map<String, Object> flags = new LinkedHashMap<>();
                flags.put("faceDetected", false);
                flags.put("cameraReady", false);
                return new Reading(null, null, null, false, null, flags);
            }
            boolean present = hasModel ? r.face() : true;
            Fatigue.Reading fat = present && hasModel ? tracker.reading(now) : null;
            Mood.Reading m = r.face() && hasModel ? mood.reading(now) : null;
            Map<String, Object> flags = new LinkedHashMap<>();
            flags.put("faceDetected", r.face());
            flags.put("calibrated", cal != null);
            flags.put("landmarks", hasModel);
            flags.put("backlit", r.backlit());
            return new Reading(r.dist(), (double) r.light(), r.post(), present, fat, flags, r.head(), m);
        }
    }

    /** Segundos monotónicos que usa la cámara, para pasar a {@link #snapshot(double)}. */
    public static double clock() {
        return now();
    }

    public PreviewState previewState() {
        synchronized (lock) {
            Last r = last;
            if (r == null) {
                return new PreviewState(false, false, null, false, hasModel);
            }
            return new PreviewState(true, r.face(), r.light(), r.geo() != null && Math.abs(r.geo().off()) < 0.25,
                    hasModel);
        }
    }

    /** Toma la posición actual como referencia de distancia, postura y ojos. Devuelve null si no se ve la cara. */
    public Face.Calibration calibrate(double distCm) {
        synchronized (lock) {
            Last r = last;
            if (r == null || !r.face()) {
                return null;
            }
            Face.Geo g = r.geo();
            cal = new Face.Calibration(distCm, g.ipd(), g,
                    LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")));
            base = g;
            tracker.reset();
            mood.reset();
            return cal;
        }
    }
}
