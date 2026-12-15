package es.fokus.servidor;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Las mismas pruebas que el servidor en Python, contra el servidor arrancado en un puerto libre. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ServidorTest {
    static final Path DIR;
    static final Path DB;

    static {
        try {
            DIR = Files.createTempDirectory("fokus-servidor");
            DB = DIR.resolve("fokus.db");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void datos(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> "jdbc:sqlite:" + DB + "?foreign_keys=true&busy_timeout=10000");
    }

    @LocalServerPort
    int puerto;

    @Autowired
    Limitador limitador;

    @BeforeEach
    void sinBloqueos() {
        limitador.reiniciar(); // el bloqueo es por IP y todas las pruebas vienen de 127.0.0.1
    }

    record Resp(int status, String body) {
    }

    class Cliente {
        String cookie;
        final HttpClient http = HttpClient.newHttpClient();

        Resp pedir(String metodo, String ruta) throws Exception {
            return pedir(metodo, ruta, null, "application/json", null);
        }

        Resp pedir(String metodo, String ruta, String json) throws Exception {
            return pedir(metodo, ruta, json, "application/json", null);
        }

        Resp pedir(String metodo, String ruta, String json, String tipo, String origen) throws Exception {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + puerto + ruta))
                    .method(metodo, json == null ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofString(json));
            if (json != null) {
                b.header("Content-Type", tipo);
            }
            if (cookie != null) {
                b.header("Cookie", cookie);
            }
            if (origen != null) {
                b.header("Origin", origen);
            }
            HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            r.headers().firstValue("Set-Cookie").ifPresent(sc -> {
                String par = sc.split(";")[0];
                cookie = par.endsWith("=") ? null : par;
            });
            return new Resp(r.statusCode(), r.body());
        }
    }

    Cliente cli() {
        return new Cliente();
    }

    @Test
    void sirveSoloLaWeb() throws Exception {
        Cliente c = cli();
        Resp r = c.pedir("GET", "/");
        assertEquals(200, r.status());
        assertTrue(r.body().contains("<html"));
        for (String ruta : List.of("/.git/config", "/README.md", "/servidor/servidor.py", "/desktop/pyproject.toml",
                "/web/index.html", "/application.properties")) {
            assertEquals(404, c.pedir("GET", ruta).status(), ruta);
        }
        // Tomcat rechaza las rutas que salen de la raíz antes de llegar a la aplicación
        assertTrue(List.of(400, 404).contains(c.pedir("GET", "/../index.html").status()));
    }

    @Test
    void registroEntrarYDatosSeparados() throws Exception {
        Cliente ana = cli();
        Cliente luis = cli();
        assertEquals(200, ana.pedir("POST", "/api/registro", "{\"usuario\":\"Ana\",\"clave\":\"clave-segura\"}").status());
        assertEquals(new Resp(200, "{\"usuario\":\"ana\"}"), ana.pedir("GET", "/api/yo"));
        assertEquals(new Resp(200, "{\"datos\":null}"), ana.pedir("GET", "/api/datos"));
        assertEquals(200, ana.pedir("PUT", "/api/datos", "{\"history\":[1,2]}").status());
        assertEquals(200, luis.pedir("POST", "/api/registro", "{\"usuario\":\"luis\",\"clave\":\"otra-clave\"}").status());
        assertEquals(new Resp(200, "{\"datos\":null}"), luis.pedir("GET", "/api/datos"));
        assertEquals(new Resp(200, "{\"datos\":{\"history\":[1,2]}}"), ana.pedir("GET", "/api/datos"));
        // entrar desde otro dispositivo
        Cliente otro = cli();
        assertEquals(200, otro.pedir("POST", "/api/entrar", "{\"usuario\":\"ana\",\"clave\":\"clave-segura\"}").status());
        assertEquals(new Resp(200, "{\"datos\":{\"history\":[1,2]}}"), otro.pedir("GET", "/api/datos"));
        // salir invalida la sesión
        assertEquals(200, otro.pedir("POST", "/api/salir").status());
        assertEquals(401, otro.pedir("GET", "/api/datos").status());
    }

    @Test
    void sinSesionNoHayDatos() throws Exception {
        Cliente c = cli();
        assertEquals(401, c.pedir("GET", "/api/yo").status());
        assertEquals(401, c.pedir("GET", "/api/datos").status());
        assertEquals(401, c.pedir("PUT", "/api/datos", "{\"x\":1}").status());
        c.cookie = "fokus_sesion=inventada";
        assertEquals(401, c.pedir("GET", "/api/datos").status());
    }

    @Test
    void validaciones() throws Exception {
        Cliente c = cli();
        assertEquals(400, c.pedir("POST", "/api/registro", "{\"usuario\":\"x\",\"clave\":\"clave-segura\"}").status());
        assertEquals(400, c.pedir("POST", "/api/registro", "{\"usuario\":\"pepe\",\"clave\":\"corta\"}").status());
        assertEquals(415, c.pedir("POST", "/api/registro", "{\"usuario\":\"pepe\",\"clave\":\"clave-segura\"}",
                "text/plain", null).status());
        assertEquals(400, c.pedir("POST", "/api/registro", "{no es json").status());
        assertEquals(200, c.pedir("POST", "/api/registro", "{\"usuario\":\"pepe\",\"clave\":\"clave-segura\"}").status());
        assertEquals(409, cli().pedir("POST", "/api/registro", "{\"usuario\":\"pepe\",\"clave\":\"clave-segura\"}").status());
        assertEquals(400, c.pedir("PUT", "/api/datos", "[1,2]").status());
    }

    @Test
    void contrasenaIncorrectaYBloqueo() throws Exception {
        cli().pedir("POST", "/api/registro", "{\"usuario\":\"marta\",\"clave\":\"clave-segura\"}");
        Cliente c = cli();
        List<Integer> estados = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            estados.add(c.pedir("POST", "/api/entrar", "{\"usuario\":\"marta\",\"clave\":\"mala-clave\"}").status());
        }
        assertEquals(Collections.nCopies(5, 401), estados.subList(0, 5));
        assertEquals(429, estados.get(5));
        // aunque luego acierte, tiene que esperar al desbloqueo
        assertEquals(429, c.pedir("POST", "/api/entrar", "{\"usuario\":\"marta\",\"clave\":\"clave-segura\"}").status());
    }

    @Test
    void otroOrigenRechazado() throws Exception {
        assertEquals(403, cli().pedir("POST", "/api/entrar", "{\"usuario\":\"a\",\"clave\":\"b\"}", "application/json",
                "https://malo.example").status());
    }

    @Test
    void contrasenasNoEnClaroYTokensConHash() throws Exception {
        Cliente c = cli();
        c.pedir("POST", "/api/registro", "{\"usuario\":\"eva\",\"clave\":\"mi-clave-secreta\"}");
        String token = c.cookie.split("=", 2)[1];
        byte[] crudo = Files.readAllBytes(DB);
        assertFalse(new String(crudo, StandardCharsets.ISO_8859_1).contains("mi-clave-secreta"));
        try (Connection con = DriverManager.getConnection("jdbc:sqlite:" + DB);
             PreparedStatement ps = con.prepareStatement("SELECT COUNT(*) FROM sesiones WHERE token=?")) {
            ps.setString(1, token);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                assertEquals(0, rs.getInt(1));
            }
        }
    }

    @Test
    void borrarCuenta() throws Exception {
        Cliente c = cli();
        c.pedir("POST", "/api/registro", "{\"usuario\":\"temporal\",\"clave\":\"clave-segura\"}");
        c.pedir("PUT", "/api/datos", "{\"a\":1}");
        assertEquals(401, c.pedir("POST", "/api/borrar-cuenta", "{\"clave\":\"mala\"}").status());
        assertEquals(200, c.pedir("POST", "/api/borrar-cuenta", "{\"clave\":\"clave-segura\"}").status());
        assertEquals(401, cli().pedir("POST", "/api/entrar", "{\"usuario\":\"temporal\",\"clave\":\"clave-segura\"}").status());
    }

    @Test
    void compatibleConLasCuentasDelServidorEnPython() {
        // scrypt N=2^14 r=8 p=1 de «clave-segura» con sal de 16 ceros, calculado con hashlib.scrypt de Python
        byte[] h = Almacen.hashClave("clave-segura", new byte[16]);
        assertEquals(32, h.length);
        assertEquals(PY_SCRYPT, java.util.HexFormat.of().formatHex(h));
    }

    static final String PY_SCRYPT = "1ec2aad57bdd20d1728d1ddffe01df4ed66e76f534f846b4360aa21a47dd12c0";
}
