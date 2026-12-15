package es.fokus.servidor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * La web y su API: cuentas, sesión y un documento JSON por usuario con sus ajustes, calibración e historial
 * (lo mismo que la web guarda en localStorage cuando funciona sin servidor).
 */
@RestController
public class Api {
    static final String COOKIE = "fokus_sesion";
    static final int MAX_AUTH = 4 * 1024;
    static final int MAX_DATOS = 8 * 1024 * 1024;
    static final Pattern NOMBRE = Pattern.compile("^[a-z0-9._-]{3,32}$");
    static final int MIN_CLAVE = 8;
    static final MediaType JSON = MediaType.parseMediaType("application/json; charset=utf-8");
    static final MediaType TEXTO = MediaType.parseMediaType("text/plain; charset=utf-8");

    private final Almacen alm;
    private final Limitador lim;
    private final ObjectMapper mapper;
    private final byte[] web;

    public Api(Almacen alm, Limitador lim, ObjectMapper mapper) throws IOException {
        this.alm = alm;
        this.lim = lim;
        this.mapper = mapper;
        try (InputStream in = new ClassPathResource("web/index.html").getInputStream()) {
            this.web = in.readAllBytes();
        }
    }

    // ---------- utilidades ----------

    private ResponseEntity<String> json(int code, Object obj) {
        return json(code, obj, null);
    }

    private ResponseEntity<String> json(int code, Object obj, String cookie) {
        ResponseEntity.BodyBuilder b = ResponseEntity.status(code).contentType(JSON).header("Cache-Control", "no-store");
        if (cookie != null) {
            b.header("Set-Cookie", cookie);
        }
        return b.body(mapper.writeValueAsString(obj));
    }

    private ResponseEntity<String> error(int code, String msg) {
        return json(code, Map.of("error", msg));
    }

    private static String cookie(HttpServletRequest req, String token, boolean borrar) {
        StringBuilder s = new StringBuilder(COOKIE).append('=').append(borrar ? "" : token)
                .append("; Path=/; HttpOnly; SameSite=Strict; Max-Age=")
                .append(borrar ? 0 : Almacen.SESION_DIAS * 86400L);
        if (req.isSecure()) {
            s.append("; Secure");
        }
        return s.toString();
    }

    private static String token(HttpServletRequest req) {
        String h = req.getHeader("Cookie");
        if (h == null) {
            return null;
        }
        for (String trozo : h.split(";")) {
            String t = trozo.strip();
            int i = t.indexOf('=');
            if (i > 0 && t.substring(0, i).equals(COOKIE) && i + 1 < t.length()) {
                return t.substring(i + 1);
            }
        }
        return null;
    }

    /** Resultado de leer el cuerpo: el JSON (que puede ser null) o la respuesta de error. */
    private record Cuerpo(JsonNode valor, ResponseEntity<String> error) {
    }

    private Cuerpo cuerpo(HttpServletRequest req, int maximo) throws IOException {
        long n = req.getContentLengthLong();
        if (n > maximo) {
            return new Cuerpo(null, error(413, "Demasiados datos."));
        }
        String tipo = req.getContentType();
        if (tipo == null || !tipo.startsWith("application/json")) {
            return new Cuerpo(null, error(415, "Se espera JSON."));
        }
        byte[] b = req.getInputStream().readNBytes(maximo + 1);
        if (b.length > maximo) {
            return new Cuerpo(null, error(413, "Demasiados datos."));
        }
        if (b.length == 0) {
            return new Cuerpo(null, null);
        }
        try {
            return new Cuerpo(mapper.readTree(new String(b, StandardCharsets.UTF_8)), null);
        } catch (JacksonException e) {
            return new Cuerpo(null, error(400, "JSON no válido."));
        }
    }

