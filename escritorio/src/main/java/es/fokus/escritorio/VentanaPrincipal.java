package es.fokus.escritorio;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import es.fokus.core.Alerts;
import es.fokus.core.Face;
import es.fokus.core.Fatigue;
import es.fokus.core.Mood;
import es.fokus.core.Num;
import es.fokus.core.Reading;
import es.fokus.core.Session;
import es.fokus.core.Settings;
import es.fokus.core.SimSource;
import es.fokus.core.Store;
import es.fokus.vision.CameraWorker;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.io.File;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

import static es.fokus.escritorio.Colores.AMBER;
import static es.fokus.escritorio.Colores.MUTE;
import static es.fokus.escritorio.Colores.NAVY;
import static es.fokus.escritorio.Colores.RED;
import static es.fokus.escritorio.Colores.TEAL;
import static es.fokus.escritorio.Colores.VIOLET;
import static es.fokus.escritorio.Widgets.button;
import static es.fokus.escritorio.Widgets.card;
import static es.fokus.escritorio.Widgets.label;
import static es.fokus.escritorio.Widgets.spacer;
import static es.fokus.escritorio.Widgets.wrap;

/** Ventana principal: «Ahora» (estado en vivo), «Mi semana» (resumen guardado) y «Ajustes». */
public class VentanaPrincipal {
    /** Campo de las opciones avanzadas: clave, nombre, ayuda, mínimo, máximo y paso. */
    record Field(String key, String title, String help, double lo, double hi, double step) {
    }

    static final List<Field> FIELDS = List.of(
            new Field("min_dist", "Distancia mínima", "En centímetros. Por debajo te avisamos.", 30, 120, 1),
            new Field("min_light", "Luz mínima", "Nivel de 0 a 100 en la imagen de la cámara.", 0, 100, 1),
            new Field("pos_min", "Postura mínima", "Puntuación de 0 a 100 respecto a tu calibración.", 0, 100, 1),
            new Field("head_max", "Giro de cabeza máximo", "Grados hacia un lado antes de avisar.", 10, 60, 1),
            new Field("persist_s", "Espera antes de avisar", "Segundos que debe durar un problema.", 1, 60, 1),
            new Field("cooldown_s", "Tiempo entre avisos", "Segundos mínimos entre dos avisos del mismo tipo.", 5, 600, 1),
            new Field("sleep_s", "Ojos cerrados", "Segundos seguidos para el aviso de sueño.", 1, 10, 0.5),
            new Field("fat_max", "Nivel de cansancio para avisar", "De 0 a 100. Más bajo, avisa antes.", 20, 100, 1),
            new Field("away_s", "Ausencia", "Segundos sin verte para contar que te has ido.", 5, 300, 1),
            new Field("pomo_min", "Concentración", "Minutos de cada bloque.", 1, 120, 1),
            new Field("break_min", "Descanso", "Minutos de cada pausa.", 1, 30, 1));
    static final List<String> SENS_KEYS = List.of("persist_s", "cooldown_s", "fat_max", "sleep_s");
    static final String[] WEEKDAYS = {"lun", "mar", "mié", "jue", "vie", "sáb", "dom"};
    static final String[] WEEKDAYS_LONG = {"lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo"};
    static final Map<String, String> TIPS = Map.of(
            "dist", "Aleja la pantalla o el portátil: con el brazo estirado deberías tocarla con la punta de los dedos.",
            "light", "Trabaja con una luz encendida detrás o al lado de la pantalla, no a tu espalda.",
            "post", "Sube la pantalla a la altura de los ojos y apoya los pies en el suelo.",
            "head", "Coloca la pantalla justo delante de ti. Si usas dos monitores, el principal debe quedar centrado.",
            "sleep", "Si te cuesta mantener los ojos abiertos, para: un descanso corto rinde más que forzarte.",
            "fatigue", "Haz pausas cortas cada hora y bebe agua.",
            "mood", "Cuando notes el ceño fruncido, suelta los hombros y respira hondo. Una pausa corta también ayuda.");
    static final Map<String, String> HELP = Map.of(
            "dist", "Medimos la separación entre tus pupilas: cuanto más grandes se ven, más cerca estás. "
                    + "Calibrar con un metro la hace más exacta.",
            "light", "Cuánta luz te llega a la cara, de 0 a 100, según la imagen de la cámara. No son lux: la cámara "
                    + "se ajusta sola, así que solo baja cuando de verdad falta luz o la tienes detrás.",
            "post", "Comparamos la posición de tu cabeza con la que tenías al calibrar: si baja, se adelanta o se "
                    + "inclina, la postura empeora.",
            "head", "Calculamos hacia dónde apunta tu cara: giro a izquierda o derecha, mirar arriba o abajo y ladeo. "
                    + "Avisamos si la mantienes girada un rato, porque fuerza el cuello.",
            "fatigue", "Aprendemos cómo son tus ojos abiertos y vigilamos párpados pesados, parpadeos lentos, "
                    + "bostezos y cabezadas.",
            "mood", "Leemos gestos de tu cara (sonrisa, ceño, labios apretados, comisuras, cejas) comparados con tu "
                    + "cara en reposo. Es una estimación, no un diagnóstico, y solo se guardan números.");
    /** Situaciones del modo demostración: clave, texto y si se queda activada. */
    static final String[][] SCENARIOS = {{"ok", "Todo bien", "0"}, {"near", "Muy cerca", "0"},
        {"dark", "Poca luz", "0"}, {"slouch", "Encorvado", "0"}, {"side", "Miro a un lado", "0"},
        {"tilt", "Cabeza ladeada", "0"}, {"away", "Me levanto", "1"}, {"drowsy", "Con sueño", "1"},
        {"sleep", "Cierro los ojos", "1"}, {"yawn", "Bostezo", "0"}, {"nod", "Cabezada", "0"},
        {"m_happy", "Sonrío", "1"}, {"m_focus", "Me concentro", "1"}, {"m_tense", "Me agobio", "1"},
        {"m_low", "Desanimado", "1"}, {"m_surprise", "Sorprendido", "1"}};
    static final List<String> TILES = List.of("dist", "light", "post", "head", "fatigue", "mood");
    static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");
    static final DateTimeFormatter DM = DateTimeFormatter.ofPattern("dd/MM");
    static final DateTimeFormatter DMHM = DateTimeFormatter.ofPattern("dd/MM HH:mm");
    static final ObjectMapper PRETTY = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    static String mmss(double s) {
        long t = Math.max(0, Num.round(s));
        return String.format("%02d:%02d", t / 60, t % 60);
    }

    static String dur(double sec) {
        long m = Num.round(sec / 60);
        return m >= 60 ? String.format("%d h %02d min", m / 60, m % 60) : m + " min";
    }

    static double mono() {
        return CameraWorker.clock();
    }

    static int weekday(LocalDateTime d) {
        return d.getDayOfWeek().getValue() - 1;
    }

    // ---------------------------------------------------------------- estado
    final Store store;
    final Settings s;
    Face.Calibration cal;
    final SimSource sim;
    Session session;
    CameraWorker cam;
    Asistente wizard;
    double dndUntil;
    Session.TickResult lastRes;
    Reading lastReading;
    final Stage stage;
    final Timeline timer;

    // nodos
    final StackPane root = new StackPane();
    final Widgets.Toasts toasts = new Widgets.Toasts();
    final ToggleGroup nav = new ToggleGroup();
    final List<ToggleButton> navButtons = new ArrayList<>();
    final List<Node> pages = new ArrayList<>();
    final BorderPane frame = new BorderPane();
    Button pauseBtn;
    Button toggleBtn;
    HBox banner;
    final Widgets.Hero hero = new Widgets.Hero();
    final Map<String, Widgets.CheckTile> tiles = new LinkedHashMap<>();
    final Widgets.Ring ring = new Widgets.Ring();
    Label pomoNext;
    Button skipBtn;
    Button dndBtn;
    final Widgets.AlertList alertList = new Widgets.AlertList();
    VBox demo;
    Label demoNote;
    final Map<String, ButtonBase2> chips = new LinkedHashMap<>();
    final Map<String, Slider> sliders = new LinkedHashMap<>();
    final Map<String, Label> sliderOut = new LinkedHashMap<>();
    VBox camcard;
    final ImageView preview = new ImageView();
    final Label previewOff = label("Cámara apagada");
    WritableImage previewImg;
    Label camStatus;
    final Map<String, Label[]> angles = new LinkedHashMap<>();
    Label camInfo;
    final Widgets.DistanceChart chart = new Widgets.DistanceChart();
    final TextArea payload = new TextArea("Empieza una sesión para ver la lectura.");
    // Mi semana
    Label inT;
    Label inD;
    final Map<String, Label[]> kpis = new LinkedHashMap<>();
    Label moodKpi;
    final Widgets.MoodMix moodMix = new Widgets.MoodMix();
    final FlowPane moodLeg = new FlowPane(14, 4);
    final Widgets.BarsChart tbars = new Widgets.BarsChart(VentanaPrincipal::fmtTime, 1800);
    final Widgets.BarsChart bars = new Widgets.BarsChart(v -> String.valueOf((long) v), 4);
    Label lastS;
    final Widgets.LineChart line = new Widgets.LineChart();
    final VBox tips = new VBox(8);
    final TableView<Store.SessionRow> table = new TableView<>();
    Button clearBtn;
    Label sampleNote;
    // Ajustes
    final Map<String, Widgets.OptionCard> srcOpts = new LinkedHashMap<>();
    Button calBtn;
    Label calSt;
    Spinner<Integer> camIndex;
    Widgets.Segmented sens;
    Label sensNote;
    final Map<String, CheckBox> chk = new LinkedHashMap<>();
    Widgets.Segmented pomos;
    final Map<String, Spinner<? extends Number>> inputs = new LinkedHashMap<>();
    private boolean syncing;

