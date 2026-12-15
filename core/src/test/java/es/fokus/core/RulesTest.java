package es.fokus.core;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class RulesTest {
    @Test
    void avisaTrasPersistirYRespetaElEnfriamiento() {
        Rules r = new Rules();
        List<Integer> fired = IntStream.range(0, 200).filter(t -> r.check("x", 1, true, false, t, 10, 60))
                .boxed().toList();
        assertEquals(List.of(10, 70, 130, 190), fired);
    }

    @Test
    void laHisteresisSigueContandoEntreUmbrales() {
        Rules r = new Rules();
        r.check("x", 1, true, false, 0, 10, 60);   // empieza mal
        r.check("x", 1, false, false, 5, 10, 60);  // zona intermedia: no resetea
        assertTrue(r.check("x", 1, true, false, 10, 10, 60));
    }

    @Test
    void seReiniciaAlEstarClaramenteBienOSinValor() {
        Rules r = new Rules();
        r.check("x", 1, true, false, 0, 10, 60);
        r.check("x", 1, false, true, 5, 10, 60);
        assertFalse(r.check("x", 1, true, false, 10, 10, 60));
        r.check("y", 1, true, false, 0, 10, 60);
        r.check("y", null, false, false, 5, 10, 60);
        assertFalse(r.check("y", 1, true, false, 10, 10, 60));
    }

    @Test
    void watchingMuestraElProgresoHastaElAviso() {
        Rules r = new Rules();
        r.check("x", 1, true, false, 0, 10, 60);
        assertEquals(4.0, r.watching("x", 4));
        r.check("x", 1, true, false, 10, 10, 60);
        assertNull(r.watching("x", 11));
    }

    @Test
    void pomodoroAlterna() {
        Rules.Pomodoro p = new Rules.Pomodoro(1, 1);
        List<String> events = new ArrayList<>();
        for (int i = 0; i < 120; i++) {
            String e = p.tick();
            if (e != null) {
                events.add(e);
            }
        }
        assertEquals(List.of("break", "work"), events);
    }

    @Test
    void silenciarYNoMolestarNuncaCallanElSueno() {
        Rules r = new Rules();
        r.mute("dist", 100);
        for (int t = 0; t < 50; t++) {
            assertFalse(r.check("dist", 1, true, false, t, 0, 0));
        }
        assertTrue(r.check("dist", 1, true, false, 150, 0, 0));
        r.dndUntil = 300;
        assertFalse(r.check("post", 1, true, false, 200, 0, 0));
        assertTrue(r.check("sleep", 1, true, false, 200, 0, 0));
    }
}
