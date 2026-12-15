package es.fokus.escritorio;

import es.fokus.core.Num;
import es.fokus.core.Settings;
import es.fokus.vision.CameraWorker;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static es.fokus.escritorio.Colores.LINE;
import static es.fokus.escritorio.Colores.TEAL;
import static es.fokus.escritorio.Widgets.button;
import static es.fokus.escritorio.Widgets.label;
import static es.fokus.escritorio.Widgets.wrap;

/** Asistente de configuración: bienvenida → cómo medir → calibración en directo → resumen. */
class Asistente {
    static final int STEPS = 4;

    private final VentanaPrincipal main;
    private final Stage stage = new Stage();
    private final List<Region> barW = new ArrayList<>();
    private final StackPane stack = new StackPane();
    private final List<Node> pages = new ArrayList<>();
    private final Timeline poll;
    private int count;
    private String choice;
    private int current;

    private final Map<String, Widgets.OptionCard> opts = new LinkedHashMap<>();
    private Button chooseBtn;
    private final ImageView preview = new ImageView();
    private final Label previewOff = label("Abriendo la cámara…");
    private final List<Label> checks = new ArrayList<>();
    private Label countLbl;
    private Spinner<Integer> dist;
    private Label err;
    private Button demoBtn;
    private Button calBtn;
    private Label summary;

    Asistente(VentanaPrincipal main, int startStep) {
        this.main = main;
        this.choice = "cam".equals(main.s.source) ? "cam" : null;
        VBox v = new VBox(12);
        v.setPadding(new Insets(24, 28, 24, 28));
        v.setStyle("-fx-background-color: white;");
        HBox bars = new HBox(6);
        for (int i = 0; i < STEPS; i++) {
            Region b = new Region();
            b.setPrefHeight(5);
            b.setMinHeight(5);
            HBox.setHgrow(b, Priority.ALWAYS);
            barW.add(b);
            bars.getChildren().add(b);
        }
        pages.add(welcome());
        pages.add(choose());
        pages.add(calib());
        pages.add(done());
        v.getChildren().addAll(bars, stack);
        VBox.setVgrow(stack, Priority.ALWAYS);

        poll = new Timeline(new KeyFrame(Duration.millis(400), e -> poll()));
        poll.setCycleCount(Timeline.INDEFINITE);

        Scene scene = new Scene(v, 680, 560);
        scene.getStylesheets().add(Asistente.class.getResource("fokus.css").toExternalForm());
        stage.setScene(scene);
        stage.setTitle("Configurar Fokus");
        stage.initOwner(main.stage);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setMinWidth(620);
        stage.setOnHidden(e -> {
            poll.stop();
            main.wizardClosed();
        });
        go(startStep);
    }

    Stage stage() {
        return stage;
    }

    void show() {
        stage.show();
    }

    private void close() {
        stage.close();
    }

    // ---------------------------------------------------------------- pasos

    private VBox page(String title, String lead) {
        Label t = wrap(title, "h1");
        t.setStyle("-fx-font-size: 24px;");
        return new VBox(10, t, wrap(lead, "muted"));
    }

    private void actions(VBox v, Node... buttons) {
        Region gap = new Region();
        VBox.setVgrow(gap, Priority.ALWAYS);
        HBox h = new HBox(8);
        h.setAlignment(Pos.CENTER_RIGHT);
        h.getChildren().addAll(buttons);
        v.getChildren().addAll(gap, h);
    }

    private Node welcome() {
        VBox v = page("Trabaja mejor frente a la pantalla",
                "Fokus vigila cinco hábitos mientras trabajas y solo te avisa cuando hace falta.");
        GridPane g = new GridPane();
        g.setHgap(8);
        g.setVgap(8);
        String[][] items = {{"Distancia", "Que no te acerques demasiado."}, {"Luz", "Que no fuerces la vista."},
            {"Postura", "Que no te encorves."}, {"Cabeza", "Que no la tengas girada o ladeada."},
            {"Cansancio", "Que pares si te cuesta seguir."}, {"Pausas", "Que descanses a tiempo."}};
        for (int i = 0; i < items.length; i++) {
            VBox f = new VBox(2, label(items[i][0], "bold"), wrap(items[i][1], "muted"));
            f.getStyleClass().add("box");
            f.setMaxWidth(Double.MAX_VALUE);
            GridPane.setHgrow(f, Priority.ALWAYS);
            g.add(f, i % 2, i / 2);
        }
        Label note = wrap("Privacidad: la cámara se analiza en tu equipo. No se graba ni se envía ninguna imagen.");
        note.getStyleClass().add("privacy");
        v.getChildren().addAll(g, note);
        actions(v, button("Ahora no", "ghost", this::close), button("Empezar", "primary", () -> go(1)));
        return v;
    }

    private Node choose() {
        VBox v = page("¿Cómo quieres usar Fokus?", "Puedes cambiarlo después en Ajustes.");
        for (String key : List.of("cam", "sim")) {
            Widgets.OptionCard o = new Widgets.OptionCard(Settings.SOURCE_TITLES.get(key), Settings.SOURCE_HELP.get(key));
            o.setOnAction(e -> pick(key));
            opts.put(key, o);
            v.getChildren().add(o);
        }
        chooseBtn = button("Continuar", "primary", this::chosen);
        actions(v, button("Atrás", "ghost", () -> go(0)), chooseBtn);
        pick(choice);
        return v;
    }

