package es.fokus.escritorio;

import es.fokus.core.Alerts;
import es.fokus.core.Num;
import javafx.animation.PauseTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TitledPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;
import javafx.util.Duration;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.DoubleFunction;

import static es.fokus.escritorio.Colores.AMBER;
import static es.fokus.escritorio.Colores.INK;
import static es.fokus.escritorio.Colores.LINE;
import static es.fokus.escritorio.Colores.MUTE;
import static es.fokus.escritorio.Colores.NAVY;
import static es.fokus.escritorio.Colores.REDBG;
import static es.fokus.escritorio.Colores.SOFT;
import static es.fokus.escritorio.Colores.TEAL;
import static es.fokus.escritorio.Colores.VIOLET;
import static es.fokus.escritorio.Colores.c;

/**
 * Piezas de la interfaz: tarjetas, comprobaciones, gráficas dibujadas a mano y avisos.
 *
 * <p>Mismo lenguaje visual que la web: una frase de estado arriba, comprobaciones con palabras (no cifras)
 * y los detalles técnicos plegados.
 */
final class Widgets {
    private Widgets() {
    }

    // ---------------------------------------------------------------- ayudas

    static Label label(String text, String... clases) {
        Label l = new Label(text);
        l.getStyleClass().addAll(clases);
        return l;
    }

    static Label wrap(String text, String... clases) {
        Label l = label(text, clases);
        l.setWrapText(true);
        l.setMinHeight(Region.USE_PREF_SIZE);
        l.setMaxWidth(Double.MAX_VALUE);
        return l;
    }

    static Button button(String text, String clase, Runnable action) {
        Button b = new Button(text);
        if (clase != null) {
            b.getStyleClass().add(clase);
        }
        if (action != null) {
            b.setOnAction(e -> action.run());
        }
        return b;
    }

    static VBox card(String clase) {
        VBox v = new VBox();
        v.getStyleClass().add(clase);
        return v;
    }

    static VBox card() {
        return card("card");
    }

    static Region spacer() {
        Region r = new Region();
        HBox.setHgrow(r, Priority.ALWAYS);
        return r;
    }

    /** Cambia la clase de estado (ok, warn, bad…) de un nodo. */
    static void setState(Node n, String state) {
        n.getStyleClass().removeAll("ok", "warn", "bad", "info", "idle", "off");
        n.getStyleClass().add(state);
    }

    static Font font(double size, boolean bold) {
        return Font.font(null, bold ? FontWeight.BOLD : FontWeight.NORMAL, size);
    }

    /** Lienzo que se redimensiona con su contenedor y se vuelve a dibujar. */
    abstract static class Lienzo extends Pane {
        final Canvas canvas = new Canvas();

        Lienzo() {
            getChildren().add(canvas);
            widthProperty().addListener(o -> redraw());
            heightProperty().addListener(o -> redraw());
        }

        @Override
        protected void layoutChildren() {
            canvas.setWidth(getWidth());
            canvas.setHeight(getHeight());
        }

        void redraw() {
            canvas.setWidth(getWidth());
            canvas.setHeight(getHeight());
            GraphicsContext g = canvas.getGraphicsContext2D();
            g.clearRect(0, 0, getWidth(), getHeight());
            draw(g, getWidth(), getHeight());
        }

        abstract void draw(GraphicsContext g, double w, double h);
    }

    /** Lienzo de tamaño fijo. */
    abstract static class Fijo extends Lienzo {
        Fijo(double w, double h) {
            setMinSize(w, h);
            setPrefSize(w, h);
            setMaxSize(w, h);
        }
    }

    // ---------------------------------------------------------------- tarjeta de estado

    /** Tarjeta de estado: una frase grande que responde «¿cómo voy?» y qué hacer. */
    static class Hero extends HBox {
        final Label icon = new Label();
        final Label title = wrap("", "big");
        final Label desc = wrap("");
        final Label meta = wrap("", "muted");
        private String key;

