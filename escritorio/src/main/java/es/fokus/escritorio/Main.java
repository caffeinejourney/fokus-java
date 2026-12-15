package es.fokus.escritorio;

import javafx.application.Application;

/**
 * Punto de entrada del ejecutable. Va en una clase aparte de {@link FokusApp} para que el .jar
 * con todas las dependencias arranque JavaFX sin necesitar el module-path.
 */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        Application.launch(FokusApp.class, args);
    }
}