    /** Un botón de la demostración: normal o de los que se quedan activados. */
    record ButtonBase2(javafx.scene.control.ButtonBase b) {
        void setSelected(boolean v) {
            if (b instanceof ToggleButton t) {
                t.setSelected(v);
            }
        }
    }

    static String fmtTime(double s) {
        if (s == 0) {
            return "0";
        }
        return s >= 3600 ? String.format(Locale.ROOT, "%.1f h", s / 3600).replace('.', ',') : Num.round(s / 60) + " m";
    }

    public VentanaPrincipal(Stage stage, Store store) {
        this.stage = stage;
        this.store = store;
        store.closeOpenSessions();
        this.s = store.loadSettings();
        this.cal = store.loadCalibration();
        this.sim = new SimSource("esp".equals(s.source));

        frame.setLeft(sidebar());
        pages.add(scroll(nowPage()));
        pages.add(scroll(weekPage()));
        pages.add(scroll(settingsPage()));
        frame.setCenter(pages.get(0));
        root.getChildren().addAll(frame, toasts);

        timer = new Timeline(new KeyFrame(Duration.seconds(1), e -> tick()));
        timer.setCycleCount(Timeline.INDEFINITE);
        timer.play();

        syncSettings();
        renderNow();
        renderAlerts();
        refreshStats();
    }

    public Parent root() {
        return root;
    }

    // ================================================================ estructura

    private VBox sidebar() {
        VBox side = new VBox();
        side.getStyleClass().add("side");
        side.setMinWidth(210);
        side.setPrefWidth(210);
        side.setMaxWidth(210);
        HBox logo = new HBox(label("fokus", "logo"), label(".", "logo-dot"));
        side.getChildren().add(logo);
        VBox.setMargin(logo, new Insets(0, 0, 18, 0));
        String[] names = {"Ahora", "Mi semana", "Ajustes"};
        for (int i = 0; i < names.length; i++) {
            int idx = i;
            ToggleButton b = new ToggleButton(names[i]);
            b.setToggleGroup(nav);
            b.setSelected(i == 0);
            b.setOnAction(e -> go(idx));
            navButtons.add(b);
            side.getChildren().add(b);
        }
        VBox gap = new VBox();
        VBox.setVgrow(gap, Priority.ALWAYS);
        show(perfilBox, false);
        VBox.setMargin(perfilBox, new Insets(0, 0, 14, 0));
        side.getChildren().addAll(gap, perfilBox,
                wrap("La cámara se analiza en tu equipo. No se graba ni se envía nada."));
        return side;
    }

    void go(int i) {
        navButtons.get(i).setSelected(true);
        frame.setCenter(pages.get(i));
        if (i == 1) {
            refreshStats();
        }
    }

    int currentPage() {
        return pages.indexOf(frame.getCenter());
    }

    private static ScrollPane scroll(Node page) {
        ScrollPane sp = new ScrollPane(page);
        sp.setFitToWidth(true);
        sp.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        return sp;
    }

    private record Page(VBox v, HBox head) {
    }

    private Page page(String title) {
        VBox v = new VBox();
        v.getStyleClass().add("page");
        HBox h = new HBox(8, label(title, "h1"), spacer());
        h.setAlignment(Pos.CENTER_LEFT);
        v.getChildren().add(h);
        return new Page(v, h);
    }

    private static GridPane grid(int cols, double gap) {
        GridPane g = new GridPane();
        g.setHgap(gap);
        g.setVgap(gap);
        for (int i = 0; i < cols; i++) {
            ColumnConstraints c = new ColumnConstraints();
            c.setPercentWidth(100.0 / cols);
            g.getColumnConstraints().add(c);
        }
        return g;
    }

    private static FlowPane legend(List<String[]> items) {
        FlowPane f = new FlowPane(14, 4);
        for (String[] it : items) {
            Label sq = label(it[0].length() == 1 ? it[0] : "■");
            sq.setStyle("-fx-text-fill: " + it[1] + ";");
            HBox h = new HBox(4, sq, label(it[2], "muted"));
            f.getChildren().add(h);
        }
        return f;
    }

    // ---------------------------------------------------------------- Ahora

    private Node nowPage() {
        Page pg = page("Ahora");
        VBox v = pg.v();
        pauseBtn = button("Pausar", null, this::pause);
        toggleBtn = button("Empezar sesión", "primary", this::toggle);
        pg.head().getChildren().addAll(pauseBtn, toggleBtn);

        Label bt = wrap("¿Primera vez? Configura Fokus en un minuto: elige cómo medir y deja que aprenda cómo te sientas.");
        HBox.setHgrow(bt, Priority.ALWAYS);
        banner = new HBox(bt, button("Configurar", "primary", () -> openWizard(0)),
                button("Ahora no", "ghost", this::dismissBanner));
        banner.getStyleClass().add("banner");
        banner.setAlignment(Pos.CENTER_LEFT);
        v.getChildren().add(0, banner);
        v.getChildren().add(hero);

        GridPane g = grid(3, 12);
        int i = 0;
        for (String k : TILES) {
            Widgets.CheckTile t = new Widgets.CheckTile("mood".equals(k) ? "Ánimo" : Alerts.get(k).name(), HELP.get(k),
                    "head".equals(k), "mood".equals(k));
            tiles.put(k, t);
            g.add(t, i % 3, i / 3);
            GridPane.setFillHeight(t, true);
            t.setMaxHeight(Double.MAX_VALUE);
            i++;
        }
        v.getChildren().add(g);

        VBox pc = card();
        pomoNext = wrap("", "muted");
        skipBtn = button("Descansar ahora", null, this::skip);
        VBox pcol = new VBox(8, pomoNext, skipBtn);
        pcol.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(pcol, Priority.ALWAYS);
        HBox pr = new HBox(14, ring, pcol);
        pr.setAlignment(Pos.CENTER_LEFT);
        pc.getChildren().addAll(label("Pausas", "h2"), pr);
        VBox ac = card();
        dndBtn = button("No molestar 30 min", null, this::dnd);
        HBox ah = new HBox(label("Avisos", "h2"), spacer(), dndBtn);
        ah.setAlignment(Pos.CENTER_LEFT);
        alertList.onAck = this::ack;
        alertList.onMute = this::mute;
        ac.getChildren().addAll(ah, alertList);
        HBox row = new HBox(14, pc, ac);
        HBox.setHgrow(pc, Priority.ALWAYS);
        HBox.setHgrow(ac, Priority.ALWAYS);
        pc.setPrefWidth(10);
        ac.setPrefWidth(14);
        pc.setMaxWidth(Double.MAX_VALUE);
        ac.setMaxWidth(Double.MAX_VALUE);
        v.getChildren().add(row);

        // modo demostración
        demo = card("demo");
        HBox dh = new HBox(label("Modo demostración", "h2"), spacer(), button("Usar mi cámara", "ghost", () -> go(2)));
        dh.setAlignment(Pos.CENTER_LEFT);
        demoNote = wrap("", "muted");
        GridPane chipGrid = new GridPane();
        chipGrid.setHgap(8);
        chipGrid.setVgap(8);
        for (int j = 0; j < SCENARIOS.length; j++) {
            String[] sc = SCENARIOS[j];
            javafx.scene.control.ButtonBase b;
            if ("1".equals(sc[2])) {
                ToggleButton t = new ToggleButton(sc[1]);
                t.setOnAction(e -> scenario(sc[0], t.isSelected()));
                b = t;
            } else {
                Button bb = new Button(sc[1]);
                bb.setOnAction(e -> scenario(sc[0], false));
                b = bb;
            }
            b.getStyleClass().add("chip");
            b.setMaxWidth(Double.MAX_VALUE);
            chips.put(sc[0], new ButtonBase2(b));
            chipGrid.add(b, j % 6, j / 6);
        }
        Widgets.Fold fine = new Widgets.Fold("Ajuste fino", false);
        Object[][] sl = {{"d", "Distancia", 30, 100, " cm"}, {"l", "Luz", 0, 100, ""}, {"p", "Postura", 0, 100, ""},
            {"yaw", "Giro cabeza", -50, 50, "°"}, {"roll", "Ladeo cabeza", -30, 30, "°"}};
        for (Object[] o : sl) {
            String key = (String) o[0];
            Label n = label((String) o[1]);
            n.setMinWidth(110);
            Slider slider = new Slider((int) o[2], (int) o[3], 0);
            HBox.setHgrow(slider, Priority.ALWAYS);
            Label out = label("");
            out.setMinWidth(56);
            out.setAlignment(Pos.CENTER_RIGHT);
            String unit = (String) o[4];
            slider.valueProperty().addListener((obs, a, b) -> {
                if (syncing) {
                    return;
                }
                int val = (int) Math.round(b.doubleValue());
                setSim(key, val);
                out.setText(val + unit);
            });
            HBox r = new HBox(8, n, slider, out);
            r.setAlignment(Pos.CENTER_LEFT);
            fine.lay.getChildren().add(r);
            sliders.put(key, slider);
            sliderOut.put(key, out);
            out.setUserData(unit);
        }
        demo.getChildren().addAll(dh, demoNote, chipGrid, fine);
        syncSliders();
        v.getChildren().add(demo);

        // cámara
        camcard = card();
        HBox chh = new HBox(label("Tu cámara", "h2"), spacer(), button("Volver a calibrar", null, () -> openWizard(2)));
        chh.setAlignment(Pos.CENTER_LEFT);
        StackPane pv = new StackPane(previewOff, preview);
        pv.getStyleClass().add("preview");
        pv.setMinSize(320, 240);
        pv.setMaxSize(320, 240);
        camStatus = wrap("Cámara apagada.", "muted");
        GridPane ag = grid(3, 8);
        String[][] an = {{"yaw", "Giro"}, {"pitch", "Arriba / abajo"}, {"roll", "Ladeo"},
            {"cam", "Ángulo de tu cara respecto a la cámara"}};
        for (int j = 0; j < an.length; j++) {
            Label name = label(an[j][1], "small");
            Label val = label("–", "bold");
            val.setStyle("-fx-font-size: 17px;");
            VBox box = new VBox(2, name, val);
            box.getStyleClass().add("box");
            box.setMaxWidth(Double.MAX_VALUE);
            angles.put(an[j][0], new Label[]{name, val});
            if ("cam".equals(an[j][0])) {
                ag.add(box, 0, 1, 3, 1);
            } else {
                ag.add(box, j, 0);
            }
        }
        camInfo = wrap("", "muted");
        VBox cc = new VBox(8, camStatus, ag, camInfo, wrap("Solo se usan números (distancia, apertura de ojos, giro "
                + "de la cabeza). La imagen no sale de tu equipo.", "muted"));
        HBox.setHgrow(cc, Priority.ALWAYS);
        HBox cr = new HBox(16, pv, cc);
        camcard.getChildren().addAll(chh, cr);
        v.getChildren().add(camcard);

        Widgets.Fold tech = new Widgets.Fold("Detalles técnicos", false);
        VBox l1 = new VBox(6, label("Distancia en los últimos 3 minutos", "bold"), chart);
        payload.setEditable(false);
        payload.getStyleClass().add("payload");
        payload.setPrefRowCount(18);
        VBox l2 = new VBox(6, label("Lectura enviada al backend", "bold"), payload,
                wrap("El mismo JSON llega con cámara, demostración o sensores ESP32 (RNF-04). Las reglas y la base de "
                        + "datos (SQLite) corren en local.", "muted"));
        HBox th = new HBox(16, l1, l2);
        HBox.setHgrow(l1, Priority.ALWAYS);
        HBox.setHgrow(l2, Priority.ALWAYS);
        l1.setPrefWidth(14);
        l2.setPrefWidth(10);
        tech.lay.getChildren().add(th);
        v.getChildren().add(tech);
        return v;
    }