        Hero() {
            getStyleClass().add("hero");
            icon.setMinSize(68, 68);
            icon.setMaxSize(68, 68);
            icon.setAlignment(Pos.CENTER);
            desc.setStyle("-fx-font-size: 16px;");
            VBox v = new VBox(4, title, desc, meta);
            VBox.setMargin(meta, new Insets(4, 0, 0, 0));
            HBox.setHgrow(v, Priority.ALWAYS);
            getChildren().addAll(icon, v);
        }

        void set(String tone, String glyph, String t, String d, String m) {
            String k = tone + glyph;
            if (!k.equals(key)) {
                key = k;
                String[] fg = Colores.TONES.get(tone);
                setStyle("-fx-border-color: " + LINE + " " + LINE + " " + LINE + " " + fg[0]
                        + "; -fx-border-width: 1 1 1 8;");
                icon.setStyle("-fx-background-color: " + fg[1] + "; -fx-text-fill: " + fg[0]
                        + "; -fx-background-radius: 34; -fx-font-size: 30px; -fx-font-weight: bold;");
                icon.setText(glyph);
            }
            title.setText(t);
            desc.setText(d);
            meta.setText(m);
        }
    }

    // ---------------------------------------------------------------- brújula y carita

    /** Hacia dónde apunta la cara: el punto se mueve con el giro y la inclinación, y rota con el ladeo. */
    static class HeadCompass extends Fijo {
        private double[] v;
        private String color = LINE;
        private double limit = 25;

        HeadCompass() {
            super(56, 56);
        }

        void set(Number yaw, Number pitch, Number roll, String color, double limit) {
            this.v = yaw == null ? null : new double[]{yaw.doubleValue(), pitch == null ? 0 : pitch.doubleValue(),
                roll == null ? 0 : roll.doubleValue()};
            this.color = color;
            this.limit = limit;
            redraw();
        }

        @Override
        void draw(GraphicsContext g, double w, double h) {
            g.setStroke(c(LINE));
            g.setLineWidth(1);
            g.setFill(c(SOFT));
            g.fillOval(3, 3, 50, 50);
            g.strokeOval(3, 3, 50, 50);
            g.strokeLine(28, 4, 28, 52);
            g.strokeLine(4, 28, 52, 28);
            g.setLineDashes(4, 3);
            double r = limit / 45 * 17;
            g.strokeOval(28 - r, 28 - r, 2 * r, 2 * r);
            g.setLineDashes();
            if (v == null) {
                return;
            }
            // el vídeo se ve en espejo: girar a tu izquierda mueve el punto a la izquierda
            double x = 28 - Num.clamp(v[0] / 45, -1, 1) * 17;
            double y = 28 + Num.clamp(v[1] / 45, -1, 1) * 17;
            g.save();
            g.translate(x, y);
            g.rotate(-v[2]);
            g.setFill(c(color));
            g.fillOval(-7.5, -9, 15, 18);
            g.setStroke(Color.WHITE);
            g.setLineWidth(1.6);
            g.strokeLine(-4, -2, 4, -2);
            g.restore();
        }
    }

    /** Una carita que cambia de gesto con el ánimo detectado (cejas y boca). */
    static class MoodFace extends Fijo {
        /** Curva de la boca (+ sonrisa), inclinación de cejas, ojos muy abiertos, boca abierta. */
        static final Map<String, double[]> SHAPES = Map.of(
                "happy", new double[]{6, 0, 0, 0}, "calm", new double[]{1.5, 0, 0, 0},
                "focus", new double[]{0, 2.5, 0, 0}, "tense", new double[]{-1.5, 4.5, 0, 0},
                "low", new double[]{-5, -3, 0, 0}, "surprise", new double[]{0, -1, 1, 1});
        private String mood;
        private String color = LINE;

        MoodFace() {
            super(56, 56);
        }

        void set(String mood, String color) {
            this.mood = mood;
            this.color = color;
            redraw();
        }

