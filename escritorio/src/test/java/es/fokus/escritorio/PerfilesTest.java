package es.fokus.escritorio;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerfilesTest {
    @TempDir
    Path dir;

    private long ahora = 1_000;

    private Perfiles nuevos() throws Exception {
        return new Perfiles(dir, () -> ahora);
    }

    @Test
    void creaEntraYNoGuardaLaContrasena() throws Exception {
        Perfiles ps = nuevos();
        Perfiles.Perfil p = ps.crear("  Juan  ", "secreto1");
        assertEquals("Juan", p.nombre);
        assertInstanceOf(Perfiles.Dentro.class, ps.entrar(p, "secreto1"));
        String json = Files.readString(dir.resolve("perfiles.json"));
        assertFalse(json.contains("secreto1"));
        // se vuelve a leer igual desde disco
        Perfiles otra = nuevos();
        assertEquals(1, otra.lista().size());
        assertTrue(otra.claveCorrecta(otra.lista().get(0), "secreto1"));
        assertFalse(otra.claveCorrecta(otra.lista().get(0), "Secreto1"));
    }

    @Test
    void cadaPerfilTieneSuPropiaBaseDeDatos() throws Exception {
        Perfiles ps = nuevos();
        Perfiles.Perfil a = ps.crear("Ana", "clave-a");
        Perfiles.Perfil b = ps.crear("Bea", "clave-b");
        assertNotEquals(ps.rutaDatos(a), ps.rutaDatos(b));
        assertTrue(Files.isDirectory(ps.rutaDatos(a).getParent()));
        assertFalse(ps.claveCorrecta(a, "clave-b"));
    }

    @Test
    void elPrimerPerfilHeredaElHistorialPrevio() throws Exception {
        Files.writeString(dir.resolve("fokus.db"), "historial");
        Perfiles ps = nuevos();
        assertTrue(ps.heredaHistorial());
        Perfiles.Perfil primero = ps.crear("Juan", "clave1");
        assertEquals(dir.resolve("fokus.db"), ps.rutaDatos(primero));
        assertFalse(ps.heredaHistorial());
        Perfiles.Perfil segundo = ps.crear("Ana", "clave2");
        assertNotEquals(dir.resolve("fokus.db"), ps.rutaDatos(segundo));
    }

    @Test
    void validaNombreYContrasena() throws Exception {
        Perfiles ps = nuevos();
        ps.crear("Juan", "clave1");
        assertNotNull(ps.problemaAlCrear("", "clave1", "clave1"));
        assertNotNull(ps.problemaAlCrear("juan", "clave1", "clave1"), "nombre repetido sin distinguir mayúsculas");
        assertNotNull(ps.problemaAlCrear("Ana", "abc", "abc"), "contraseña corta");
        assertNotNull(ps.problemaAlCrear("Ana", "clave1", "clave2"), "no coinciden");
        assertNotNull(ps.problemaAlCrear("x".repeat(31), "clave1", "clave1"));
        assertNull(ps.problemaAlCrear("Ana", "clave1", "clave1"));
    }

    @Test
    void bloqueaUnMinutoTrasCincoFallos() throws Exception {
        Perfiles ps = nuevos();
        Perfiles.Perfil p = ps.crear("Juan", "clave1");
        for (int i = 1; i < Perfiles.MAX_FALLOS; i++) {
            Perfiles.ClaveMal m = assertInstanceOf(Perfiles.ClaveMal.class, ps.entrar(p, "mal"));
            assertEquals(Perfiles.MAX_FALLOS - i, m.intentosRestantes());
        }
        assertInstanceOf(Perfiles.Bloqueado.class, ps.entrar(p, "mal"));
        // bloqueado incluso con la contraseña buena
        assertInstanceOf(Perfiles.Bloqueado.class, ps.entrar(p, "clave1"));
        ahora += Perfiles.BLOQUEO_S;
        assertInstanceOf(Perfiles.Dentro.class, ps.entrar(p, "clave1"));
    }

    @Test
    void borrarQuitaElPerfilYSuHistorial() throws Exception {
        Perfiles ps = nuevos();
        Perfiles.Perfil a = ps.crear("Ana", "clave-a");
        Perfiles.Perfil b = ps.crear("Bea", "clave-b");
        Path dbA = ps.rutaDatos(a);
        Files.writeString(dbA, "datos");
        ps.borrar(a);
        assertFalse(Files.exists(dbA));
        assertFalse(Files.exists(dbA.getParent()));
        assertEquals(1, nuevos().lista().size());
        assertEquals(b.id, nuevos().lista().get(0).id);
    }
}
