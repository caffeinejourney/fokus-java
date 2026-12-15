package es.fokus.core;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Tipos de aviso: nombre, mensaje, recomendación y color. El orden es el de la interfaz. */
public final class Alerts {
    private Alerts() {
    }

    public record Type(String name, String message, String recommendation, String color) {
    }

    public static final Map<String, Type> ALL;

    static {
        Map<String, Type> m = new LinkedHashMap<>();
        m.put("dist", new Type("Distancia", "Estás muy cerca de la pantalla",
                "Échate un poco hacia atrás: lo ideal es más de 60 cm.", "#0c8f86"));
        m.put("light", new Type("Luz", "Hay poca luz",
                "Enciende una lámpara o abre la persiana para no forzar la vista.", "#b86e0b"));
        m.put("post", new Type("Postura", "Te estás encorvando",
                "Apoya la espalda, baja los hombros y sube la cabeza.", "#c43d3d"));
        m.put("head", new Type("Cabeza", "Tienes la cabeza girada",
                "Pon la pantalla justo delante de ti para no forzar el cuello.", "#2a4a68"));
        m.put("brk", new Type("Descanso", "Hora de descansar",
                "Levántate, estira y mira lejos unos minutos.", "#9aa9b8"));
        m.put("sleep", new Type("Sueño", "¿Te estás durmiendo?",
                "Llevas varios segundos con los ojos cerrados. Levántate o bebe agua.", "#6a4cc0"));
        m.put("fatigue", new Type("Cansancio", "Se te ve cansado",
                "Haz una pausa de 5 minutos: camina un poco o mira por la ventana.", "#a07ce0"));
        m.put("mood", new Type("Tensión", "Llevas un rato con el gesto tenso",
                "Suelta los hombros, relaja la mandíbula y respira hondo tres veces.", "#d0607a"));
        ALL = Collections.unmodifiableMap(m);
    }

    public static Type get(String key) {
        Type t = ALL.get(key);
        if (t == null) {
            throw new IllegalArgumentException("Aviso desconocido: " + key);
        }
        return t;
    }
}