        @Override
        void draw(GraphicsContext g, double w, double h) {
            g.setStroke(c(LINE));
            g.setLineWidth(1);
            g.setFill(c(SOFT));
            g.fillOval(3, 3, 50, 50);
            g.strokeOval(3, 3, 50, 50);
            if (mood == null) {
                return;
            }
            double[] s = SHAPES.getOrDefault(mood, SHAPES.get("calm"));
            boolean wide = s[2] > 0;
            g.setFill(c(color));
            g.fillOval(9, 9, 38, 38);
            g.setFill(Color.WHITE);
            double er = wide ? 3.2 : 2.4;
            g.fillOval(21 - er, 25 - er, 2 * er, 2 * er);
            g.fillOval(35 - er, 25 - er, 2 * er, 2 * er);
            g.setStroke(Color.WHITE);
            g.setLineWidth(2.2);
            g.setLineCap(StrokeLineCap.ROUND);
            double up = wide ? 3 : 0;
            // cejas: brow > 0 baja el centro (ceño), < 0 lo sube (tristeza / sorpresa)
            g.strokeLine(17, 19 - up, 25, 19 + s[1] / 2 - up);
            g.strokeLine(39, 19 - up, 31, 19 + s[1] / 2 - up);
            if (s[3] > 0) {
                g.fillOval(28 - 3.2, 36 - 4, 6.4, 8);
                return;
            }
            g.beginPath();
            g.moveTo(21, 35);
            g.quadraticCurveTo(28, 35 + s[0], 35, 35);
            g.stroke();
        }
    }

    // ---------------------------------------------------------------- comprobación

    /** Una comprobación: nombre, estado, valor en palabras, explicación y ayuda plegada. */
    static class CheckTile extends VBox {
        final Label pill = label("Sin datos", "pill");
        final Label value = wrap("–", "value");
        final Label hint = wrap("", "muted");
        final HeadCompass compass;
        final MoodFace face;
        final ProgressBar bar;

        CheckTile(String name, String help, boolean withCompass, boolean withFace) {
            getStyleClass().add("card");
            setSpacing(5);
            setPadding(new Insets(14, 16, 14, 16));
            HBox top = new HBox(label(name, "bold"), spacer(), pill);
            top.setAlignment(Pos.CENTER_LEFT);
            HBox row = new HBox(8, value);
            row.setAlignment(Pos.CENTER_LEFT);
            HBox.setHgrow(value, Priority.ALWAYS);
            compass = withCompass ? new HeadCompass() : null;
            face = withFace ? new MoodFace() : null;
            if (compass != null) {
                row.getChildren().add(compass);
            }
            if (face != null) {
                row.getChildren().add(face);
            }
            hint.setMinHeight(34);
            hint.setAlignment(Pos.TOP_LEFT);
            getChildren().addAll(top, row, hint);
            if (!withCompass) {
                bar = new ProgressBar(0);
                bar.setMaxWidth(Double.MAX_VALUE);
                bar.setPrefHeight(6);
                getChildren().add(bar);
            } else {
                bar = null;
            }
            Button how = button("¿Cómo se mide?", "how", null);
            Label helpText = wrap(help, "muted");
            helpText.setVisible(false);
            helpText.setManaged(false);
            how.setOnAction(e -> {
                helpText.setVisible(!helpText.isVisible());
                helpText.setManaged(helpText.isVisible());
            });
            getChildren().addAll(how, helpText);
        }

        void set(String state, String pillText, String v, String h, Double frac) {
            setState(pill, state);
            pill.setText(pillText);
            value.setText(v);
            hint.setText(h);
            if (bar != null) {
                setState(bar, "ok".equals(state) ? "ok" : "bad".equals(state) ? "bad" : "warn");
                bar.setProgress(frac == null ? 0 : Num.clamp01(frac));
            }
        }
    }

    // ---------------------------------------------------------------- anillo del Pomodoro

    /** Anillo del Pomodoro con el tiempo restante en el centro. */
    static class Ring extends Fijo {
        private double frac = 1;
        private String text = "25:00";
        private String sub = "Concentración";
        private String color = TEAL;

        Ring() {
            super(150, 150);
        }