    // ---------------------------------------------------------------- Mi semana

    private Node weekPage() {
        Page pg = page("Mi semana");
        VBox v = pg.v();
        clearBtn = button("Quitar datos de ejemplo", null, this::clearSamples);
        pg.head().getChildren().addAll(button("Descargar mis datos (CSV)", null, this::export), clearBtn);

        VBox c = card();
        c.setPadding(new Insets(20, 22, 20, 22));
        inT = wrap("", "big");
        inD = wrap("", "muted");
        inD.setStyle("-fx-font-size: 14px;");
        c.getChildren().addAll(inT, inD);
        v.getChildren().add(c);

        GridPane g = grid(3, 12);
        String[][] ks = {{"time", "Tiempo trabajando"}, {"rate", "Avisos por hora"}, {"pos", "Con buena postura"},
            {"dist", "Distancia media"}, {"head", "Con la cabeza de frente"}, {"fat", "Cansancio medio"}};
        for (int i = 0; i < ks.length; i++) {
            VBox k = card();
            k.setSpacing(2);
            Label val = label("–", "kpi");
            Label sub = wrap("", "muted");
            k.getChildren().addAll(label(ks[i][1], "small"), val, sub);
            kpis.put(ks[i][0], new Label[]{val, sub});
            k.setMaxHeight(Double.MAX_VALUE);
            g.add(k, i % 3, i / 3);
        }
        v.getChildren().add(g);

        VBox mc = card();
        moodKpi = label("", "muted");
        HBox mh = new HBox(label("Tu ánimo esta semana", "h2"), spacer(), moodKpi);
        mh.setAlignment(Pos.CENTER_LEFT);
        mc.getChildren().addAll(mh, moodMix, moodLeg,
                label("Estimación a partir de tus gestos, no un diagnóstico. Solo con la cámara.", "small"));
        v.getChildren().add(mc);

        VBox t1 = card();
        t1.getChildren().addAll(label("Tiempo frente a la pantalla", "h2"), tbars);
        VBox t2 = card();
        List<String[]> leg = new ArrayList<>();
        Alerts.ALL.values().forEach(a -> leg.add(new String[]{"■", a.color(), a.name()}));
        t2.getChildren().addAll(label("Avisos por día", "h2"), bars, legend(leg));
        HBox row = new HBox(14, t1, t2);
        HBox.setHgrow(t1, Priority.ALWAYS);
        HBox.setHgrow(t2, Priority.ALWAYS);
        t1.setPrefWidth(1);
        t2.setPrefWidth(1);
        v.getChildren().add(row);

        VBox l1 = card();
        lastS = wrap("", "muted");
        l1.getChildren().addAll(label("Tu última sesión, minuto a minuto", "h2"), lastS, line,
                legend(List.of(new String[]{"━", TEAL, "Postura"}, new String[]{"━", NAVY, "Cabeza de frente"},
                        new String[]{"━", VIOLET, "Cansancio"}, new String[]{"━", "#d0607a", "Ánimo"})));
        VBox l2 = card();
        l2.getChildren().addAll(label("Qué puedes mejorar", "h2"), tips);
        HBox row2 = new HBox(14, l1, l2);
        HBox.setHgrow(l1, Priority.ALWAYS);
        HBox.setHgrow(l2, Priority.ALWAYS);
        l1.setPrefWidth(14);
        l2.setPrefWidth(10);
        v.getChildren().add(row2);

        Widgets.Fold hist = new Widgets.Fold("Historial de sesiones", false);
        buildTable();
        sampleNote = label("Las sesiones marcadas como ejemplo son datos de demostración.", "muted");
        hist.lay.getChildren().addAll(table, sampleNote);
        v.getChildren().add(hist);
        return v;
    }

    private void buildTable() {
        String[] heads = {"Inicio", "Cómo se midió", "Duración", "Avisos", "Buena postura", "Distancia", "De frente",
            "Ánimo"};
        List<Function<Store.SessionRow, String>> vals = List.of(
                r -> WEEKDAYS[weekday(r.start())] + " " + DMHM.format(r.start())
                        + (r.sample() ? "  · ejemplo" : r.live() ? "  · en curso" : ""),
                r -> Settings.SOURCE_SHORT.getOrDefault(r.source(), r.source()),
                r -> dur(r.durationS()),
                r -> String.valueOf(r.alertTotal()),
                r -> r.fav() == null ? "–" : Num.round(r.fav()) + " %",
                r -> r.avgDist() == null ? "–" : Num.round(r.avgDist()) + " cm",
                r -> r.frontPct() == null ? "–" : Num.round(r.frontPct()) + " %",
                r -> r.topMood() != null && Mood.MOODS.containsKey(r.topMood())
                        ? Mood.MOODS.get(r.topMood()).name() : "–");
        for (int j = 0; j < heads.length; j++) {
            int col = j;
            TableColumn<Store.SessionRow, String> tc = new TableColumn<>(heads[j]);
            tc.setCellValueFactory(cd -> new SimpleStringProperty(vals.get(col).apply(cd.getValue())));
            tc.setSortable(false);
            tc.setCellFactory(x -> new TableCell<>() {
                @Override
                protected void updateItem(String item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty ? null : item);
                    setAlignment(col >= 2 ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
                    Store.SessionRow r = empty || getTableRow() == null ? null : getTableRow().getItem();
                    setStyle(col == 0 && r != null && (r.sample() || r.live())
                            ? "-fx-text-fill: " + (r.sample() ? AMBER : TEAL) + ";" : "");
                }
            });
            table.getColumns().add(tc);
        }
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setMinHeight(280);
        table.setSelectionModel(null);
        table.setPlaceholder(label("Aún no hay sesiones.", "muted"));
    }

    // ---------------------------------------------------------------- Ajustes

