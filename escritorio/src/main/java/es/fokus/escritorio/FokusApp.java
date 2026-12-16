package es.fokus.escritorio;

import es.fokus.core.Store;
import es.fokus.vision.FaceLandmarker;
import es.fokus.vision.Image;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/**
 * Aplicación de escritorio.
 *
 * <p>Al abrir se elige perfil (o se crea): cada persona tiene su propio historial, ajustes y
 * calibración. Ver {@link Perfiles}.
 *
 * <p>{@code --selftest} comprueba que el modelo de visión carga y que una sesión simulada funciona
 * (con una base de datos en memoria), y cierra. {@code --captura=archivo.png} guarda una imagen de
 * la ventana a los pocos segundos de abrirla y cierra: sirve para revisar la interfaz.
 */
public class FokusApp extends Application {
    private Stage stage;
    private Scene scene;
    private Perfiles perfiles;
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
        this.stage = stage;
        perfiles = new Perfiles(dataDir());
        scene = new Scene(new javafx.scene.layout.StackPane(), 1280, 900);
        scene.getStylesheets().add(FokusApp.class.getResource("fokus.css").toExternalForm());
        stage.setScene(scene);
        stage.setMinWidth(1000);
        stage.setMinHeight(700);
        stage.setOnCloseRequest(e -> cerrarPerfil());
        mostrarPerfiles();
        stage.show();

        String captura = args.stream().filter(a -> a.startsWith("--captura=")).map(a -> a.substring(10))
                .findFirst().orElse(null);
        if (captura != null) {
            capturar(args, captura);
        }
    }

    /** Vuelve a la pantalla de perfiles (al arrancar y con «Cambiar de perfil»). */
    private void mostrarPerfiles() {
        cerrarPerfil();
        stage.setTitle("Fokus");
        scene.setRoot(new PantallaPerfiles(perfiles, this::abrir).root());
    }

    private void abrir(Perfiles.Perfil p) {
        try {
            store = new Store(perfiles.rutaDatos(p));
        } catch (RuntimeException e) {
            Alert a = new Alert(Alert.AlertType.ERROR, "No se pudo abrir el historial de este perfil: " + e.getMessage());
            a.initOwner(stage);
            a.showAndWait();
            return;
        }
        store.seedSamplesIfEmpty(LocalDateTime.now());
        ventana = new VentanaPrincipal(stage, store);
        ventana.setPerfil(p.nombre, this::mostrarPerfiles, () -> borrarPerfil(p));
        scene.setRoot(ventana.root());
        stage.setTitle("Fokus · " + p.nombre);
    }

    /** Guarda la sesión en curso, apaga la cámara y cierra la base de datos del perfil abierto. */
    private void cerrarPerfil() {
        if (ventana != null) {
            ventana.close();
            ventana = null;
        }
        if (store != null) {
            store.close();
            store = null;
        }
    }

    /** Pide la contraseña del perfil y, si es correcta, lo borra con todo su historial. */
    private void borrarPerfil(Perfiles.Perfil p) {
        Dialog<String> d = new Dialog<>();
        d.initOwner(stage);
        d.setTitle("Borrar perfil");
        d.setHeaderText("¿Borrar el perfil «" + p.nombre + "»?");
        PasswordField clave = new PasswordField();
        clave.setPromptText("Contraseña de " + p.nombre);
        Label texto = new Label("Se borrarán el perfil y todo su historial, ajustes y calibración. No se puede deshacer."
                + "\nEscribe la contraseña para confirmarlo.");
        texto.setWrapText(true);
        texto.setMaxWidth(420);
        d.getDialogPane().setContent(new VBox(10, texto, clave));
        ButtonType borrar = new ButtonType("Borrar perfil", ButtonBar.ButtonData.OK_DONE);
        d.getDialogPane().getButtonTypes().setAll(borrar, new ButtonType("Cancelar", ButtonBar.ButtonData.CANCEL_CLOSE));
        d.setResultConverter(b -> b == borrar ? clave.getText() : null);
        Platform.runLater(clave::requestFocus);
        String dada = d.showAndWait().orElse(null);
        if (dada == null) {
            return;
        }
        String problema = switch (perfiles.entrar(p, dada)) {
            case Perfiles.Dentro x -> null;
            case Perfiles.ClaveMal m -> "Contraseña incorrecta. No se ha borrado nada.";
            case Perfiles.Bloqueado b -> "Demasiados intentos. Espera " + b.segundos() + " s.";
        };
        if (problema != null) {
            ventana.toasts.show("No se ha borrado", problema, Colores.RED, 5000);
            return;
        }
        cerrarPerfil();
        try {
            perfiles.borrar(p);
        } catch (Exception e) {
            Alert a = new Alert(Alert.AlertType.ERROR, "No se pudo borrar del todo: " + e.getMessage());
            a.initOwner(stage);
            a.showAndWait();
        }
        mostrarPerfiles();
    }

    @Override
    public void stop() {
        cerrarPerfil();
    }

    /**
     * Solo para revisar la interfaz con {@code -Dfokus.datos} apuntando a una carpeta de pruebas:
     * {@code --pagina=perfiles} captura la pantalla de perfiles; el resto entra en un perfil de prueba
     * («semana», «ajustes», «sesion» en modo demostración o «asistente»).
     */
    private void capturar(List<String> args, String captura) throws Exception {
        String pagina = args.stream().filter(a -> a.startsWith("--pagina=")).map(a -> a.substring(9))
                .findFirst().orElse("");
        if (!"perfiles".equals(pagina)) {
            if (System.getProperty("fokus.datos") == null) {
                throw new IllegalStateException("--captura necesita -Dfokus.datos con una carpeta de pruebas");
            }
            Perfiles.Perfil p = perfiles.lista().stream().filter(x -> x.nombre.equals("Prueba")).findFirst()
                    .orElse(null);
            abrir(p != null ? p : perfiles.crear("Prueba", "prueba"));
            switch (pagina) {
                case "semana" -> ventana.go(1);
                case "ajustes" -> ventana.go(2);
                case "sesion" -> ventana.begin();
                case "asistente" -> ventana.openWizard(0);
                default -> { }
            }
        }
        Scene objetivo = "asistente".equals(pagina) ? ventana.wizard.stage().getScene() : scene;
        javafx.animation.PauseTransition t = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(5));
        t.setOnFinished(e -> {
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
            cerrarPerfil();
            Platform.exit();
        });
        t.play();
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