        void set(double frac, String text, String sub, String color) {
            this.frac = frac;
            this.text = text;
            this.sub = sub;
            this.color = color;
            redraw();
        }

        @Override
        void draw(GraphicsContext g, double w, double h) {
            g.setLineWidth(12);
            g.setStroke(c(LINE));
            g.strokeOval(9, 9, 132, 132);
            g.setStroke(c(color));
            g.setLineCap(StrokeLineCap.ROUND);
            g.strokeArc(9, 9, 132, 132, 90, -360 * Num.clamp01(frac), javafx.scene.shape.ArcType.OPEN);
            g.setTextAlign(TextAlignment.CENTER);
            g.setTextBaseline(VPos.CENTER);
            g.setFont(font(30, true));
            g.setFill(c(INK));
            g.fillText(text, 75, 66);
            g.setFont(font(12, true));
            g.setFill(c(MUTE));
            g.fillText(sub, 75, 94);
        }
    }

    // ---------------------------------------------------------------- opciones

    /** Grupo de opciones excluyentes con aspecto de interruptor segmentado. */
    static class Segmented extends HBox {
        final Map<String, ToggleButton> buttons = new LinkedHashMap<>();
        Consumer<String> onChange = k -> { };

        Segmented(List<String[]> options) {
            getStyleClass().add("seg");
            setMaxWidth(Region.USE_PREF_SIZE);
            ToggleGroup group = new ToggleGroup();
            for (String[] o : options) {
                ToggleButton b = new ToggleButton(o[1]);
                b.setToggleGroup(group);
                b.setOnAction(e -> {
                    b.setSelected(true); // no se puede dejar sin elegir
                    onChange.accept(o[0]);
                });
                buttons.put(o[0], b);
                getChildren().add(b);
            }
        }

        void select(String key) {
            buttons.forEach((k, b) -> b.setSelected(k.equals(key)));
        }
    }

    /** Botón grande con título y explicación, para elegir una opción. */
    static class OptionCard extends ToggleButton {
        private final VBox v;

        OptionCard(String title, String desc) {
            getStyleClass().add("opt");
            Label t = label(title, "bold");
            Label d = wrap(desc, "muted");
            v = new VBox(2, t, d);
            v.setMouseTransparent(true);
            setGraphic(v);
            setMinHeight(84);
            setPrefWidth(0); // en una fila, todas las tarjetas igual de anchas
            setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(this, Priority.ALWAYS);
            setCursor(Cursor.HAND);
        }

        /** El texto ajusta en varias líneas: la altura depende del ancho real de la tarjeta. */
        @Override
        protected double computePrefHeight(double width) {
            double w = width > 0 ? width : getWidth();
            double side = snappedLeftInset() + snappedRightInset();
            double inner = w > side ? w - side : 280;
            return Math.max(84, v.prefHeight(inner) + snappedTopInset() + snappedBottomInset());
        }
    }

    /** Sección plegable (los detalles que no hacen falta a diario). */
    static class Fold extends TitledPane {
        final VBox lay = new VBox(8);

        Fold(String title, boolean open) {
            setText(title);
            setContent(lay);
            setExpanded(open);
            setAnimated(false);
            setMaxWidth(Double.MAX_VALUE);
        }
    }

    // ---------------------------------------------------------------- avisos

    /** Un aviso en la lista: posición, tipo, título, recomendación, hora y texto del botón de silenciar. */
    record AlertItem(int index, String key, String title, String rec, String at, String muteText) {
    }

    /** Avisos de la sesión con acciones: «Entendido» y «Silenciar 15 min». */
    static class AlertList extends VBox {
        Consumer<Integer> onAck = i -> { };
        Consumer<String> onMute = k -> { };
        private Object sig;

        AlertList() {
            super(8);
        }

