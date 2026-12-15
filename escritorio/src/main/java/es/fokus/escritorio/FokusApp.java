package es.fokus.escritorio;

import es.fokus.core.Store;
import es.fokus.vision.FaceLandmarker;
import es.fokus.vision.Image;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/**
 * Aplicación de escritorio.
 *
 * <p>{@code --selftest} comprueba que el modelo de visión carga y que una sesión simulada funciona
 * (con una base de datos en memoria), y cierra. {@code --captura=archivo.png} guarda una imagen de
 * la ventana a los pocos segundos de abrirla y cierra: sirve para revisar la interfaz.
 */
public class FokusApp extends Application {
    private Store store;
    private VentanaPrincipal ventana;

    /** Carpeta de datos, la misma que usa la versión en Python, así las dos comparten historial. */
    static Path dataDir() throws Exception {
        String propia = System.getProperty("fokus.datos");
        if (propia != null) {
            return Files.createDirectories(Path.of(propia));
        }
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        Path home = Path.of(System.getProperty("user.home"));
        Path d;
        if (os.contains("mac")) {
            d = home.resolve("Library/Application Support/Fokus");
        } else if (os.contains("win")) {
            String appData = System.getenv("APPDATA");
            d = (appData != null ? Path.of(appData) : home).resolve("Fokus");
        } else {
            String xdg = System.getenv("XDG_DATA_HOME");
            d = (xdg != null ? Path.of(xdg) : home.resolve(".local/share")).resolve("fokus");
        }
        Files.createDirectories(d);
        return d;
    }

    @Override
    public void start(Stage stage) throws Exception {
        List<String> args = getParameters().getRaw();
        if (args.contains("--selftest")) {
            int code = selftest(stage);
            Platform.exit();
            System.exit(code);
            return;
        }
        String captura = args.stream().filter(a -> a.startsWith("--captura=")).map(a -> a.substring(10))
                .findFirst().orElse(null);

        store = new Store(dataDir().resolve("fokus.db"));
        store.seedSamplesIfEmpty(LocalDateTime.now());
        ventana = new VentanaPrincipal(stage, store);
        Scene scene = new Scene(ventana.root(), 1280, 900);
        scene.getStylesheets().add(FokusApp.class.getResource("fokus.css").toExternalForm());
        stage.setScene(scene);
        stage.setTitle("Fokus");
        stage.setMinWidth(1000);
        stage.setMinHeight(700);
        stage.setOnCloseRequest(e -> ventana.close());
        stage.show();

        if (captura != null) {
            // solo para revisar la interfaz: «semana», «ajustes», «sesion» (demostración) o «asistente»
            String pagina = args.stream().filter(a -> a.startsWith("--pagina=")).map(a -> a.substring(9))
                    .findFirst().orElse("");
            switch (pagina) {
                case "semana" -> ventana.go(1);
                case "ajustes" -> ventana.go(2);
                case "sesion" -> ventana.begin();
                case "asistente" -> ventana.openWizard(0);
                default -> { }
            }
            Scene objetivo = "asistente".equals(pagina) ? ventana.wizard.stage().getScene() : scene;
            javafx.animation.PauseTransition p = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(6));
            p.setOnFinished(e -> {
                try {
                    var img = objetivo.snapshot(null);
                    int w = (int) img.getWidth(), h = (int) img.getHeight();
                    var out = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
                    var px = img.getPixelReader();
                    for (int y = 0; y < h; y++) {
                        for (int x = 0; x < w; x++) {
                            out.setRGB(x, y, px.getArgb(x, y));
                        }
                    }
                    javax.imageio.ImageIO.write(out, "png", Path.of(captura).toFile());
                } catch (Exception ex) {
                    ex.printStackTrace();
                }
                ventana.close();
                Platform.exit();
            });
            p.play();
        }
    }

    @Override
    public void stop() {
        if (store != null) {
            store.close();
        }
    }

    private static int selftest(Stage stage) {
        try (FaceLandmarker lm = new FaceLandmarker(); Store mem = new Store()) {
            FaceLandmarker.Result r = lm.process(new Image(640, 480, new byte[640 * 480 * 3]), null);
            if (r != null) {
                throw new AssertionError("en una imagen negra no debería haber cara");
            }
            mem.seedSamplesIfEmpty(LocalDateTime.now());
            VentanaPrincipal w = new VentanaPrincipal(stage, mem);
            w.root();
            w.begin();
            for (int i = 0; i < 6; i++) {
                w.tick();
            }
            if (!w.hasSession() || w.sessionSeconds() != 6) {
                throw new AssertionError("la sesión debería llevar 6 s y lleva " + w.sessionSeconds());
            }
            w.end();
            int n = mem.sessionsSince(LocalDateTime.of(2000, 1, 1, 0, 0)).size();
            if (n != 7) {
                throw new AssertionError("se esperaban 7 sesiones y hay " + n);
            }
            System.out.println("selftest OK");
            return 0;
        } catch (Throwable t) {
            t.printStackTrace();
            return 1;
        }
    }
}
