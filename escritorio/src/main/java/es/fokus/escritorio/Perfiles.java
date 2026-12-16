package es.fokus.escritorio;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Perfiles locales con contraseña: cada persona que usa Fokus en el mismo equipo tiene su propio
 * historial, ajustes y calibración, cada uno en su propia base de datos.
 *
 * <p>La lista de perfiles se guarda en {@code perfiles.json} dentro de la carpeta de datos. Las
 * contraseñas no se guardan: solo una sal aleatoria y el resultado de PBKDF2-HMAC-SHA256. El primer
 * perfil que se crea se queda con el historial que ya hubiera en el equipo ({@code fokus.db}, que
 * también usa la versión en Python); los demás tienen el suyo en {@code perfiles/<id>/fokus.db}.
 *
 * <p>La contraseña impide entrar al perfil de otro desde la aplicación; los archivos no van
 * cifrados, así que quien tenga acceso a la cuenta del ordenador podría leerlos.
 */
final class Perfiles {
    static final int ITERACIONES = 210_000;
    static final int MIN_CLAVE = 4;
    static final int MAX_NOMBRE = 30;
    static final int MAX_FALLOS = 5;
    static final long BLOQUEO_S = 60;
    static final String HISTORIAL_PREVIO = "fokus.db";

    /** Un perfil tal como se guarda en {@code perfiles.json}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static final class Perfil {
        public String id;
        public String nombre;
        public String sal;
        public String hash;
        public int iteraciones;
        /** Ruta de su base de datos, relativa a la carpeta de datos. */
        public String db;
        public long creado;