        void setItems(List<AlertItem> items, String empty) {
            Object s = List.of(items, empty);
            if (Objects.equals(s, sig)) {
                return;
            }
            sig = s;
            getChildren().clear();
            if (items.isEmpty()) {
                Label ok = label("✓", "bold");
                ok.setStyle("-fx-text-fill: " + TEAL + "; -fx-font-size: 18px;");
                Label t = wrap(empty, "muted");
                t.setStyle("-fx-font-size: 14px;");
                HBox h = new HBox(8, ok, t);
                h.setAlignment(Pos.CENTER_LEFT);
                getChildren().add(h);
                return;
            }
            for (AlertItem a : items) {
                String color = Alerts.get(a.key()).color();
                VBox f = new VBox(3);
                f.setPadding(new Insets(10, 12, 10, 12));
                f.setStyle("-fx-background-color: " + SOFT + "; -fx-border-color: transparent transparent transparent "
                        + color + "; -fx-border-width: 0 0 0 4; -fx-background-radius: 10; -fx-border-radius: 10;");
                Label t = wrap(a.title(), "bold");
                HBox.setHgrow(t, Priority.ALWAYS);
                HBox top = new HBox(8, t, label(a.at(), "muted"));
                HBox acts = new HBox(6, spacer(), button("Entendido", null, () -> onAck.accept(a.index())));
                acts.setAlignment(Pos.CENTER_RIGHT);
                if (a.muteText() != null) {
                    acts.getChildren().add(button(a.muteText(), "ghost", () -> onMute.accept(a.key())));
                }
                f.getChildren().addAll(top, wrap(a.rec(), "muted"), acts);
                getChildren().add(f);
            }
        }
    }

    // ---------------------------------------------------------------- gráficas

    /** Distancia de los últimos 3 minutos, con el mínimo y la zona de riesgo. */
    static class DistanceChart extends Lienzo {
        static final double LO = 20, HI = 110;
        static final int N = 180;
        private List<Double> series = List.of();
        private double threshold = 60;

        DistanceChart() {
            setMinHeight(240);
            setPrefHeight(240);
        }

        void updateData(List<Double> s, double threshold) {
            this.series = new ArrayList<>(s);
            this.threshold = threshold;
            redraw();
        }

        @Override
        void draw(GraphicsContext g, double w, double h) {
            double ml = 40, mr = 12, mt = 12, mb = 24;
            double pw = w - ml - mr, ph = h - mt - mb;
            DoubleFunction<Double> y = v -> mt + ph * (1 - (Num.clamp(v, LO, HI) - LO) / (HI - LO));
            int n = series.size();
            g.setFill(c(REDBG));
            g.fillRect(ml, y.apply(threshold), pw, y.apply(LO) - y.apply(threshold));
            g.setFont(font(12, false));
            g.setTextBaseline(VPos.CENTER);
            for (int v : new int[]{40, 60, 80, 100}) {
                g.setStroke(c(LINE));
                g.setLineWidth(1);
                g.strokeLine(ml, y.apply(v), w - mr, y.apply(v));
                g.setFill(c(MUTE));
                g.setTextAlign(TextAlignment.RIGHT);
                g.fillText(String.valueOf(v), ml - 8, y.apply(v));
            }
            g.setStroke(c(AMBER));
            g.setLineWidth(2);
            g.setLineDashes(6, 4);
            g.strokeLine(ml, y.apply(threshold), w - mr, y.apply(threshold));
            g.setLineDashes();
            g.setFont(font(12, true));
            g.setFill(c(AMBER));
            g.setTextAlign(TextAlignment.LEFT);
            g.setTextBaseline(VPos.BASELINE);
            g.fillText("Mínimo " + Num.g(threshold) + " cm", ml + 8, y.apply(threshold) - 6);
            g.setStroke(c(TEAL));
            g.setLineWidth(2.5);
            boolean down = false;
            g.beginPath();
            for (int i = 0; i < n; i++) {
                Double v = series.get(i);
                if (v == null) {
                    down = false;
                    continue;
                }
                double px = ml + pw * (i + N - n) / (N - 1.0);
                if (down) {
                    g.lineTo(px, y.apply(v));
                } else {
                    g.moveTo(px, y.apply(v));
                }
                down = true;
            }
            g.stroke();
            g.setFont(font(12, false));
            g.setFill(c(MUTE));
            g.fillText("hace 3 min", ml, h - 6);
            g.setTextAlign(TextAlignment.RIGHT);
            g.fillText("ahora", w - mr, h - 6);
            if (n == 0) {
                g.setTextAlign(TextAlignment.CENTER);
                g.setTextBaseline(VPos.CENTER);
                g.fillText("Empieza una sesión para ver la distancia", ml + pw / 2, mt + ph / 2);
            }
        }
    }

