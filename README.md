# Fokus (Java)

Fokus vigila hábitos de trabajo frente a la pantalla: distancia, luz, postura, giro de la cabeza,
cansancio y ánimo. También marca las pausas. Todo se analiza en el propio equipo y no se graba ni se
envía ninguna imagen.

Es la versión en Java de `fokus-prototipo`, que estaba hecho en Python. Usa las mismas reglas, los
mismos textos y el mismo formato de datos.

## Módulos

| Módulo | Qué hace |
|---|---|
| `core` | Medidas, cansancio, ánimo, reglas de avisos, pomodoro, sesión y almacenamiento en SQLite. No depende de la interfaz. |
| `vision` | Detector de caras, 478 puntos de la cara, gestos (*blendshapes*) y pose de la cabeza. Usa los modelos de MediaPipe convertidos a ONNX y los ejecuta con ONNX Runtime. La cámara se lee con OpenCV. |
| `escritorio` | Aplicación de escritorio con JavaFX, con perfiles por usuario. Tiene tres páginas: «Ahora», «Mi semana» y «Ajustes». Incluye un asistente de configuración y calibración. |
| `servidor` | Servidor web con Spring Boot y cuentas de usuario, para usar Fokus desde el navegador en la red local. |

## Requisitos

- JDK 25 o superior.
- Maven 3.9 o superior.

Las librerías nativas de ONNX Runtime, OpenCV y JavaFX vienen dentro de las dependencias de Maven.

## Compilar y probar

```sh
mvn install
```

Este comando ejecuta las pruebas de `core`, `vision` y `servidor`. Después genera
`escritorio/target/fokus.jar` y `servidor/target/fokus-servidor.jar`.

## Aplicación de escritorio

```sh
java -jar escritorio/target/fokus.jar
# o, durante el desarrollo:
mvn -pl escritorio javafx:run
```

La primera vez se abre el asistente de configuración. En él eliges entre medir con la cámara o
probar el modo demostración. Si eliges la cámara, el asistente te calibra a tu distancia habitual.

### Perfiles

Al abrir la app, cada persona elige su perfil y escribe su contraseña, o crea un perfil nuevo. Cada
perfil tiene su propio historial, sus ajustes y su calibración. En la barra lateral está «Cambiar de
perfil», y en Ajustes → Tus datos está «Borrar este perfil», que pide la contraseña.

- Las contraseñas no se guardan: solo una sal aleatoria y su derivación con PBKDF2-HMAC-SHA256
  (210 000 iteraciones).
- Tras 5 intentos fallidos, ese perfil queda bloqueado un minuto.
- La lista de perfiles está en `perfiles.json`. El primer perfil que se crea se queda con el
  historial que ya hubiera en el equipo (`fokus.db`, el que comparte con la versión en Python). Los
  demás guardan el suyo en `perfiles/<id>/fokus.db`.
- La contraseña impide entrar al perfil de otra persona desde la app, pero los archivos no van
  cifrados.

Para comprobar que el modelo carga y que una sesión simulada funciona, sin abrir ninguna ventana:

```sh
java -jar escritorio/target/fokus.jar --selftest
```

Los datos se guardan en la misma carpeta que usa la versión en Python, así que las dos ven el mismo
historial:

- **macOS:** `~/Library/Application Support/Fokus/fokus.db`
- **Windows:** `%APPDATA%\Fokus\fokus.db`
- **Linux:** `~/.local/share/fokus/fokus.db`

Para usar otra carpeta, arranca con `-Dfokus.datos=/ruta`.

## Servidor web

```sh
java -jar servidor/target/fokus-servidor.jar
```

Opciones (todas opcionales):

| Opción | Qué indica | Por defecto |
|---|---|---|
| `--datos` | Carpeta de datos | `~/.local/share/fokus-web` |
| `--puerto-red` | Puerto HTTPS para la red local | 8443 |
| `--puerto-local` | Puerto HTTP, solo para este equipo | 8765 |

- **Desde otros equipos de la red:** abre `https://<ip-del-equipo>:8443`. El certificado es
  autofirmado y se crea solo con `openssl` la primera vez, así que el navegador pide confirmarlo una
  vez.
- **Desde el propio equipo:** usa `http://127.0.0.1:8765`.

Las cuentas se guardan con *scrypt*, con los mismos parámetros que el servidor en Python. Por eso las
cuentas creadas con la versión anterior siguen funcionando.

## Visión: fidelidad con MediaPipe

La tubería de MediaPipe Face Landmarker está reescrita paso a paso:

1. Detector BlazeFace de 128 px con NMS ponderado.
2. Recorte rotado según los ojos.
3. Malla de 478 puntos.
4. 52 gestos.
5. Pose por ajuste de Procrustes sobre la geometría canónica.

Se comparó con MediaPipe en Python sobre fotos de muestra, sin girar, en espejo y giradas 20°:

| Medida | Diferencia con MediaPipe |
|---|---|
| Puntos de la cara | 0,6 a 0,9 px de media |
| Gestos | diferencia máxima entre 0,05 y 0,13 |
| Ángulos de la cabeza | 1 a 2° |

Esa comparación está en `ValidacionMediaPipeTest`. Solo se ejecuta si existe la variable
`FOKUS_VALIDAR`, que debe apuntar a la carpeta con las imágenes y los valores de referencia.

## Licencias

El código es © 2026 Juan Torrico. Los modelos de MediaPipe se distribuyen bajo licencia Apache 2.0
(ver `NOTICE`).
