package es.fokus.vision;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Compara la cadena Java con MediaPipe sobre fotos de prueba.
 *
 * <p>Solo corre si FOKUS_VALIDAR apunta a una carpeta con referencia.json (puntos, gestos y ángulos
 * de MediaPipe) y las imágenes en PNG. Las fotos no van en el repositorio.
 */
@EnabledIfEnvironmentVariable(named = "FOKUS_VALIDAR", matches = ".+")
class ValidacionMediaPipeTest {
    static Image read(File f) throws Exception {
        BufferedImage bi = ImageIO.read(f);
        int w = bi.getWidth();
        int h = bi.getHeight();
        byte[] b = new byte[w * h * 3];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int p = bi.getRGB(x, y);
                int o = (y * w + x) * 3;
                b[o] = (byte) (p >> 16);
                b[o + 1] = (byte) (p >> 8);
                b[o + 2] = (byte) p;
            }
        }
        return new Image(w, h, b);
    }

    @Test
    void coincideConMediaPipe() throws Exception {
        File dir = new File(System.getenv("FOKUS_VALIDAR"));
        JsonNode casos = new ObjectMapper().readTree(new File(dir, "referencia.json"));
        try (FaceLandmarker fl = new FaceLandmarker()) {
            for (JsonNode c : casos) {
                Image img = read(new File(dir, c.get("img").asText()));
                FaceLandmarker.Result r = fl.process(img, null);
                assertNotNull(r, "sin cara en " + c.get("img").asText());
                double err = 0;
                JsonNode lm = c.get("lm");
                for (int i = 0; i < 478; i++) {
                    err += Math.hypot((r.lm()[i][0] - lm.get(i).get(0).asDouble()) * img.w(),
                            (r.lm()[i][1] - lm.get(i).get(1).asDouble()) * img.h());
                }
                err /= 478;
                double maxBlend = 0;
                for (Map.Entry<String, Float> e : r.blend().entrySet()) {
                    maxBlend = Math.max(maxBlend, Math.abs(e.getValue() - c.get("blend").get(e.getKey()).asDouble()));
                }
                double[] a = HeadGeometry.angles(r.matrix());
                JsonNode ref = c.get("ang");
                // y una segunda pasada siguiendo la cara con los puntos anteriores
                FaceLandmarker.Result t = fl.process(img, r.lm());
                double errT = 0;
                for (int i = 0; i < 478; i++) {
                    errT += Math.hypot((t.lm()[i][0] - lm.get(i).get(0).asDouble()) * img.w(),
                            (t.lm()[i][1] - lm.get(i).get(1).asDouble()) * img.h());
                }
                errT /= 478;
                System.out.printf("%-28s puntos %.2f px (seguimiento %.2f) · gestos máx %.3f · "
                                + "inclinación %.1f/%.1f giro %.1f/%.1f ladeo %.1f/%.1f%n",
                        c.get("img").asText(), err, errT, maxBlend, a[0], ref.get(0).asDouble(), a[1],
                        ref.get(1).asDouble(), a[2], ref.get(2).asDouble());
                assertTrue(err < 3, "puntos demasiado lejos: " + err);
                assertTrue(errT < 4, "seguimiento demasiado lejos: " + errT);
                assertTrue(maxBlend < 0.25, "gestos demasiado distintos: " + maxBlend);
                assertEquals(ref.get(1).asDouble(), a[1], 4);
                assertEquals(ref.get(2).asDouble(), a[2], 4);
                assertEquals(ref.get(0).asDouble(), a[0], 6);
            }
        }
    }
}