    private Node settingsPage() {
        Page pg = page("Ajustes");
        VBox v = pg.v();

        VBox c = card();
        HBox opts = new HBox(10);
        for (String key : List.of("cam", "sim", "esp")) {
            Widgets.OptionCard o = new Widgets.OptionCard(Settings.SOURCE_TITLES.get(key), Settings.SOURCE_HELP.get(key));
            o.setOnAction(e -> setSource(key, false));
            srcOpts.put(key, o);
            opts.getChildren().add(o);
        }
        calBtn = button("Calibrar ahora", null, () -> openWizard(2));
        calSt = label("", "muted");
        camIndex = new Spinner<>(0, 9, 0);
        camIndex.valueProperty().addListener((o, a, b) -> {
            if (!syncing) {
                s.cameraIndex = b;
                save();
            }
        });
        HBox r = new HBox(10, calBtn, calSt, spacer(), label("Número de cámara"), camIndex);
        r.setAlignment(Pos.CENTER_LEFT);
        c.getChildren().addAll(label("Cómo te medimos", "h2"),
                label("Elige de dónde salen los datos. Puedes cambiarlo cuando quieras.", "muted"), opts, r);
        v.getChildren().add(c);

        VBox a = card();
        sens = new Widgets.Segmented(List.of(new String[]{"suave", "Suave"}, new String[]{"normal", "Normal"},
                new String[]{"estricta", "Estricta"}));
        sens.onChange = this::setSens;
        sensNote = wrap("", "muted");
        a.getChildren().addAll(label("Avisos", "h2"),
                label("Cuánto esperamos antes de avisarte y cada cuánto repetimos un aviso.", "muted"), sens, sensNote);
        for (String[] k : new String[][]{{"alerts", "Mostrar avisos en pantalla"},
            {"sound", "Sonido: un pitido corto; tres si parece que te duermes"}}) {
            CheckBox cb = new CheckBox(k[1]);
            cb.selectedProperty().addListener((o, x, y) -> {
                if (!syncing) {
                    if ("alerts".equals(k[0])) {
                        s.alerts = y;
                    } else {
                        s.sound = y;
                    }
                    save();
                }
            });
            chk.put(k[0], cb);
            a.getChildren().add(cb);
        }
        v.getChildren().add(a);

        VBox p = card();
        List<String[]> po = new ArrayList<>();
        for (int[] x : Settings.POMOS) {
            po.add(new String[]{x[0] + "," + x[1], x[0] + " + " + x[1] + " min"});
        }
        pomos = new Widgets.Segmented(po);
        pomos.onChange = this::setPomo;
        p.getChildren().addAll(label("Pausas", "h2"),
                label("Bloques de concentración con un descanso al final (técnica Pomodoro).", "muted"), pomos);
        v.getChildren().add(p);

        Widgets.Fold adv = new Widgets.Fold("Opciones avanzadas", false);
        GridPane g = new GridPane();
        g.setVgap(10);
        g.setHgap(12);
        ColumnConstraints c0 = new ColumnConstraints();
        c0.setHgrow(Priority.ALWAYS);
        g.getColumnConstraints().addAll(c0, new ColumnConstraints());
        for (int i = 0; i < FIELDS.size(); i++) {
            Field f = FIELDS.get(i);
            g.add(new VBox(0, label(f.title(), "bold"), label(f.help(), "muted")), 0, i);
            Spinner<? extends Number> sp;
            if (f.step() < 1) {
                Spinner<Double> d = new Spinner<>(new SpinnerValueFactory.DoubleSpinnerValueFactory(f.lo(), f.hi(),
                        f.lo(), f.step()));
                d.valueProperty().addListener((o, x, y) -> setField(f.key(), y));
                sp = d;
            } else {
                Spinner<Integer> n = new Spinner<>((int) f.lo(), (int) f.hi(), (int) f.lo());
                n.valueProperty().addListener((o, x, y) -> setField(f.key(), y));
                sp = n;
            }
            sp.setEditable(true);
            g.add(sp, 1, i);
            inputs.put(f.key(), sp);
        }
        adv.lay.getChildren().addAll(g, button("Volver a los valores recomendados", "danger", this::reset));
        v.getChildren().add(adv);

        VBox d = card();
        show(borrarPerfilBtn, false);
        HBox dr = new HBox(10, button("Ver la configuración guiada", null, () -> openWizard(0)),
                button("Borrar todo el historial", "danger", this::wipe), borrarPerfilBtn);
        d.getChildren().addAll(label("Tus datos", "h2"),
                label("Se guardan solo en este equipo, cada pocos segundos mientras dura la sesión.", "muted"), dr);
        v.getChildren().add(d);
        return v;
    }

    // ================================================================ ajustes

    private double getField(String key) {
        return switch (key) {
            case "min_dist" -> s.minDist;
            case "min_light" -> s.minLight;
            case "pos_min" -> s.posMin;
            case "head_max" -> s.headMax;
            case "persist_s" -> s.persistS;
            case "cooldown_s" -> s.cooldownS;
            case "sleep_s" -> s.sleepS;
            case "fat_max" -> s.fatMax;
            case "away_s" -> s.awayS;
            case "pomo_min" -> s.pomoMin;
            case "break_min" -> s.breakMin;
            default -> throw new IllegalArgumentException(key);
        };
    }

    private void putField(String key, double v) {
        switch (key) {
            case "min_dist" -> s.minDist = v;
            case "min_light" -> s.minLight = v;
            case "pos_min" -> s.posMin = v;
            case "head_max" -> s.headMax = v;
            case "persist_s" -> s.persistS = (int) v;
            case "cooldown_s" -> s.cooldownS = (int) v;
            case "sleep_s" -> s.sleepS = v;
            case "fat_max" -> s.fatMax = v;
            case "away_s" -> s.awayS = (int) v;
            case "pomo_min" -> s.pomoMin = (int) v;
            case "break_min" -> s.breakMin = (int) v;
            default -> throw new IllegalArgumentException(key);
        }
    }

    @SuppressWarnings("unchecked")
    void syncSettings() {
        syncing = true;
        try {
            for (Map.Entry<String, Spinner<? extends Number>> e : inputs.entrySet()) {
                double val = getField(e.getKey());
                if (e.getValue().getValueFactory() instanceof SpinnerValueFactory.DoubleSpinnerValueFactory) {
                    ((Spinner<Double>) e.getValue()).getValueFactory().setValue(val);
                } else {
                    ((Spinner<Integer>) e.getValue()).getValueFactory().setValue((int) Math.round(val));
                }
            }
            chk.get("alerts").setSelected(s.alerts);
            chk.get("sound").setSelected(s.sound);
            srcOpts.forEach((k, o) -> o.setSelected(k.equals(s.source)));
            camIndex.getValueFactory().setValue(s.cameraIndex);
            sens.select(Settings.SENS.containsKey(s.sens) ? s.sens : null);
            sensNote.setText(Settings.SENS_NOTES.getOrDefault(s.sens, Settings.SENS_NOTES.get("custom")));
            pomos.select(s.pomoMin + "," + s.breakMin);
        } finally {
            syncing = false;
        }
        calBtn.setDisable(!"cam".equals(s.source));
        if (!"cam".equals(s.source)) {
            calSt.setText("La calibración solo hace falta con la cámara.");
        } else if (cal != null) {
            calSt.setText("Calibrado a " + Num.g(cal.distanceCm()) + " cm.");
        } else {
            calSt.setText("Aún sin calibrar.");
        }
        show(banner, !s.welcomed);
        show(demo, !"cam".equals(s.source));
        show(camcard, "cam".equals(s.source));
        demoNote.setText("esp".equals(s.source)
                ? "Estás usando los sensores ESP32 simulados. Prueba distancia, luz y postura."
                : "Simula situaciones y mira cómo responde Fokus. Los avisos saltan cuando el problema dura unos segundos.");
    }

    static void show(Node n, boolean on) {
        n.setVisible(on);
        n.setManaged(on);
    }

    void save() {
        store.saveSettings(s);
    }

    private void setField(String key, Number value) {
        if (syncing || value == null) {
            return;
        }
        putField(key, value.doubleValue());
        if (SENS_KEYS.contains(key)) {
            s.sens = "custom";
        }
        save();
        syncSettings();
    }

    private void setSens(String key) {
        s.applySensitivity(key);
        save();
        syncSettings();
    }

    private void setPomo(String key) {
        String[] ab = key.split(",");
        int a = Integer.parseInt(ab[0]);
        int b = Integer.parseInt(ab[1]);
        s.pomoMin = a;
        s.breakMin = b;
        if (session != null) {
            session.pomo.workS = a * 60;
            session.pomo.breakS = b * 60;
            if ("work".equals(session.pomo.phase)) {
                session.pomo.left = Math.min(session.pomo.left, a * 60);
            }
        }
        save();
        syncSettings();
        renderPomo();
    }

    private void reset() {
        s.resetKeeping();
        save();
        syncSettings();
        toasts.show("Valores recomendados", "Hemos vuelto a los valores por defecto.", TEAL, 4000);
    }

    void setSource(String key, boolean quiet) {
        if (key.equals(s.source)) {
            syncSettings();
            return;
        }
        if (session != null) {
            end();
        }
        s.source = key;
        sim.esp = "esp".equals(key);
        save();
        syncSettings();
        if (!quiet) {
            toasts.show("Listo", Settings.SOURCE_TITLES.get(key) + ". Empieza una sesión cuando quieras.", TEAL, 4000);
        }
    }

    private void dismissBanner() {
        s.welcomed = true;
        save();
        show(banner, false);
    }

    // ================================================================ cámara y asistente

