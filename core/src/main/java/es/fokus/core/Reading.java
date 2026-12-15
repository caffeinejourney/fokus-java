package es.fokus.core;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Lo que entrega una fuente (cámara, demostración o sensores) cada segundo.
 *
 * @param dist    distancia a la pantalla en cm, o null
 * @param light   luz 0-100, o null
 * @param post    postura 0-100, o null
 * @param present si hay alguien delante
 * @param fatigue lectura del cansancio, o null
 * @param flags   notas de calidad (se guardan con la medida)
 * @param head    orientación de la cabeza en grados (+ = hacia tu izquierda / hacia abajo /
 *                ladeada a tu izquierda) y respecto a la cámara, o null
 * @param mood    estado de ánimo aproximado, o null si no se ve la cara
 */
public record Reading(Double dist, Double light, Double post, boolean present, Fatigue.Reading fatigue,
                      Map<String, Object> flags, Face.HeadPose head, Mood.Reading mood) {
    public Reading {
        flags = flags == null ? new LinkedHashMap<>() : new LinkedHashMap<>(flags);
    }

    public Reading(Double dist, Double light, Double post, boolean present, Fatigue.Reading fatigue,
                   Map<String, Object> flags) {
        this(dist, light, post, present, fatigue, flags, null, null);
    }
}
