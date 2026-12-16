package es.fokus.escritorio;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.function.Consumer;

import static es.fokus.escritorio.Widgets.button;
import static es.fokus.escritorio.Widgets.label;
import static es.fokus.escritorio.Widgets.wrap;

/** Pantalla de inicio: elegir perfil y escribir su contraseña, o crear un perfil nuevo. */
final class PantallaPerfiles {
    private final Perfiles perfiles;
    private final Consumer<Perfiles.Perfil> alEntrar;
    private final StackPane root = new StackPane();
    private final VBox card = new VBox(12);
    private final Label error = wrap("");

    PantallaPerfiles(Perfiles perfiles, Consumer<Perfiles.Perfil> alEntrar) {
        this.perfiles = perfiles;
        this.alEntrar = alEntrar;
        root.getStyleClass().add("login");
        card.getStyleClass().addAll("card", "login-card");
        card.setMaxWidth(460);
        card.setMaxHeight(StackPane.USE_PREF_SIZE);
        card.setPadding(new Insets(28, 32, 28, 32));
        error.getStyleClass().add("error-box");
        root.getChildren().add(card);
        if (perfiles.lista().isEmpty()) {
            crear();
        } else {
            elegir(null);
        }
    }

    Parent root() {
        return root;
    }

    private void mostrarError(String msg) {
        error.setText(msg);
        VentanaPrincipal.show(error, msg != null);
    }

    private VBox cabecera(String titulo, String texto) {
        HBox logo = new HBox(label("fokus", "logo"), label(".", "logo-dot"));
        logo.getStyleClass().add("login-logo");
        return new VBox(10, logo, label(titulo, "h1"), wrap(texto, "muted"));
    }

    /** Lista de perfiles: se elige uno y se escribe su contraseña. */
    private void elegir(Perfiles.Perfil marcado) {
        ToggleGroup grupo = new ToggleGroup();
        FlowPane botones = new FlowPane(8, 8);
        PasswordField clave = new PasswordField();
        clave.setPromptText("Contraseña");
        Button entrar = button("Entrar", "primary", null);
        for (Perfiles.Perfil p : perfiles.lista()) {
            ToggleButton b = new ToggleButton(p.nombre);
            b.getStyleClass().add("perfil");
            b.setUserData(p);
            b.setToggleGroup(grupo);
            b.setOnAction(e -> {
                if (!b.isSelected()) {
                    b.setSelected(true);
                }
                mostrarError(null);
                clave.requestFocus();
            });
            if (marcado != null && marcado.id.equals(p.id) || perfiles.lista().size() == 1) {
                b.setSelected(true);
            }
            botones.getChildren().add(b);
        }
        Runnable intentar = () -> {
            if (grupo.getSelectedToggle() == null) {
                mostrarError("Elige tu perfil.");
                return;
            }
            Perfiles.Perfil p = (Perfiles.Perfil) grupo.getSelectedToggle().getUserData();
            switch (perfiles.entrar(p, clave.getText())) {
                case Perfiles.Dentro d -> {
                    clave.clear();
                    alEntrar.accept(d.perfil());
                }
                case Perfiles.ClaveMal m -> {
                    clave.clear();
                    mostrarError("Contraseña incorrecta. " + (m.intentosRestantes() == 1
                            ? "Te queda 1 intento antes de esperar un minuto."
                            : "Te quedan " + m.intentosRestantes() + " intentos."));
                }
                case Perfiles.Bloqueado b -> {
                    clave.clear();
                    mostrarError("Demasiados intentos. Espera " + b.segundos() + " s y vuelve a probar.");
                }
            }
        };
        entrar.setOnAction(e -> intentar.run());
        clave.setOnAction(e -> intentar.run());
        entrar.setDefaultButton(true);
        entrar.setMaxWidth(Double.MAX_VALUE);

        Button nuevo = button("Crear otro perfil", "ghost", this::crear);
        mostrarError(null);
        card.getChildren().setAll(cabecera("¿Quién eres?", "Elige tu perfil. Cada uno tiene su propio historial, "
                + "ajustes y calibración."), botones, clave, error, entrar, nuevo);
        if (grupo.getSelectedToggle() != null) {
            clave.requestFocus();
        }
    }

    /** Formulario para crear un perfil. */
    private void crear() {
        boolean primero = perfiles.lista().isEmpty();
        TextField nombre = new TextField();
        nombre.setPromptText("Tu nombre");
        PasswordField clave = new PasswordField();
        clave.setPromptText("Contraseña (al menos " + Perfiles.MIN_CLAVE + " caracteres)");
        PasswordField repetida = new PasswordField();
        repetida.setPromptText("Repite la contraseña");
        Button crear = button("Crear perfil y entrar", "primary", null);
        crear.setDefaultButton(true);
        crear.setMaxWidth(Double.MAX_VALUE);
        Runnable hacer = () -> {
            String problema = perfiles.problemaAlCrear(nombre.getText(), clave.getText(), repetida.getText());
            if (problema != null) {
                mostrarError(problema);
                return;
            }
            try {
                Perfiles.Perfil p = perfiles.crear(nombre.getText(), clave.getText());
                alEntrar.accept(p);
            } catch (Exception ex) {
                mostrarError("No se pudo crear el perfil: " + ex.getMessage());
            }
        };
        crear.setOnAction(e -> hacer.run());
        repetida.setOnAction(e -> hacer.run());

        String texto = primero
                ? "Así, si varias personas usan Fokus en este equipo, cada una ve solo lo suyo."
                : "El perfil nuevo empieza con su propio historial, vacío salvo los datos de ejemplo.";
        mostrarError(null);
        VBox v = cabecera(primero ? "Crea tu perfil" : "Nuevo perfil", texto);
        card.getChildren().setAll(v, nombre, clave, repetida);
        if (perfiles.heredaHistorial()) {
            Label nota = wrap("Este perfil se quedará con el historial que ya hay en este equipo.", "muted");
            card.getChildren().add(nota);
        }
        card.getChildren().addAll(error, crear);
        if (!primero) {
            card.getChildren().add(button("Volver", "ghost", () -> elegir(null)));
        }
        nombre.requestFocus();
    }
}