    void openWizard(int step) {
        if (step == 2 && !"cam".equals(s.source)) {
            setSource("cam", true);
        }
        wizard = new Asistente(this, step);
        wizard.show();
    }

    void wizardClosed() {
        wizard = null;
        s.welcomed = true;
        save();
        show(banner, false);
        if (session == null) {
            releaseCamera();
        }
    }

    void ensureCamera() {
        if (cam == null) {
            CameraWorker c = new CameraWorker(s.cameraIndex, cal);
            c.onFrame = img -> Platform.runLater(() -> frame(c, img));
            c.onStatus = msg -> Platform.runLater(() -> {
                if (cam == c) {
                    camStatus.setText(msg);
                }
            });
            c.onFailed = msg -> Platform.runLater(() -> camFailed(c, msg));
            cam = c;
            camStatus.setText("Abriendo la cámara…");
            c.start();
        }
    }

    void releaseCamera() {
        if (cam != null) {
            CameraWorker c = cam;
            cam = null;
            Thread t = new Thread(c::stop, "fokus-parar-camara");
            t.setDaemon(true);
            t.start();
        }
        preview.setImage(null);
        previewImg = null;
        previewOff.setText("Cámara apagada");
        camStatus.setText("Cámara apagada.");
    }

    /** Pasa un fotograma de la cámara a una imagen de JavaFX (reutilizando el búfer). */
    static WritableImage toFx(es.fokus.vision.Image img, WritableImage reuse) {
        WritableImage out = reuse != null && reuse.getWidth() == img.w() && reuse.getHeight() == img.h()
                ? reuse : new WritableImage(img.w(), img.h());
        out.getPixelWriter().setPixels(0, 0, img.w(), img.h(), PixelFormat.getByteRgbInstance(), img.rgb(), 0,
                img.w() * 3);
        return out;
    }

    private void frame(CameraWorker c, es.fokus.vision.Image img) {
        if (c != cam) {
            return;
        }
        previewImg = toFx(img, previewImg);
        if (camcard.isVisible()) {
            preview.setImage(previewImg);
        }
        if (wizard != null) {
            wizard.frame(previewImg);
        }
    }

    private void camFailed(CameraWorker c, String msg) {
        if (c != cam) {
            return;
        }
        cam = null;
        if (wizard != null) {
            wizard.cameraFailed(msg);
        } else {
            toasts.show("No podemos usar la cámara", msg, RED, 9000);
        }
        if (session != null) {
            end();
        }
    }

    boolean calibrate(double distCm) {
        Face.Calibration c = cam != null ? cam.calibrate(distCm) : null;
        if (c == null) {
            toasts.show("No te vemos", "Colócate frente a la cámara y vuelve a intentarlo.", RED);
            return false;
        }
        cal = c;
        store.saveCalibration(c);
        syncSettings();
        toasts.show("Calibración guardada", "Ya sabemos cómo te sientas a " + Num.g(c.distanceCm())
                + " cm y cuál es tu posición «de frente».", TEAL);
        return true;
    }

    void startFromWizard() {
        go(0);
        if (session != null) {
            end();
        }
        begin();
    }

    // ================================================================ demostración

    private double getSim(String key) {
        return switch (key) {
            case "d" -> sim.d;
            case "l" -> sim.l;
            case "p" -> sim.p;
            case "yaw" -> sim.yaw;
            case "roll" -> sim.roll;
            default -> 0;
        };
    }

    private void setSim(String key, double v) {
        switch (key) {
            case "d" -> sim.d = v;
            case "l" -> sim.l = v;
            case "p" -> sim.p = v;
            case "yaw" -> sim.yaw = v;
            case "roll" -> sim.roll = v;
            default -> {
            }
        }
    }

    private void syncSliders() {
        syncing = true;
        try {
            sliders.forEach((k, sl) -> {
                sl.setValue((int) getSim(k));
                sliderOut.get(k).setText((int) getSim(k) + (String) sliderOut.get(k).getUserData());
            });
        } finally {
            syncing = false;
        }
    }

    void scenario(String key, boolean checked) {
        double now = mono();
        switch (key) {
            case "ok" -> {
                sim.normal();
                sim.d = 64;
                sim.l = 58;
                sim.p = 86;
                sim.yaw = 0;
                sim.roll = 0;
                chips.values().forEach(b -> b.setSelected(false));
            }
            case "near" -> sim.d = 42;
            case "dark" -> sim.l = 18;
            case "slouch" -> sim.p = 40;
            case "side" -> sim.yaw = sim.yaw > 20 ? 0 : 35;
            case "tilt" -> sim.roll = sim.roll > 10 ? 0 : 20;
            case "away" -> sim.away = checked;
            case "drowsy" -> sim.drowsy = checked;
            case "sleep" -> sim.sleepSince = checked ? now : null;
            case "yawn" -> sim.yawns.add(now);
            case "nod" -> sim.nods.add(now);
            default -> {
                if (key.startsWith("m_")) {
                    sim.mood = checked ? key.substring(2) : "calm";
                    chips.forEach((k, b) -> {
                        if (k.startsWith("m_") && !k.equals(key)) {
                            b.setSelected(false);
                        }
                    });
                }
            }
        }
        syncSliders();
        if (session == null) {
            toasts.show("Empieza una sesión", "Pulsa «Empezar sesión» para ver cómo responde Fokus.", TEAL, 3500);
        }
    }

    // ================================================================ sesión

    void toggle() {
        if (session != null) {
            end();
        } else {
            begin();
        }
    }

    void begin() {
        if ("cam".equals(s.source)) {
            ensureCamera();
        }
        session = new Session(store, s, Settings.SOURCE_MODES.get(s.source), LocalDateTime.now());
        lastRes = null;
        lastReading = null;
        renderNow();
        renderAlerts();
    }

    void end() {
        if (session != null) {
            Session.EndResult sum = session.end(LocalDateTime.now());
            if (sum.saved()) {
                toasts.show("Sesión guardada", dur(sum.durationS()) + " · " + sum.alerts()
                        + " avisos. Tienes el resumen en «Mi semana».", TEAL, 5000);
            }
            session = null;
        }
        if (wizard == null) {
            releaseCamera();
        }
        lastRes = null;
        lastReading = null;
        renderNow();
        renderAlerts();
        refreshStats();
    }

    private void pause() {
        if (session != null) {
            session.paused = !session.paused;
            renderNow();
        }
    }

    private void skip() {
        Session ses = session;
        if (ses == null) {
            return;
        }
        if ("work".equals(ses.pomo.phase)) {
            ses.pomo.phase = "break";
            ses.pomo.left = ses.pomo.breakS;
            toasts.show("Descanso", "Buen momento para levantarte. Volvemos en " + s.breakMin + " min.", VIOLET);
        } else {
            ses.pomo.phase = "work";
            ses.pomo.left = ses.pomo.workS;
        }
        renderPomo();
    }

    private void dnd() {
        double now = mono();
        if (dndUntil > now) {
            dndUntil = 0;
            toasts.show("Avisos activados", "Volvemos a avisarte con normalidad.", TEAL, 3500);
        } else {
            dndUntil = now + 30 * 60;
            toasts.show("No molestar", "Hasta las " + HM.format(LocalDateTime.now().plusMinutes(30))
                    + " solo te avisaremos si parece que te duermes.", TEAL, 4500);
        }
        if (session != null) {
            session.rules.dndUntil = dndUntil;
        }
        renderAlerts();
        renderNow();
    }

    private void ack(int idx) {
        if (session != null) {
            session.ack(idx);
        }
        renderAlerts();
    }

    private void mute(String key) {
        if (session == null) {
            return;
        }
        session.rules.mute(key, mono() + 15 * 60);
        toasts.show("Aviso silenciado", Alerts.get(key).name() + ": no te avisaremos hasta las "
                + HM.format(LocalDateTime.now().plusMinutes(15)) + ".", TEAL, 4000);
        renderAlerts();
    }

    void tick() {
        if (session == null || session.paused) {
            return;
        }
        double now = mono();
        LocalDateTime wall = LocalDateTime.now();
        session.rules.dndUntil = dndUntil;
        Reading r = cam != null ? cam.snapshot(now) : sim.read(now);
        Session.TickResult res = session.tick(r, now, wall);
        lastRes = res;
        lastReading = r;
        try {
            payload.setText("POST /api/v1/readings\n" + PRETTY.writeValueAsString(res.payload));
        } catch (Exception e) {
            payload.setText(String.valueOf(res.payload));
        }
        for (String k : res.raised) {
            notifyAlert(k);
        }
        if (res.returnedAfter != null) {
            toasts.show("Bienvenido de vuelta", "Has estado fuera " + dur(res.returnedAfter) + ".", TEAL);
        }
        if (res.breakOver) {
            toasts.show("Fin del descanso", "Vuelve cuando quieras: empieza otro bloque de concentración.", TEAL);
        }
        chart.updateData(new ArrayList<>(session.series), s.minDist);
        renderNow();
        if (currentPage() == 1 && session.sec % 10 == 0) {
            refreshStats();
        }
    }

    // ================================================================ pintar «Ahora»

