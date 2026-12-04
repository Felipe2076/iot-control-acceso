# Control de acceso IoT — Condominio

Evaluaciones 3 y 4 · Aplicaciones Móviles para IoT (TI3042) · INACAP

Sistema de control de acceso para un condominio. Funciona con un lector RFID, un aro LED y un servo que hace de barrera, todo manejado por un NodeMCU. Una API en AWS valida los accesos y los guarda en MySQL, y una app Android administra sensores, usuarios y la barrera.

```mermaid
flowchart LR
  N[NodeMCU V3<br/>RC522 · aro LED · servo] -- HTTP --> C
  A[App Android<br/>Kotlin + XML] -- HTTPS --> C
  subgraph AWS["AWS EC2 (Ubuntu)"]
    C[Caddy<br/>:80 / :443] --> API[API Node.js<br/>127.0.0.1:3000] --> DB[(MySQL<br/>condominio)]
  end
```

## Estructura

| Carpeta / archivo | Qué es |
|---|---|
| `android-app/` | App Android (Kotlin + layouts XML, sin librerías externas) |
| `nodemcu_acceso/` | Sketch del NodeMCU (Arduino IDE) |
| `api/` | API REST (Node.js + Express), servicio systemd, Caddyfile y `smoke.sh` (pruebas) |
| `schema.sql` | Tablas de la base de datos MySQL |
| `GUIA_NODEMCU.md` | Guía de conexión del hardware paso a paso |

## Usarlo en otro PC (por ejemplo, el de la U)

```bash
git clone https://github.com/<tu-usuario>/iot-control-acceso.git
```

**App Android**
1. En Android Studio: *Open* → carpeta `android-app`. Android Studio descarga Gradle solo.
2. Conecta el celular con depuración USB y presiona ▶ **Run**.

**NodeMCU**
1. Instala el driver CH340 (carpeta RECURSOS → NODEMCU del curso).
2. En el Arduino IDE, instala la placa **esp8266** y las librerías **MFRC522** y **Adafruit NeoPixel**.
3. Copia `nodemcu_acceso/config.example.h` como **`config.h`** y completa tu WiFi y la `DEVICE_KEY`.
4. Placa: **NodeMCU 1.0 (ESP-12E Module)** → Subir. Las conexiones están en [`GUIA_NODEMCU.md`](GUIA_NODEMCU.md).

**Servidor:** ya está desplegado en AWS. Antes de usar el sistema, enciende el Learner Lab (*Start Lab*).

## Seguridad

- La app habla con la API solo por **HTTPS**. El NodeMCU usa HTTP con una clave de dispositivo, que solo sirve para informar lecturas.
- Las contraseñas se guardan con **bcrypt**. La API corre con un usuario sin privilegios, y MySQL usa el usuario `iot_app`, que no es root y tiene solo permisos de lectura y escritura de datos.
- **Las claves no están en este repo:** WiFi, `DEVICE_KEY`, clave de la base de datos, JWT y llave SSH. La API las lee de `/etc/iot-api.env` en el servidor.