    /** Protección extra contra peticiones de otras webs (además de SameSite=Strict). */
    private static boolean mismoOrigen(HttpServletRequest req) {
        String origen = req.getHeader("Origin");
        if (origen == null || origen.isEmpty()) {
            return true;
        }
        try {
            return String.valueOf(URI.create(origen).getRawAuthority()).equals(String.valueOf(req.getHeader("Host")));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String texto(JsonNode b, String campo) {
        if (b == null || !b.isObject() || !b.has(campo) || b.get(campo).isNull()) {
            return "";
        }
        JsonNode v = b.get(campo);
        return v.isString() ? v.asString() : v.toString();
    }

    // ---------- web ----------

    @GetMapping({"/", "/index.html"})
    public ResponseEntity<byte[]> web() {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/html; charset=utf-8"))
                .header("Cache-Control", "no-cache").body(web);
    }

    /** Todo lo demás no existe: nada más del programa queda a la vista. */
    @RequestMapping("/**")
    public ResponseEntity<?> resto(HttpServletRequest req) {
        if ("GET".equals(req.getMethod()) || "HEAD".equals(req.getMethod())) {
            return ResponseEntity.status(404).contentType(TEXTO).header("Cache-Control", "no-store")
                    .body("No encontrado");
        }
        return error(404, "No encontrado.");
    }

    // ---------- API ----------

    @GetMapping("/api/yo")
    public ResponseEntity<String> yo(HttpServletRequest req) {
        Almacen.Usuario u = alm.usuarioDe(token(req));
        return u != null ? json(200, Map.of("usuario", u.nombre())) : error(401, "Sin sesión.");
    }

    @GetMapping("/api/datos")
    public ResponseEntity<String> leer(HttpServletRequest req) {
        Almacen.Usuario u = alm.usuarioDe(token(req));
        if (u == null) {
            return error(401, "Sin sesión.");
        }
        String t = alm.leer(u.id());
        ObjectNode o = mapper.createObjectNode();
        o.set("datos", t == null ? null : mapper.readTree(t));
        return json(200, o);
    }

    @PutMapping("/api/datos")
    public ResponseEntity<String> guardar(HttpServletRequest req) throws IOException {
        if (!mismoOrigen(req)) {
            return error(403, "Origen no permitido.");
        }
        Almacen.Usuario u = alm.usuarioDe(token(req));
        if (u == null) {
            return error(401, "Sin sesión.");
        }
        Cuerpo c = cuerpo(req, MAX_DATOS);
        if (c.error() != null) {
            return c.error();
        }
        if (c.valor() == null || !c.valor().isObject()) {
            return error(400, "Se espera un objeto.");
        }
        alm.guardar(u.id(), mapper.writeValueAsString(c.valor()));
        return json(200, Map.of("ok", true));
    }

    @PostMapping({"/api/registro", "/api/entrar"})
    public ResponseEntity<String> entrar(HttpServletRequest req) throws IOException {
        if (!mismoOrigen(req)) {
            return error(403, "Origen no permitido.");
        }
        String ip = req.getRemoteAddr();
        if (lim.bloqueado(ip)) {
            return error(429, "Demasiados intentos. Espera un minuto.");
        }
        Cuerpo c = cuerpo(req, MAX_AUTH);
        if (c.error() != null) {
            return c.error();
        }
        String nombre = texto(c.valor(), "usuario").strip().toLowerCase(Locale.ROOT);
        String clave = texto(c.valor(), "clave");
        Long uid;
        if (req.getRequestURI().endsWith("/registro")) {
            if (!NOMBRE.matcher(nombre).matches()) {
                return error(400, "El usuario debe tener de 3 a 32 caracteres: letras sin tilde, números, punto,"
                        + " guion o guion bajo.");
            }
            if (clave.length() < MIN_CLAVE) {
                return error(400, "La contraseña debe tener al menos " + MIN_CLAVE + " caracteres.");
            }
            uid = alm.crearUsuario(nombre, clave);
            if (uid == null) {
                lim.fallo(ip);
                return error(409, "Ese usuario ya existe. Elige otro o entra con él.");
            }
        } else {
            uid = alm.comprobar(nombre, clave);
            if (uid == null) {
                lim.fallo(ip);
                return error(401, "Usuario o contraseña incorrectos.");
            }
        }
        lim.limpiar(ip);
        return json(200, Map.of("usuario", nombre), cookie(req, alm.abrirSesion(uid), false));
    }

    @PostMapping("/api/salir")
    public ResponseEntity<String> salir(HttpServletRequest req) {
        if (!mismoOrigen(req)) {
            return error(403, "Origen no permitido.");
        }
        String t = token(req);
        if (t != null) {
            alm.cerrarSesion(t);
        }
        return json(200, Map.of("ok", true), cookie(req, "", true));
    }

    @PostMapping("/api/borrar-cuenta")
    public ResponseEntity<String> borrarCuenta(HttpServletRequest req) throws IOException {
        if (!mismoOrigen(req)) {
            return error(403, "Origen no permitido.");
        }
        Almacen.Usuario u = alm.usuarioDe(token(req));
        if (u == null) {
            return error(401, "Sin sesión.");
        }
        Cuerpo c = cuerpo(req, MAX_AUTH);
        if (c.error() != null) {
            return c.error();
        }
        Long ok = alm.comprobar(u.nombre(), texto(c.valor(), "clave"));
        if (ok == null || ok != u.id()) {
            lim.fallo(req.getRemoteAddr());
            return error(401, "Contraseña incorrecta.");
        }
        alm.borrarUsuario(u.id());
        return json(200, Map.of("ok", true), cookie(req, "", true));
    }

    /** Cabeceras de seguridad en todas las respuestas. */
    @org.springframework.stereotype.Component
    static class Cabeceras extends org.springframework.web.filter.OncePerRequestFilter {
        @Override
        protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res,
                                        jakarta.servlet.FilterChain chain)
                throws jakarta.servlet.ServletException, IOException {
            res.setHeader("X-Content-Type-Options", "nosniff");
            res.setHeader("Referrer-Policy", "no-referrer");
            res.setHeader("X-Frame-Options", "SAMEORIGIN");
            chain.doFilter(req, res);
        }
    }
}
