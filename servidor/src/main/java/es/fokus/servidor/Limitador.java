package es.fokus.servidor;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Tras varios intentos fallidos de entrar desde la misma IP, hay que esperar un minuto. */
@Component
public class Limitador {
    public static final int FALLOS_MAX = 5;
    public static final long BLOQUEO_MS = 60_000;

    private final Map<String, List<Long>> fallos = new HashMap<>();

    public synchronized boolean bloqueado(String ip) {
        long t = System.currentTimeMillis();
        List<Long> f = new ArrayList<>(fallos.getOrDefault(ip, List.of()));
        f.removeIf(x -> t - x >= BLOQUEO_MS);
        fallos.put(ip, f);
        return f.size() >= FALLOS_MAX;
    }

    public synchronized void fallo(String ip) {
        fallos.computeIfAbsent(ip, k -> new ArrayList<>()).add(System.currentTimeMillis());
    }

    public synchronized void limpiar(String ip) {
        fallos.remove(ip);
    }

    /** Olvida todos los fallos (para las pruebas). */
    public synchronized void reiniciar() {
        fallos.clear();
    }
}