    /** Un día de las barras: nombre y valores por tipo. */
    record Day(String name, Map<String, Double> values) {
        double total() {
            return values.values().stream().mapToDouble(Double::doubleValue).sum();
        }
    }

    /** Barras por día, apiladas por tipo, con el total encima. */
    static class BarsChart extends Lienzo {
        private List<Day> days = List.of();
        private Map<String, String> colors = Map.of();
        private final DoubleFunction<String> fmt;
        private final double minMax;

        BarsChart(DoubleFunction<String> fmt, double minMax) {
            this.fmt = fmt;
            this.minMax = minMax;
            setMinHeight(210);
            setPrefHeight(210);
        }

        void updateData(List<Day> days, Map<String, String> colors) {
            this.days = days;
            this.colors = colors;
            redraw();
        }

        @Override
        void draw(GraphicsContext g, double w, double h) {
            if (days.isEmpty()) {
                return;
            }
            double top = 22, bottom = 24, gap = 10;
            int n = days.size();
            double bw = (w - gap * (n - 1)) / n;
            double mx = minMax;
            for (Day d : days) {
                mx = Math.max(mx, d.total());
            }
            g.setTextAlign(TextAlignment.CENTER);
            g.setTextBaseline(VPos.CENTER);
            for (int i = 0; i < n; i++) {
                Day d = days.get(i);
                double x0 = i * (bw + gap);
                double yb = h - bottom;
                for (Map.Entry<String, Double> e : d.values().entrySet()) {
                    if (e.getValue() == 0) {
                        continue;
                    }
                    double hh = (h - top - bottom) * e.getValue() / mx;
                    g.setFill(c(colors.getOrDefault(e.getKey(), MUTE)));
                    g.fillRoundRect(x0, yb - hh, bw, Math.max(1, hh - 2), 6, 6);
                    yb -= hh;
                }
                g.setFont(font(12, true));
                g.setFill(c(MUTE));
                g.fillText(fmt.apply(d.total()), x0 + bw / 2, yb - 10);
                boolean last = i == n - 1;
                g.setFont(font(12, last));
                g.setFill(c(last ? INK : MUTE));
                g.fillText(d.name(), x0 + bw / 2, h - 10);
            }
        }
    }

    /** Un trozo de la mezcla de ánimos: nombre, fracción y color. */
    record Part(String name, double frac, String color) {
    }

    /** Barra apilada con el porcentaje de tiempo de cada ánimo. */
    static class MoodMix extends Lienzo {
        private List<Part> parts = List.of();

        MoodMix() {
            setMinHeight(30);
            setPrefHeight(30);
        }

        void updateData(List<Part> parts) {
            this.parts = parts;
            redraw();
        }

        @Override
        void draw(GraphicsContext g, double w, double h) {
            g.save();
            g.beginPath();
            g.moveTo(8, 0);
            g.arcTo(w, 0, w, h, 8);
            g.arcTo(w, h, 0, h, 8);
            g.arcTo(0, h, 0, 0, 8);
            g.arcTo(0, 0, w, 0, 8);
            g.closePath();
            g.clip();
            g.setFill(c(SOFT));
            g.fillRect(0, 0, w, h);
            double x = 0;
            g.setFont(font(12, true));
            g.setTextAlign(TextAlignment.CENTER);
            g.setTextBaseline(VPos.CENTER);
            for (Part p : parts) {
                double bw = w * p.frac();
                g.setFill(c(p.color()));
                g.fillRect(x, 0, bw + 0.5, h);
                if (bw > 44) {
                    g.setFill(Color.WHITE);
                    g.fillText(Num.round(p.frac() * 100) + " %", x + bw / 2, h / 2);
                }
                x += bw;
            }
            g.restore();
        }
    }

