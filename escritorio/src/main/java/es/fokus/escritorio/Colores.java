package es.fokus.escritorio;

import javafx.scene.paint.Color;

import java.util.Map;

/** Paleta de Fokus (la misma de la web y de la versión Python). */
final class Colores {
    private Colores() {
    }

    static final String INK = "#10263b";
    static final String MUTE = "#566b7c";
    static final String LINE = "#dde6ed";
    static final String TEAL = "#0c8f86";
    static final String TEALBG = "#e2f5f2";
    static final String AMBER = "#b86e0b";
    static final String AMBG = "#fff3e1";
    static final String RED = "#c43d3d";
    static final String REDBG = "#fdeaea";
    static final String VIOLET = "#6a4cc0";
    static final String VIBG = "#efeafc";
    static final String NAVY = "#2a4a68";
    static final String SOFT = "#eef3f7";
    static final String BG = "#f3f6f9";
    static final String SIDE = "#0f2c45";

    /** Color principal y de fondo de cada tono de estado. */
    static final Map<String, String[]> TONES = Map.of(
            "ok", new String[]{TEAL, TEALBG}, "warn", new String[]{AMBER, AMBG}, "bad", new String[]{RED, REDBG},
            "info", new String[]{VIOLET, VIBG}, "idle", new String[]{NAVY, SOFT}, "off", new String[]{MUTE, SOFT});

    static Color c(String hex) {
        return Color.web(hex);
    }
}