    private String waitText(String key) {
        if (session == null) {
            return "";
        }
        Double persist = session.rules.persistOf(key);
        Double w = session.rules.watching(key, mono());
        if (w == null || persist == null) {
            return "";
        }
        return " Avisamos en " + Math.max(0, Num.round(persist - w)) + " s.";
    }

    /** Estado de una comprobación: tono, etiqueta, valor, explicación y fracción de la barra. */
    record Check(String state, String pill, String value, String hint, Double bar) {
    }

    static Double num(Map<String, Object> p, String k) {
        Object v = p.get(k);
        return v instanceof Number n ? n.doubleValue() : null;
    }

    Map<String, Check> checks() {
        Map<String, Check> out = new LinkedHashMap<>();
        for (String k : TILES) {
            out.put(k, new Check("off", "Sin datos", "–", "", null));
        }
        if (session == null || lastRes == null) {
            return out;
        }
        Session.TickResult res = lastRes;
        Reading r = lastReading;
        Map<String, Object> p = res.payload;
        Double d = num(p, "distanceCm");
        Double lt = num(p, "lightEstimate");
        Double ps = num(p, "postureScore");
        if (d != null) {
            boolean ok = d >= s.minDist;
            out.put("dist", new Check(ok ? "ok" : "warn", ok ? "Bien" : "Corrige", Num.round(d) + " cm",
                    (ok ? "Buena distancia." : "Demasiado cerca: ideal más de " + Num.g(s.minDist) + " cm.")
                            + waitText("dist"), (d - 30) / 60));
        } else if (res.away) {
            out.put("dist", new Check("off", "Sin datos", "–", "No te vemos.", null));
        }
        if (lt != null) {
            boolean ok = lt >= s.minLight;
            @SuppressWarnings("unchecked")
            Map<String, Object> flags = (Map<String, Object>) p.get("qualityFlags");
            boolean back = Boolean.TRUE.equals(flags.get("backlit"));
            String word = !ok ? (back ? "Contraluz" : "Poca luz") : lt < s.minLight + 20 ? "Luz justa" : "Buena luz";
            String hint = (back ? "La luz te viene de detrás y la cara sale oscura. " : "") + "Nivel "
                    + lt.longValue() + " de 100.";
            out.put("light", new Check(ok ? "ok" : "warn", ok ? "Bien" : "Corrige", word, hint + waitText("light"),
                    lt / 100));
        }
        if (ps != null) {
            boolean ok = ps >= s.posMin;
            out.put("post", new Check(ok ? "ok" : "warn", ok ? "Bien" : "Corrige", ok ? "Espalda recta" : "Te encorvas",
                    (ok ? "Cabeza y hombros en su sitio." : "Endereza la espalda y sube la cabeza.") + waitText("post"),
                    ps / 100));
        }
        if (res.head != null) {
            Face.HeadInfo h = res.head;
            out.put("head", new Check(h.bad() ? "warn" : "ok", h.bad() ? "Corrige" : "front".equals(h.key()) ? "Bien"
                    : "Atención", h.text(), h.hint() + waitText("head"), null));
        } else if ("esp".equals(s.source)) {
            out.put("head", new Check("off", "Sin datos", "–", "Los sensores no pueden ver tu cabeza.", null));
        }
        Fatigue.Reading f = r.fatigue();
        Double fsc = num(p, "fatigueScore");
        if (f != null && f.calibLeft > 0) {
            out.put("fatigue", new Check("off", "Aprendiendo", "Calibrando", "Mira a la pantalla con normalidad "
                    + f.calibLeft + " s.", null));
        } else if (fsc != null) {
            boolean sl = num(p, "eyesClosedSec") >= s.sleepS;
            String state = sl || fsc >= s.fatMax ? "bad" : fsc >= 30 ? "warn" : "ok";
            String pill = sl ? "¡Alerta!" : fsc >= s.fatMax ? "Corrige" : fsc >= 30 ? "Atención" : "Bien";
            String lvl = Fatigue.level(fsc);
            String word = sl ? "¡Despierta!" : "Atento".equals(lvl) ? "Despierto" : lvl;
            out.put("fatigue", new Check(state, pill, word, res.why.isEmpty() ? "Sin señales de cansancio."
                    : "Por " + String.join(" y ", res.why) + ".", 1 - fsc / 100));
        } else if ("esp".equals(s.source)) {
            out.put("fatigue", new Check("off", "Sin datos", "–", "Los sensores no pueden ver tus ojos.", null));
        }
        String lab = (String) p.get("moodLabel");
        if (res.moodCalib > 0) {
            out.put("mood", new Check("off", "Aprendiendo", "Calibrando", "Pon cara normal, sin gestos, "
                    + res.moodCalib + " s.", null));
        } else if (lab != null) {
            boolean tense = "tense".equals(lab);
            String pill = tense ? "Atención" : "low".equals(lab) ? "Ánimo bajo" : "Bien";
            Mood.Info mi = Mood.MOODS.get(lab);
            out.put("mood", new Check(tense || "low".equals(lab) ? "warn" : "ok", pill, mi.name(),
                    mi.text() + (tense ? waitText("mood") : ""), num(p, "moodValence") / 100));
        } else if ("esp".equals(s.source)) {
            out.put("mood", new Check("off", "Sin datos", "–", "Los sensores no pueden ver tu cara.", null));
        } else if (res.away) {
            out.put("mood", new Check("off", "Sin datos", "–", "No te vemos.", null));
        }
        return out;
    }

    /** Estado general: tono, símbolo, título y explicación. */
    String[] overall(Map<String, Check> cs) {
        Session ses = session;
        if (ses == null) {
            return new String[]{"idle", "▶", "Listo para empezar", "Pulsa «Empezar sesión» y trabaja con normalidad. "
                    + "Fokus te avisará solo cuando algo necesite tu atención."};
        }
        if (ses.paused) {
            return new String[]{"idle", "❚❚", "Sesión en pausa", "No medimos ni avisamos. Pulsa «Seguir» cuando vuelvas."};
        }
        if (lastRes == null) {
            return new String[]{"idle", "▶", "Empezando…", "En un segundo verás cómo vas."};
        }
        Session.TickResult res = lastRes;
        Map<String, Object> p = res.payload;
        if (res.away) {
            return new String[]{"idle", "○", "No estás en tu sitio", "Contamos este rato como pausa. Al volver seguimos "
                    + "donde lo dejaste."};
        }
        Double ec = num(p, "eyesClosedSec");
        if (ec != null && ec >= s.sleepS) {
            return new String[]{"bad", "☾", Alerts.get("sleep").message(), Alerts.get("sleep").recommendation()};
        }
        if ("break".equals(ses.pomo.phase)) {
            return new String[]{"info", "☕", "Estás en tu descanso", "Aléjate de la pantalla y mueve el cuerpo. Te "
                    + "avisamos cuando toque volver."};
        }
        List<String> bad = new ArrayList<>();
        for (String k : List.of("fatigue", "post", "head", "dist", "light")) {
            String st = cs.get(k).state();
            if ("warn".equals(st) || "bad".equals(st)) {
                bad.add(k);
            }
        }
        Double ml = ses.rules.lastOf("mood");
        if ("tense".equals(p.get("moodLabel")) && ml != null && mono() - ml < 120) {
            bad.add("mood"); // solo tras el aviso: el gesto tenso por sí solo no tapa lo demás
        }
        if (!bad.isEmpty()) {
            String k = bad.get(0);
            Double last = ses.rules.lastOf(k);
            boolean recent = last != null && mono() - last < 60;
            String tone = "bad".equals(cs.containsKey(k) ? cs.get(k).state() : "") || recent ? "bad" : "warn";
            String title = Alerts.get(k).message();
            String desc = Alerts.get(k).recommendation();
            if ("head".equals(k) && res.head != null && "tilt".equals(res.head.key())) {
                title = "Tienes la cabeza ladeada";
                desc = "Endereza el cuello y mira la pantalla de frente.";
            }
            List<String> others = bad.subList(1, bad.size()).stream()
                    .map(x -> Alerts.get(x).name().toLowerCase(Locale.ROOT)).toList();
            if (!others.isEmpty()) {
                desc += " También revisa: " + String.join(" y ", others) + ".";
            }
            return new String[]{tone, "!", title, desc};
        }
        Fatigue.Reading f = lastReading.fatigue();
        boolean calib = f != null && f.calibLeft > 0;
        String lab = (String) p.get("moodLabel");
        String mood = "low".equals(lab) ? " Se te ve algo desanimado: quizá te venga bien una pausa corta."
                : lab != null ? " Se te ve " + Mood.MOODS.get(lab).name().toLowerCase(Locale.ROOT) + "." : "";
        return new String[]{"ok", "✓", "Todo en orden", "Buena distancia, buena luz, buena postura y la cabeza de "
                + "frente. Sigue así." + mood + (calib ? " Estamos aprendiendo cómo son tus ojos (" + f.calibLeft
                + " s)." : "")};
    }