        @Override
        public String toString() {
            return nombre;
        }
    }

    /** Resultado de intentar entrar. */
    sealed interface Entrada permits Dentro, ClaveMal, Bloqueado {
    }

    record Dentro(Perfil perfil) implements Entrada {
    }

    record ClaveMal(int intentosRestantes) implements Entrada {
    }

    record Bloqueado(long segundos) implements Entrada {
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final SecureRandom AZAR = new SecureRandom();

    private final Path dir;
    private final Path archivo;
    private final LongSupplier reloj;
    private final List<Perfil> lista = new ArrayList<>();
    private final Map<String, int[]> fallos = new HashMap<>();
    private final Map<String, Long> bloqueadoHasta = new HashMap<>();

    Perfiles(Path dir) throws IOException {
        this(dir, () -> System.currentTimeMillis() / 1000);
    }

    Perfiles(Path dir, LongSupplier reloj) throws IOException {
        this.dir = dir;
        this.archivo = dir.resolve("perfiles.json");
        this.reloj = reloj;
        if (Files.exists(archivo)) {
            lista.addAll(JSON.readValue(archivo.toFile(), new TypeReference<List<Perfil>>() {
            }));
        }
    }

    List<Perfil> lista() {
        return List.copyOf(lista);
    }

    /** ¿El próximo perfil que se cree se quedará con el historial que ya hay en el equipo? */
    boolean heredaHistorial() {
        return lista.stream().noneMatch(p -> HISTORIAL_PREVIO.equals(p.db)) && Files.exists(dir.resolve(HISTORIAL_PREVIO));
    }

    Path rutaDatos(Perfil p) {
        return dir.resolve(p.db);
    }

    /** Comprueba nombre y contraseñas; devuelve el problema en palabras o {@code null} si todo está bien. */
    String problemaAlCrear(String nombre, String clave, String repetida) {
        String n = limpiar(nombre);
        if (n.isEmpty()) {
            return "Escribe un nombre para el perfil.";
        }
        if (n.length() > MAX_NOMBRE) {
            return "El nombre puede tener como mucho " + MAX_NOMBRE + " letras.";
        }
        if (buscar(n) != null) {
            return "Ya hay un perfil que se llama «" + n + "».";
        }
        if (clave == null || clave.length() < MIN_CLAVE) {
            return "La contraseña debe tener al menos " + MIN_CLAVE + " caracteres.";
        }
        if (!clave.equals(repetida)) {
            return "Las dos contraseñas no coinciden.";
        }
        return null;
    }

    Perfil crear(String nombre, String clave) throws IOException {
        String problema = problemaAlCrear(nombre, clave, clave);
        if (problema != null) {
            throw new IllegalArgumentException(problema);
        }
        Perfil p = new Perfil();
        p.id = UUID.randomUUID().toString();
        p.nombre = limpiar(nombre);
        byte[] sal = new byte[16];
        AZAR.nextBytes(sal);
        p.sal = Base64.getEncoder().encodeToString(sal);
        p.iteraciones = ITERACIONES;
        p.hash = Base64.getEncoder().encodeToString(derivar(clave, sal, p.iteraciones));
        if (heredaHistorial()) {
            p.db = HISTORIAL_PREVIO;
        } else {
            p.db = "perfiles/" + p.id + "/fokus.db";
            Files.createDirectories(dir.resolve(p.db).getParent());
        }
        p.creado = reloj.getAsLong();
        lista.add(p);
        guardar();
        return p;
    }

    Entrada entrar(Perfil p, String clave) {
        long ahora = reloj.getAsLong();
        Long hasta = bloqueadoHasta.get(p.id);
        if (hasta != null) {
            if (ahora < hasta) {
                return new Bloqueado(hasta - ahora);
            }
            bloqueadoHasta.remove(p.id);
        }
        if (claveCorrecta(p, clave)) {
            fallos.remove(p.id);
            return new Dentro(p);
        }
        int[] n = fallos.computeIfAbsent(p.id, k -> new int[1]);
        n[0]++;
        if (n[0] >= MAX_FALLOS) {
            fallos.remove(p.id);
            bloqueadoHasta.put(p.id, ahora + BLOQUEO_S);
            return new Bloqueado(BLOQUEO_S);
        }
        return new ClaveMal(MAX_FALLOS - n[0]);
    }

    boolean claveCorrecta(Perfil p, String clave) {
        if (clave == null) {
            return false;
        }
        byte[] esperado = Base64.getDecoder().decode(p.hash);
        byte[] dado = derivar(clave, Base64.getDecoder().decode(p.sal), p.iteraciones);
        return MessageDigest.isEqual(esperado, dado);
    }

    /** Borra el perfil y todo su historial (la base de datos y sus archivos auxiliares). */
    void borrar(Perfil p) throws IOException {
        Path db = rutaDatos(p);
        for (String extra : new String[]{"", "-wal", "-shm", "-journal"}) {
            Files.deleteIfExists(Path.of(db + extra));
        }
        if (!HISTORIAL_PREVIO.equals(p.db)) {
            Files.deleteIfExists(db.getParent());
        }
        lista.removeIf(x -> x.id.equals(p.id));
        fallos.remove(p.id);
        bloqueadoHasta.remove(p.id);
        guardar();
    }

    private Perfil buscar(String nombre) {
        String clave = comparable(nombre);
        return lista.stream().filter(p -> comparable(p.nombre).equals(clave)).findFirst().orElse(null);
    }

    private void guardar() throws IOException {
        Files.createDirectories(dir);
        Path tmp = dir.resolve("perfiles.json.tmp");
        JSON.writerWithDefaultPrettyPrinter().writeValue(tmp.toFile(), lista);
        try {
            Files.setPosixFilePermissions(tmp, PosixFilePermissions.fromString("rw-------"));
        } catch (UnsupportedOperationException e) {
            // Windows: sin permisos POSIX
        }
        Files.move(tmp, archivo, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    static String limpiar(String nombre) {
        return nombre == null ? "" : Normalizer.normalize(nombre.strip().replaceAll("\\s+", " "), Normalizer.Form.NFC);
    }

    private static String comparable(String nombre) {
        return limpiar(nombre).toLowerCase(Locale.ROOT);
    }

    static byte[] derivar(String clave, byte[] sal, int iteraciones) {
        PBEKeySpec spec = new PBEKeySpec(clave.toCharArray(), sal, iteraciones, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        } finally {
            spec.clearPassword();
        }
    }
}