    private Node calib() {
        VBox v = page("Vamos a conocerte", "Siéntate como te sientas para trabajar bien: espalda apoyada, la pantalla "
                + "a la altura de los ojos y mirándola de frente.");
        StackPane pv = new StackPane(previewOff, preview);
        pv.getStyleClass().add("preview");
        pv.setMinSize(320, 240);
        pv.setMaxSize(320, 240);
        VBox col = new VBox(6);
        for (int i = 0; i < 4; i++) {
            Label c = wrap("");
            checks.add(c);
            col.getChildren().add(c);
        }
        countLbl = label("", "h1");
        countLbl.setStyle("-fx-font-size: 56px; -fx-text-fill: " + TEAL + ";");
        countLbl.setMaxWidth(Double.MAX_VALUE);
        countLbl.setAlignment(Pos.CENTER);
        Region gap = new Region();
        VBox.setVgrow(gap, Priority.ALWAYS);
        col.getChildren().addAll(gap, countLbl);
        HBox.setHgrow(col, Priority.ALWAYS);
        HBox row = new HBox(16, pv, col);
        dist = new Spinner<>(30, 120, main.cal != null ? (int) main.cal.distanceCm() : 60);
        dist.setEditable(true);
        HBox d = new HBox(10, label("¿A qué distancia estás de la pantalla?", "bold"), dist, label("cm"));
        d.setAlignment(Pos.CENTER_LEFT);
        err = wrap("");
        err.getStyleClass().add("error-box");
        VentanaPrincipal.show(err, false);
        demoBtn = button("Usar el modo demostración", null, this::useDemo);
        VentanaPrincipal.show(demoBtn, false);
        calBtn = button("Calibrar", "primary", this::startCount);
        v.getChildren().addAll(row, d, label("Mídela con un metro. Si no tienes, deja 60: es lo habitual.", "muted"),
                err);
        actions(v, button("Atrás", "ghost", () -> go(1)), demoBtn, calBtn);
        return v;
    }

    private Node done() {
        VBox v = page("Todo listo", "Mientras trabajas, te avisaremos cuando:");
        summary = wrap("");
        summary.setStyle("-fx-line-spacing: 4px;");
        v.getChildren().addAll(summary, wrap("Todo lo que midas se guarda en «Mi semana». Puedes cambiar cuánto "
                + "esperamos antes de avisar en Ajustes → Avisos.", "muted"));
        actions(v, button("Cerrar", "ghost", this::close),
                button("Empezar mi primera sesión", "primary", this::startSession));
        return v;
    }

    // ---------------------------------------------------------------- lógica

    private void go(int i) {
        current = i;
        stack.getChildren().setAll(pages.get(i));
        for (int j = 0; j < barW.size(); j++) {
            barW.get(j).setStyle("-fx-background-color: " + (j <= i ? TEAL : LINE) + "; -fx-background-radius: 2;");
        }
        if (i == 2) {
            VentanaPrincipal.show(err, false);
            VentanaPrincipal.show(demoBtn, false);
            main.ensureCamera();
            poll.play();
        } else {
            poll.stop();
        }
        if (i == 3) {
            Settings s = main.s;
            String[] items = {"Estés a menos de " + Num.g(s.minDist) + " cm de la pantalla", "Haya poca luz",
                "Te encorves durante un rato", "Tengas la cabeza girada o ladeada un rato",
                "Se te vea cansado o se te cierren los ojos", "Toque descansar (cada " + s.pomoMin + " minutos)"};
            StringBuilder sb = new StringBuilder();
            for (String t : items) {
                sb.append("✓  ").append(t).append('\n');
            }
            summary.setText(sb.toString().strip());
        }
    }

    private void pick(String key) {
        choice = key;
        opts.forEach((k, o) -> o.setSelected(k.equals(key)));
        chooseBtn.setDisable(key == null);
    }

    private void chosen() {
        main.setSource(choice, true);
        go("cam".equals(choice) ? 2 : 3);
    }

    private void useDemo() {
        main.releaseCamera();
        main.setSource("sim", true);
        go(3);
    }

    void cameraFailed(String msg) {
        poll.stop();
        err.setText(msg);
        VentanaPrincipal.show(err, true);
        VentanaPrincipal.show(demoBtn, true);
        calBtn.setDisable(true);
    }

    void frame(WritableImage img) {
        if (current == 2) {
            preview.setImage(img);
        }
    }

    private void poll() {
        CameraWorker cam = main.cam;
        CameraWorker.PreviewState st = cam != null ? cam.previewState()
                : new CameraWorker.PreviewState(false, false, null, false, false);
        boolean lightOk = st.light() != null && st.light() >= main.s.minLight;
        Object[][] rows = {{st.ready(), "Cámara encendida", "Encendiendo la cámara…"},
            {st.face(), "Te vemos la cara", "Colócate frente a la cámara"},
            {st.front(), "Miras de frente", "Gira la cara hacia la pantalla"},
            {lightOk, "Hay luz suficiente", "Necesitamos un poco más de luz"}};
        for (int i = 0; i < rows.length; i++) {
            boolean ok = (boolean) rows[i][0];
            Label l = checks.get(i);
            l.setText((ok ? "✓  " : "○  ") + rows[i][ok ? 1 : 2]);
            l.setStyle(ok ? "-fx-text-fill: " + Colores.INK + ";" : "-fx-text-fill: #9aa9b8;");
        }
        calBtn.setDisable(!st.face() || count > 0);
    }

    private void startCount() {
        count = 3;
        calBtn.setDisable(true);
        countStep();
    }

    private void countStep() {
        if (count > 0) {
            countLbl.setText(String.valueOf(count));
            count--;
            PauseTransition p = new PauseTransition(Duration.seconds(1));
            p.setOnFinished(e -> countStep());
            p.play();
            return;
        }
        countLbl.setText("");
        if (main.calibrate(dist.getValue())) {
            go(3);
        } else {
            calBtn.setDisable(false);
        }
    }

    private void startSession() {
        stage.setOnHidden(null);
        poll.stop();
        stage.close();
        main.wizardClosed();
        main.startFromWizard();
    }
}