    void renderNow() {
        Session ses = session;
        Map<String, Check> cs = checks();
        String[] o = overall(cs);
        List<String> meta = new ArrayList<>();
        if (ses != null) {
            meta.add("Sesión de " + dur(ses.sec));
            meta.add("En tu sitio el " + Num.round(ses.presentS * 100.0 / Math.max(1, ses.sec)) + " % del tiempo");
            meta.add("cam".equals(s.source) ? "● Cámara activa · nada sale de tu equipo"
                    : Settings.SOURCE_TITLES.get(s.source));
            if (dndUntil > mono()) {
                meta.add("Avisos silenciados");
            }
        }
        hero.set(o[0], o[1], o[2], o[3], String.join("     ", meta));
        tiles.forEach((k, t) -> {
            Check c = cs.get(k);
            t.set(c.state(), c.pill(), c.value(), c.hint(), c.bar());
        });
        Map<String, Object> p = ses != null && lastRes != null ? lastRes.payload : null;
        if (p != null && p.get("headYawDeg") != null) {
            String color = "ok".equals(cs.get("head").state()) ? TEAL : AMBER;
            tiles.get("head").compass.set((Number) p.get("headYawDeg"), (Number) p.get("headPitchDeg"),
                    (Number) p.get("headRollDeg"), color, s.headMax);
        } else {
            tiles.get("head").compass.set(null, null, null, MUTE, s.headMax);
        }
        String lab = p != null ? (String) p.get("moodLabel") : null;
        tiles.get("mood").face.set(lab, Mood.MOOD_COLORS.getOrDefault(lab == null ? "" : lab, MUTE));
        renderAngles(p);
        boolean on = ses != null;
        toggleBtn.setText(on ? "Terminar sesión" : "Empezar sesión");
        toggleBtn.getStyleClass().remove("primary");
        if (!on) {
            toggleBtn.getStyleClass().add("primary");
        }
        show(pauseBtn, on);
        pauseBtn.setText(on && ses.paused ? "Seguir" : "Pausar");
        renderPomo();
        if (cam != null && cam.hasModel() && lastRes != null) {
            Map<String, Object> pl = lastRes.payload;
            Fatigue.Reading f = lastReading.fatigue();
            String txt;
            if (!lastReading.present()) {
                txt = "No vemos tu cara: cuenta como ausencia.";
            } else if (pl.get("perclos") != null) {
                txt = "Ojos: " + pl.get("blinkRate") + " parpadeos/min de " + pl.get("blinkMs") + " ms · párpados "
                        + "cerrados " + pl.get("perclos") + " % del último minuto · " + pl.get("yawns5m")
                        + " bostezos · " + pl.get("nods5m") + " cabezadas";
                if (f != null && f.valid < 0.6) {
                    txt += " · miras fuera de la pantalla: esos momentos no cuentan";
                }
            } else {
                txt = "";
            }
            camInfo.setText(txt);
        }
    }

    private void renderAngles(Map<String, Object> p) {
        if (p == null || p.get("headYawDeg") == null) {
            angles.values().forEach(a -> a[1].setText("–"));
            return;
        }
        long y = ((Number) p.get("headYawDeg")).longValue();
        long pi = ((Number) p.get("headPitchDeg")).longValue();
        long ro = ((Number) p.get("headRollDeg")).longValue();
        angles.get("yaw")[1].setText(Math.abs(y) + "° " + (y > 0 ? "izq." : y < 0 ? "der." : ""));
        angles.get("pitch")[1].setText(Math.abs(pi) + "° " + (pi > 0 ? "abajo" : pi < 0 ? "arriba" : ""));
        angles.get("roll")[1].setText(Math.abs(ro) + "°");
        Double cy = lastRes.headCamYaw;
        Double cp = lastRes.headCamPitch;
        String detail = cy == null ? "" : "  (giro " + Num.round(cy) + "°"
                + (cp != null && cp != 0 ? ", inclinación " + Num.round(cp) + "°" : "") + ")";
        angles.get("cam")[1].setText(p.get("headToCameraDeg") + "°" + detail);
    }

    void renderPomo() {
        Session ses = session;
        double tot;
        double left;
        boolean brk;
        if (ses != null) {
            brk = "break".equals(ses.pomo.phase);
            tot = brk ? ses.pomo.breakS : ses.pomo.workS;
            left = ses.pomo.left;
        } else {
            tot = left = s.pomoMin * 60;
            brk = false;
        }
        ring.set(left / Math.max(1, tot), mmss(left), brk ? "Descanso" : "Concentración", brk ? VIOLET : TEAL);
        String at = HM.format(LocalDateTime.now().plusSeconds((long) left));
        if (ses == null) {
            pomoNext.setText("Cuando empieces, te diremos cuándo toca descansar (" + s.pomoMin + " min de "
                    + "concentración y " + s.breakMin + " de descanso).");
        } else {
            pomoNext.setText(brk ? "Vuelta a la concentración a las " + at + "." : "Próximo descanso a las " + at + ".");
        }
        skipBtn.setDisable(ses == null);
        skipBtn.setText(brk ? "Volver ya" : "Descansar ahora");
    }

    private void notifyAlert(String k) {
        Alerts.Type a = Alerts.get(k);
        renderAlerts();
        if (!s.alerts) {
            return;
        }
        toasts.show(a.message(), a.recommendation(), a.color(), "sleep".equals(k) ? 8000 : 6000);
        if (s.sound) {
            int n = "sleep".equals(k) ? 3 : 1;
            for (int i = 0; i < n; i++) {
                PauseTransition pt = new PauseTransition(Duration.millis(i * 400 + 1));
                pt.setOnFinished(e -> beep());
                pt.play();
            }
        }
    }

    static void beep() {
        try {
            java.awt.Toolkit.getDefaultToolkit().beep();
        } catch (Throwable ignored) {
            // sin sonido del sistema: no pasa nada
        }
    }

    void renderAlerts() {
        double now = mono();
        List<Widgets.AlertItem> items = new ArrayList<>();
        if (session != null) {
            for (int i = 0; i < session.alerts.size(); i++) {
                Session.AlertAt a = session.alerts.get(i);
                if (a.ack()) {
                    continue;
                }
                String mute = null;
                if (!"sleep".equals(a.key()) && !"brk".equals(a.key())) {
                    double until = session.rules.mutedUntil(a.key());
                    mute = until > now ? "Silenciado " + Num.round((until - now) / 60) + " min" : "Silenciar 15 min";
                }
                Alerts.Type t = Alerts.get(a.key());
                items.add(new Widgets.AlertItem(i, a.key(), t.message(), t.recommendation(), HM.format(a.at()), mute));
                if (items.size() == 5) {
                    break;
                }
            }
        }
        alertList.setItems(items, session != null ? "Nada que atender. Te avisaremos si algo cambia."
                : "Aquí verás los avisos de la sesión.");
        dndBtn.setText(dndUntil > now ? "Reactivar avisos" : "No molestar 30 min");
    }

    // ================================================================ Mi semana

    void refreshStats() {
        LocalDateTime today = LocalDateTime.now().toLocalDate().atStartOfDay();
        LocalDateTime start = today.minusDays(6);
        List<Store.SessionRow> rows = store.sessionsSince(start);
        int tot = rows.stream().mapToInt(Store.SessionRow::durationS).sum();
        int nAlerts = rows.stream().mapToInt(Store.SessionRow::alertTotal).sum();

        Function<Function<Store.SessionRow, Double>, Double> wavg = key -> {
            double sum = 0;
            double w = 0;
            for (Store.SessionRow r : rows) {
                Double v = key.apply(r);
                if (v != null && r.durationS() > 0) {
                    sum += v * r.durationS();
                    w += r.durationS();
                }
            }
            return w > 0 ? sum / w : null;
        };
        List<Store.SessionRow> withPres = rows.stream().filter(r -> r.presentS() != null).toList();
        int presTot = withPres.stream().mapToInt(Store.SessionRow::durationS).sum();
        Long pres = presTot > 0 ? Num.round(withPres.stream().mapToInt(Store.SessionRow::presentS).sum() * 100.0
                / presTot) : null;

        record DayData(LocalDateTime d0, String name, Map<String, Integer> counts, int sec) {
            int total() {
                return counts.values().stream().mapToInt(Integer::intValue).sum();
            }
        }
        List<DayData> days = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            LocalDateTime d0 = start.plusDays(i);
            LocalDateTime d1 = d0.plusDays(1);
            List<Store.SessionRow> dr = rows.stream().filter(r -> !r.start().isBefore(d0) && r.start().isBefore(d1))
                    .toList();
            Map<String, Integer> counts = new LinkedHashMap<>();
            for (String k : Alerts.ALL.keySet()) {
                counts.put(k, dr.stream().mapToInt(r -> r.counts().getOrDefault(k, 0)).sum());
            }
            days.add(new DayData(d0, i == 6 ? "hoy" : WEEKDAYS[weekday(d0)], counts,
                    dr.stream().mapToInt(Store.SessionRow::durationS).sum()));
        }
        List<Map.Entry<String, Integer>> by = new ArrayList<>();
        for (String k : Alerts.ALL.keySet()) {
            if (!"brk".equals(k)) {
                by.add(Map.entry(k, rows.stream().mapToInt(r -> r.counts().getOrDefault(k, 0)).sum()));
            }
        }
        by.sort(Comparator.comparingInt((Map.Entry<String, Integer> e) -> -e.getValue()));
        Map.Entry<String, Integer> worst = !by.isEmpty() && by.get(0).getValue() > 0 ? by.get(0) : null;
        DayData wday = days.get(0);
        for (DayData d : days) {
            if (d.total() > wday.total()) {
                wday = d;
            }
        }
        if (rows.isEmpty()) {
            inT.setText("Aún no hay sesiones esta semana");
            inD.setText("Empieza una sesión desde «Ahora»: se guarda sola cada 10 segundos y aquí verás tu resumen.");
        } else {
            inT.setText(worst != null ? "Tu punto débil esta semana: " + Alerts.get(worst.getKey()).name()
                    .toLowerCase(Locale.ROOT) + " (" + worst.getValue() + " " + (worst.getValue() == 1 ? "aviso"
                    : "avisos") + ")" : "Semana impecable: ningún aviso de hábitos");
            String txt = "Has trabajado " + dur(tot) + (pres != null ? ", el " + pres + " % en tu sitio" : "") + ".";
            if (wday.total() > 0) {
                txt += " El día con más avisos fue el " + WEEKDAYS_LONG[weekday(wday.d0())] + ".";
            }
            inD.setText(txt);
        }

