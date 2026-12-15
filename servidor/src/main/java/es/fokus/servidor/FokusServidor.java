package es.fokus.servidor;

import org.apache.catalina.connector.Connector;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;

import java.io.IOException;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Servidor de Fokus para la red local: sirve la web y guarda los datos de cada usuario.
 *
 * <pre>
 *   java -jar fokus-servidor.jar                  # HTTPS en la red (8443) y HTTP en este equipo (8765)
 *   java -jar fokus-servidor.jar --datos ~/fokus  # carpeta para la base de datos y el certificado
 * </pre>
 *
 * <p>HTTPS con un certificado propio: los navegadores solo dejan usar la cámara en localhost o por HTTPS.
 * Usa la misma carpeta de datos que el servidor en Python (~/.local/share/fokus-web), con las mismas cuentas.
 */
@SpringBootApplication
public class FokusServidor {
    /** Abre además HTTP solo para este equipo cuando el puerto principal es el HTTPS de la red. */
    @Bean
    WebServerFactoryCustomizer<TomcatServletWebServerFactory> puertoLocal(
            @Value("${fokus.puerto-local-extra:0}") int puerto) {
        return f -> {
            if (puerto > 0) {
                Connector c = new Connector();
                c.setPort(puerto);
                c.setProperty("address", "127.0.0.1");
                f.addAdditionalConnectors(c);
            }
        };
    }

    static String ipLocal() {
        try (DatagramSocket s = new DatagramSocket()) {
            s.connect(InetAddress.getByName("10.255.255.255"), 1);
            String ip = s.getLocalAddress().getHostAddress();
            return "0.0.0.0".equals(ip) ? null : ip;
        } catch (IOException e) {
            return null;
        }
    }

    static String nombreEquipo() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (IOException e) {
            return "localhost";
        }
    }

    /** Certificado propio (openssl), el mismo que crea el servidor en Python si ya existe. */
    static Path[] certificado(Path carpeta) throws IOException, InterruptedException {
        Path cert = carpeta.resolve("cert.pem");
        Path clave = carpeta.resolve("key.pem");
        if (!(Files.exists(cert) && Files.exists(clave))) {
            List<String> san = new ArrayList<>(List.of("DNS:localhost", "DNS:" + nombreEquipo()));
            String ip = ipLocal();
            if (ip != null) {
                san.add("IP:" + ip);
            }
            Process p = new ProcessBuilder("openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "825",
                    "-keyout", clave.toString(), "-out", cert.toString(), "-subj", "/CN=Fokus local",
                    "-addext", "subjectAltName=" + String.join(",", san))
                    .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            if (p.waitFor() != 0) {
                throw new IOException("openssl no pudo crear el certificado");
            }
            Files.setPosixFilePermissions(clave, PosixFilePermissions.fromString("rw-------"));
        }
        return new Path[]{cert, clave};
    }

    public static void main(String[] args) throws Exception {
        Path datos = Path.of(System.getProperty("user.home"), ".local", "share", "fokus-web");
        int red = 8443;
        int local = 8765;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--datos" -> datos = Path.of(args[++i].replaceFirst("^~", System.getProperty("user.home")));
                case "--puerto-red" -> red = Integer.parseInt(args[++i]);
                case "--puerto-local" -> local = Integer.parseInt(args[++i]);
                case "-h", "--help" -> {
                    System.out.println("""
                            Servidor de Fokus para la red local
                              --datos CARPETA     base de datos y certificado (por defecto ~/.local/share/fokus-web)
                              --puerto-red N      puerto HTTPS para la red local (0 = no abrir; por defecto 8443)
                              --puerto-local N    puerto HTTP solo para este equipo (0 = no abrir; por defecto 8765)""");
                    return;
                }
                default -> {
                    System.err.println("Opción desconocida: " + args[i]);
                    System.exit(2);
                }
            }
        }
        if (red == 0 && local == 0) {
            System.err.println("Hay que abrir al menos un puerto.");
            System.exit(2);
        }
        Files.createDirectories(datos);
        Map<String, Object> p = new HashMap<>();
        p.put("spring.datasource.url", "jdbc:sqlite:" + datos.resolve("fokus.db") + "?foreign_keys=true&busy_timeout=10000");
        if (red > 0) {
            Path[] c = certificado(datos);
            p.put("server.port", red);
            p.put("server.address", "0.0.0.0");
            p.put("spring.ssl.bundle.pem.fokus.keystore.certificate", "file:" + c[0]);
            p.put("spring.ssl.bundle.pem.fokus.keystore.private-key", "file:" + c[1]);
            p.put("server.ssl.bundle", "fokus");
            p.put("fokus.puerto-local-extra", local);
        } else {
            p.put("server.port", local);
            p.put("server.address", "127.0.0.1");
        }
        SpringApplication app = new SpringApplication(FokusServidor.class);
        app.setDefaultProperties(p);
        app.run(); // las opciones ya se han leído arriba
        if (local > 0) {
            System.out.println("En este equipo: http://localhost:" + local);
        }
        if (red > 0) {
            String ip = ipLocal();
            System.out.println("En la red: https://" + (ip != null ? ip : nombreEquipo()) + ":" + red);
        }
    }
}