    /** Un minuto de la última sesión: hora y valores de 0 a 100 por serie. */
    record Minute(LocalDateTime t, Map<String, Double> v) {
    }

    /** Series de 0 a 100 minuto a minuto (postura, cabeza de frente, cansancio, ánimo). */
    static class LineChart extends Lienzo {
        static final String[][] SERIES = {{"p", TEAL}, {"h", NAVY}, {"f", VIOLET}, {"a", "#d0607a"}};
        private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");
        private List<Minute> mins = List.of();

        LineChart() {
            setMinHeight(220);
            setPrefHeight(220);
        }

        void updateData(List<Minute> mins) {
            this.mins = mins;
            redraw();
        }

        @Override
        void draw(GraphicsContext g, double w, double h) {
            double ml = 34, mr = 10, mt = 10, mb = 22;
            g.setFont(font(12, false));
            int n = mins.size();
            if (n < 2) {
                g.setFill(c(MUTE));
                g.setTextAlign(TextAlignment.CENTER);
                g.setTextBaseline(VPos.CENTER);
                g.fillText("Hace falta al menos 2 minutos de sesión para dibujarla.", w / 2, h / 2);
                return;
            }
            DoubleFunction<Double> y = v -> mt + (h - mt - mb) * (1 - v / 100);
            g.setTextBaseline(VPos.CENTER);
            for (int v : new int[]{0, 50, 100}) {
                g.setStroke(c(LINE));
                g.setLineWidth(1);
                g.strokeLine(ml, y.apply(v), w - mr, y.apply(v));
                g.setFill(c(MUTE));
                g.setTextAlign(TextAlignment.RIGHT);
                g.fillText(String.valueOf(v), ml - 6, y.apply(v));
            }
            for (String[] s : SERIES) {
                g.setStroke(c(s[1]));
                g.setLineWidth(2.4);
                g.beginPath();
                boolean down = false;
                for (int i = 0; i < n; i++) {
                    Double v = mins.get(i).v().get(s[0]);
                    if (v == null) {
                        down = false;
                        continue;
                    }
                    double px = ml + (w - ml - mr) * i / (n - 1.0);
                    if (down) {
                        g.lineTo(px, y.apply(v));
                    } else {
                        g.moveTo(px, y.apply(v));
                    }
                    down = true;
                }
                g.stroke();
            }
            g.setFill(c(MUTE));
            g.setTextBaseline(VPos.BASELINE);
            g.setTextAlign(TextAlignment.LEFT);
            g.fillText(HM.format(mins.get(0).t()), ml, h - 5);
            g.setTextAlign(TextAlignment.RIGHT);
            g.fillText(HM.format(mins.get(n - 1).t()), w - mr, h - 5);
        }
    }

    // ---------------------------------------------------------------- avisos flotantes

    /** Avisos que aparecen abajo a la derecha de la ventana y se van solos. */
    static class Toasts extends VBox {
        Toasts() {
            super(8);
            setAlignment(Pos.BOTTOM_RIGHT);
            setPadding(new Insets(16));
            setPickOnBounds(false);
            setMouseTransparent(true);
            StackPane.setAlignment(this, Pos.BOTTOM_RIGHT);
            setMaxSize(400, Double.MAX_VALUE);
        }

        void show(String title, String body, String accent, int ms) {
            VBox t = new VBox(2, wrap(title, "toast-title"), wrap(body));
            t.getStyleClass().add("toast");
            t.setStyle("-fx-border-color: transparent transparent transparent " + accent
                    + "; -fx-border-width: 0 0 0 6; -fx-border-radius: 12;");
            t.setMaxWidth(370);
            t.setPrefWidth(370);
            getChildren().add(t);
            PauseTransition p = new PauseTransition(Duration.millis(ms));
            p.setOnFinished(e -> getChildren().remove(t));
            p.play();
        }

        void show(String title, String body, String accent) {
            show(title, body, accent, 6000);
        }
    }
}