        kpi("time", tot > 0 ? dur(tot) : "0 min", rows.size() + " " + (rows.size() == 1 ? "sesión" : "sesiones"));
        kpi("rate", tot >= 60 ? String.format(Locale.ROOT, "%.1f", nAlerts / (tot / 3600.0)).replace('.', ',') : "–",
                "Cuanto menos, mejor");
        Double fav = wavg.apply(Store.SessionRow::fav);
        Double dist = wavg.apply(Store.SessionRow::avgDist);
        Double front = wavg.apply(Store.SessionRow::frontPct);
        Double fat = wavg.apply(Store.SessionRow::avgFat);
        kpi("pos", fav == null ? "–" : Num.round(fav) + " %", "Del tiempo medido");
        kpi("dist", dist == null ? "–" : Num.round(dist) + " cm", dist == null || dist < s.minDist
                ? "Ideal: más de " + Num.g(s.minDist) + " cm" : "Bien: más de " + Num.g(s.minDist) + " cm");
        kpi("head", front == null ? "–" : Num.round(front) + " %", "Del tiempo medido");
        kpi("fat", fat == null ? "–" : String.valueOf(Num.round(fat)), "De 0 (despierto) a 100");

        Map<String, Integer> mix = new LinkedHashMap<>();
        Mood.MOODS.keySet().forEach(k -> mix.put(k, 0));
        for (Store.SessionRow r : rows) {
            r.moodMix().forEach((k, sec) -> mix.computeIfPresent(k, (x, v) -> v + sec));
        }
        int mtot = mix.values().stream().mapToInt(Integer::intValue).sum();
        List<Widgets.Part> parts = new ArrayList<>();
        for (String k : Mood.MOOD_ORDER) {
            if (mtot > 0 && mix.get(k) > 0) {
                parts.add(new Widgets.Part(Mood.MOODS.get(k).name(), mix.get(k) / (double) mtot,
                        Mood.MOOD_COLORS.get(k)));
            }
        }
        moodMix.updateData(parts);
        moodLeg.getChildren().clear();
        if (parts.isEmpty()) {
            moodLeg.getChildren().add(label("Aún no hay datos de ánimo: usa la cámara.", "muted"));
        } else {
            List<String[]> leg = new ArrayList<>();
            parts.forEach(pp -> leg.add(new String[]{"■", pp.color(), pp.name() + " " + Num.round(pp.frac() * 100)
                    + " %"}));
            moodLeg.getChildren().add(legend(leg));
        }
        Double moodAvg = wavg.apply(Store.SessionRow::avgMood);
        String top = null;
        int best = 0;
        for (Map.Entry<String, Integer> e : mix.entrySet()) {
            if (e.getValue() > best) {
                best = e.getValue();
                top = e.getKey();
            }
        }
        moodKpi.setText((top != null ? "Sobre todo: " + Mood.MOODS.get(top).name().toLowerCase(Locale.ROOT) : "")
                + (moodAvg != null ? " · ánimo medio " + Num.round(moodAvg) + "/100" : ""));

        Map<String, String> colors = new LinkedHashMap<>();
        Alerts.ALL.forEach((k, a) -> colors.put(k, a.color()));
        List<Widgets.Day> alertDays = new ArrayList<>();
        List<Widgets.Day> timeDays = new ArrayList<>();
        for (DayData d : days) {
            Map<String, Double> c = new LinkedHashMap<>();
            d.counts().forEach((k, n) -> c.put(k, (double) n));
            alertDays.add(new Widgets.Day(d.name(), c));
            timeDays.add(new Widgets.Day(d.name(), Map.of("t", (double) d.sec())));
        }
        bars.updateData(alertDays, colors);
        tbars.updateData(timeDays, Map.of("t", TEAL));

        tips.getChildren().clear();
        List<String[]> tl = new ArrayList<>();
        for (Map.Entry<String, Integer> e : by) {
            if (e.getValue() > 0 && tl.size() < 3) {
                tl.add(new String[]{Alerts.get(e.getKey()).name() + " · " + e.getValue() + " "
                        + (e.getValue() == 1 ? "aviso" : "avisos"), TIPS.get(e.getKey())});
            }
        }
        if (tl.isEmpty()) {
            tl.add(new String[]{"Sin nada que corregir", "Mantén tus pausas: son lo que más ayuda a largo plazo."});
        }
        for (String[] t : tl) {
            VBox b = new VBox(2, wrap(t[0], "bold"), wrap(t[1], "muted"));
            b.getStyleClass().add("box");
            tips.getChildren().add(b);
        }

        Store.LastMinutes lm = store.lastSessionMinutes();
        List<Widgets.Minute> mins = new ArrayList<>();
        for (Store.Minute m : lm.minutes()) {
            Map<String, Double> mv = new LinkedHashMap<>();
            mv.put("p", m.p());
            mv.put("h", m.h());
            mv.put("f", m.f());
            mv.put("a", m.a());
            mins.add(new Widgets.Minute(m.t(), mv));
        }
        line.updateData(mins);
        if (lm.info() != null) {
            LocalDateTime st = lm.info().start();
            String wd = WEEKDAYS_LONG[weekday(st)];
            lastS.setText(Character.toUpperCase(wd.charAt(0)) + wd.substring(1) + " " + DM.format(st) + ", "
                    + HM.format(st) + " · " + dur(lm.info().durationS()) + (lm.info().live() ? " · en curso" : ""));
        } else {
            lastS.setText("Aquí verás tu última sesión cuando dure al menos 2 minutos.");
        }

        table.getItems().setAll(rows);
        boolean has = store.hasSamples();
        show(clearBtn, has);
        show(sampleNote, has);
    }

    private void kpi(String key, String value, String sub) {
        kpis.get(key)[0].setText(value);
        kpis.get(key)[1].setText(sub);
    }

    private void clearSamples() {
        store.deleteSamples();
        refreshStats();
    }

    private void export() {
        FileChooser fc = new FileChooser();
        fc.setTitle("Guardar mis datos");
        fc.setInitialFileName("fokus-sesiones.csv");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV", "*.csv"));
        File f = fc.showSaveDialog(stage);
        if (f != null) {
            try {
                int n = store.exportCsv(f.toPath());
                toasts.show("Datos guardados", n + " sesiones en " + f, TEAL, 5000);
            } catch (Exception e) {
                toasts.show("No se pudo guardar", String.valueOf(e.getMessage()), RED, 6000);
            }
        }
    }

    private void wipe() {
        Alert box = new Alert(Alert.AlertType.CONFIRMATION);
        box.initOwner(stage);
        box.setTitle("Borrar historial");
        box.setHeaderText("¿Borrar todo el historial?");
        box.setContentText("Se eliminarán todas las sesiones y avisos guardados en este equipo. No se puede deshacer.");
        ButtonType yes = new ButtonType("Borrar", ButtonBar.ButtonData.OK_DONE);
        box.getButtonTypes().setAll(yes, new ButtonType("Cancelar", ButtonBar.ButtonData.CANCEL_CLOSE));
        if (box.showAndWait().filter(b -> b == yes).isPresent()) {
            if (session != null) {
                end();
            }
            store.deleteAll();
            refreshStats();
            toasts.show("Historial borrado", "Empezamos de cero.", TEAL, 4000);
        }
    }

    /** Al cerrar la ventana o cambiar de perfil: guarda la sesión y apaga la cámara. */
    void close() {
        timer.stop();
        if (wizard != null) {
            wizard.stage().close();
        }
        end();
        releaseCamera();
    }

    // ================================================================ perfiles

    private final VBox perfilBox = new VBox(6);
    private final Button borrarPerfilBtn = button("Borrar este perfil", "danger", null);

    /** Muestra el perfil abierto en la barra lateral y activa «Cambiar de perfil» y «Borrar este perfil». */
    void setPerfil(String nombre, Runnable cambiar, Runnable borrar) {
        Button b = button("Cambiar de perfil", "cambiar", cambiar);
        perfilBox.getChildren().setAll(label("Perfil"), label(nombre, "perfil-actual"), b);
        show(perfilBox, true);
        borrarPerfilBtn.setOnAction(e -> borrar.run());
        show(borrarPerfilBtn, true);
    }

    // usados por la prueba automática
    boolean hasSession() {
        return session != null;
    }

    int sessionSeconds() {
        return session == null ? 0 : session.sec;
    }
}
