package es.fokus.servidor;

import org.bouncycastle.crypto.generators.SCrypt;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

/**
 * Cuentas, sesiones y datos de cada usuario en SQLite.
 *
 * <p>Mismas tablas y mismo cifrado de contraseñas (scrypt N=2^14, r=8, p=1, 32 bytes, sal de 16) que el
 * servidor en Python: los dos pueden usar la misma base de datos.
 */
@Component
public class Almacen {
    public static final int SESION_DIAS = 30;
    private static final int N = 1 << 14;
    private static final int R = 8;
    private static final int P = 1;
    private static final int DK = 32;

    /** Un usuario con sesión: su id y su nombre. */
    public record Usuario(long id, String nombre) {
    }

    private final JdbcTemplate db;
    private final SecureRandom rnd = new SecureRandom();
    private final Object lock = new Object();

    public Almacen(JdbcTemplate db) {
        this.db = db;
        db.execute("PRAGMA foreign_keys=ON");
        db.execute("""
                CREATE TABLE IF NOT EXISTS usuarios(
                    id INTEGER PRIMARY KEY, nombre TEXT UNIQUE NOT NULL, sal BLOB NOT NULL, hash BLOB NOT NULL,
                    creado INTEGER NOT NULL)""");
        db.execute("""
                CREATE TABLE IF NOT EXISTS sesiones(
                    token TEXT PRIMARY KEY, usuario INTEGER NOT NULL REFERENCES usuarios(id) ON DELETE CASCADE,
                    expira INTEGER NOT NULL)""");
        db.execute("""
                CREATE TABLE IF NOT EXISTS datos(
                    usuario INTEGER PRIMARY KEY REFERENCES usuarios(id) ON DELETE CASCADE, json TEXT NOT NULL,
                    actualizado INTEGER NOT NULL)""");
    }

    private static long ahora() {
        return System.currentTimeMillis() / 1000;
    }

    static byte[] hashClave(String clave, byte[] sal) {
        return SCrypt.generate(clave.getBytes(StandardCharsets.UTF_8), sal, N, R, P, DK);
    }

    static String hashToken(String token) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Crea la cuenta y devuelve su id, o null si el nombre ya existe. */
    public Long crearUsuario(String nombre, String clave) {
        byte[] sal = new byte[16];
        rnd.nextBytes(sal);
        byte[] h = hashClave(clave, sal);
        synchronized (lock) {
            try {
                GeneratedKeyHolder k = new GeneratedKeyHolder();
                db.update(c -> {
                    PreparedStatement ps = c.prepareStatement(
                            "INSERT INTO usuarios(nombre, sal, hash, creado) VALUES(?,?,?,?)",
                            Statement.RETURN_GENERATED_KEYS);
                    ps.setString(1, nombre);
                    ps.setBytes(2, sal);
                    ps.setBytes(3, h);
                    ps.setLong(4, ahora());
                    return ps;
                }, k);
                return k.getKey().longValue();
            } catch (DataAccessException e) {
                // SQLite avisa del nombre repetido con el código 19 (restricción): Spring no lo traduce
                if (e.getMostSpecificCause() instanceof SQLException q && q.getErrorCode() == 19) {
                    return null;
                }
                throw e;
            }
        }
    }

    private record Fila(long id, byte[] sal, byte[] hash) {
    }

    /** Comprueba usuario y contraseña. Devuelve el id o null. */
    public Long comprobar(String nombre, String clave) {
        List<Fila> f = db.query("SELECT id, sal, hash FROM usuarios WHERE nombre=?",
                (rs, i) -> new Fila(rs.getLong(1), rs.getBytes(2), rs.getBytes(3)), nombre);
        if (f.isEmpty()) {
            hashClave(clave, "0000000000000000".getBytes(StandardCharsets.US_ASCII)); // mismo coste: no delata
            return null;
        }
        Fila u = f.get(0);
        return MessageDigest.isEqual(hashClave(clave, u.sal()), u.hash()) ? u.id() : null;
    }

    /** Abre una sesión y devuelve su token; en la base de datos solo queda su hash. */
    public String abrirSesion(long usuario) {
        byte[] b = new byte[32];
        rnd.nextBytes(b);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        long t = ahora();
        synchronized (lock) {
            db.update("DELETE FROM sesiones WHERE expira<?", t);
            db.update("INSERT INTO sesiones VALUES(?,?,?)", hashToken(token), usuario, t + SESION_DIAS * 86400L);
        }
        return token;
    }

    public Usuario usuarioDe(String token) {
        if (token == null || token.isEmpty()) {
            return null;
        }
        List<Usuario> u = db.query("SELECT u.id, u.nombre FROM sesiones s JOIN usuarios u ON u.id=s.usuario"
                        + " WHERE s.token=? AND s.expira>=?", (rs, i) -> new Usuario(rs.getLong(1), rs.getString(2)),
                hashToken(token), ahora());
        return u.isEmpty() ? null : u.get(0);
    }

    public void cerrarSesion(String token) {
        synchronized (lock) {
            db.update("DELETE FROM sesiones WHERE token=?", hashToken(token));
        }
    }

    public String leer(long usuario) {
        List<String> l = db.queryForList("SELECT json FROM datos WHERE usuario=?", String.class, usuario);
        return l.isEmpty() ? null : l.get(0);
    }

    public void guardar(long usuario, String json) {
        synchronized (lock) {
            db.update("INSERT INTO datos VALUES(?,?,?) ON CONFLICT(usuario) DO UPDATE SET json=excluded.json,"
                    + " actualizado=excluded.actualizado", usuario, json, ahora());
        }
    }

    public void borrarUsuario(long usuario) {
        synchronized (lock) {
            // por si la conexión no tiene activas las claves foráneas, se borra todo a mano
            db.update("DELETE FROM sesiones WHERE usuario=?", usuario);
            db.update("DELETE FROM datos WHERE usuario=?", usuario);
            db.update("DELETE FROM usuarios WHERE id=?", usuario);
        }
    }
}
