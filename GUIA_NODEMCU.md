# Guía de conexión — NodeMCU V3 · Control de acceso RFID

Evaluación 3 y 4 · Aplicaciones Móviles para IoT (TI3042) · Sketch: `nodemcu_acceso/nodemcu_acceso.ino`

Basada en el material del curso:
- **Guía de Ejercicios IoT**: Ejemplo 6 (Anillo LED) y Ejemplo 15 (Lectura RFID). Ahí se usa un Arduino UNO; abajo están los pines equivalentes en el NodeMCU.
- **Carpeta RECURSOS → NODEMCU**: driver `CH341SER_WINDOWS.zip` y `codigo_base.txt`.
- **Módulo NodeMCU V3 + placa base**, el que pide el curso.

---

## 1. Materiales

| Cantidad | Componente |
|---|---|
| 1 | NodeMCU V3 (ESP8266, chip USB CH340) + placa base |
| 1 | Lector RFID RC522 + tarjeta y llavero |
| 1 | Anillo de 12 LEDs WS2812 (NeoPixel) |
| 1 | Servo SG90 (la barrera) |
| ~12 | Cables dupont hembra-hembra |
| 1 | Cable micro-USB **de datos**: algunos solo cargan y el PC no detecta la placa |
| 1 | *(Recomendado)* Fuente de 5 V–9 V para el jack de la placa base, para alimentar el servo |

---

## 2. Pines del NodeMCU (lo que se usa)

```
                ┌──────────── NodeMCU V3 ────────────┐
                │ A0                              D0 │
                │ RSV                             D1 │──► Servo (señal)
                │ RSV                             D2 │──► Anillo LED (DIN)
                │ SD3                             D3 │──► RC522 RST
                │ SD2                             D4 │
                │ SD1                            3V3 │──► RC522 3.3V
                │ CMD                            GND │──► GND común
                │ SD0                             D5 │──► RC522 SCK
                │ CLK                             D6 │──► RC522 MISO
                │ GND                             D7 │──► RC522 MOSI
                │ 3V3                             D8 │──► RC522 SDA
                │ EN                              RX │
                │ RST                             TX │
                │ GND                            GND │
                │ VIN                            3V3 │
                └──────────[ micro-USB ]─────────────┘
   VIN / VU = 5 V  ──► Servo (+) y Anillo (5V)
```

> En el NodeMCU V3 (LoLin) el pin **VU** entrega los 5 V del USB. En la placa base, cada pin D tiene una fila de 3 pines **G – V – S** (tierra, voltaje, señal).
> **Antes de usar la fila V, mídela con un multímetro**: según el modelo de placa base puede entregar 5 V o 3.3 V. El servo y el anillo necesitan **5 V**. Si mide 3.3 V, toma los 5 V del pin **VU/VIN**.

---

## 3. Conexiones

### 3.1 Lector RFID RC522 (¡solo 3.3 V!)

| RC522 | NodeMCU | (En la guía del curso, Arduino UNO) |
|---|---|---|
| SDA | **D8** | Pin 10 |
| SCK | **D5** | Pin 13 |
| MOSI | **D7** | Pin 11 |
| MISO | **D6** | Pin 12 |
| IRQ | *sin conectar* | *sin conectar* |
| GND | **GND** | GND |
| RST | **D3** | Pin 9 |
| 3.3V | **3V3** | 3.3V |

⚠️ **Nunca conectes el RC522 a 5 V**: se quema.

### 3.2 Anillo LED WS2812 (12 LEDs)

| Anillo | NodeMCU | (En la guía del curso) |
|---|---|---|
| DIN (entrada de datos) | **D2** | Pin 1 |
| 5V / VCC | **VU / VIN (5 V)** | 5V |
| GND | **GND** | GND |

- Conecta el cable de datos al pin **DIN** (o "IN"), no al **DOUT** ("OUT"): los anillos tienen los dos.
- El sketch usa un brillo de 80/255. Así el anillo consume menos de 100 mA y no necesita fuente aparte.

### 3.3 Servo SG90 (barrera)

| Cable del servo | NodeMCU |
|---|---|
| Naranjo / amarillo (señal) | **D1** |
| Rojo (+) | **VU / VIN (5 V)** |
| Café / negro (GND) | **GND** |

- **Ángulos del sketch:** 0° = barrera cerrada, 90° = abierta. Si tu barrera queda chueca, cambia `ANG_CERRADA` y `ANG_ABIERTA`.
- **Si el NodeMCU se reinicia justo cuando se mueve el servo**, el USB no le da corriente suficiente: alimenta la placa base por el **jack DC** con una fuente de 5–9 V.

### 3.4 Tierra común

**Todos los GND unidos**: NodeMCU, RC522, anillo y servo. Si falta uno, el anillo muestra colores al azar o el servo tiembla.

---

## 4. Diagrama de bloques

```mermaid
flowchart LR
  subgraph Placa["NodeMCU V3 + placa base"]
    D8[D8 SDA] & D5[D5 SCK] & D7[D7 MOSI] & D6[D6 MISO] & D3[D3 RST] & V33[3V3]
    D2[D2]
    D1[D1]
    VU[VU 5V]
    GND[GND]
  end
  RC522[[Lector RFID RC522]]
  ARO((Anillo 12 LEDs WS2812))
  SERVO[/Servo SG90 · barrera/]
  D8 & D5 & D7 & D6 & D3 --> RC522
  V33 -- 3.3 V --> RC522
  D2 -- datos DIN --> ARO
  D1 -- señal --> SERVO
  VU -- 5 V --> ARO & SERVO
  GND --- RC522 & ARO & SERVO
  Placa -. WiFi 2.4 GHz · HTTP .-> API[(API en AWS<br/>54.174.193.48)]
```

---

## 5. Preparar el PC (una sola vez)

1. **Driver USB (CH340):** descomprime `CH341SER_WINDOWS.zip` (carpeta RECURSOS → NODEMCU del curso) y ejecuta `SETUP.EXE` → *Install*. Conecta el NodeMCU: en el *Administrador de dispositivos* tiene que aparecer **USB-SERIAL CH340 (COMx)**.
2. **Placa ESP8266 en el Arduino IDE:** ya quedó instalada en tu PC (esp8266 3.1.2). En otro PC: *Archivo → Preferencias → URLs adicionales* →
   `http://arduino.esp8266.com/stable/package_esp8266com_index.json` → *Gestor de placas* → instalar **esp8266**.
3. **Librerías** (*Gestor de librerías*), las mismas de la guía del curso: **MFRC522** (GithubCommunity) y **Adafruit NeoPixel**. En tu PC ya están instaladas.

---

## 5b. Probar el hardware primero (sin WiFi ni AWS)

Antes del programa final, sube **`prueba_hardware/prueba_hardware.ino`**. No necesita `config.h`, WiFi ni el lab encendido. Abre el Monitor Serie a 115200:

| Etapa | Debe pasar | Si no pasa |
|---|---|---|
| 1. Aro | Rojo → verde → azul y luego un punto blanco que da la vuelta | Revisa DIN→D2, 5V→VU y GND |
| 2. Servo | Sube a 90° y vuelve a 0° | Revisa naranjo→D1, rojo→VU y café→GND |
| 3. RC522 | `OK (version 0x92)` (o 0x91 / 0x88) | `ERROR: no responde`: revisa los 5 cables SPI y el 3V3 |
| 4. Tarjeta | `Tarjeta UID: A3:1F:09:7C` y un parpadeo verde | Acerca la tarjeta a menos de 3 cm, plana sobre el lector |

Anota los UID de tus tarjetas: son los que vas a registrar en la app. Cuando las 4 etapas funcionen, recién ahí sube el programa final.

---

## 6. Cargar el programa

1. Abre `nodemcu_acceso/nodemcu_acceso.ino`.
2. Si `config.h` no existe (por ejemplo, porque clonaste el repo), copia `config.example.h` como **`config.h`**. Luego edítalo:
   ```cpp
   #define WIFI_SSID   "NombreDeTuWiFi"      // solo redes de 2.4 GHz
   #define WIFI_PASS   "ClaveDeTuWiFi"
   #define API_BASE    "http://54.174.193.48" // no cambiar: el NodeMCU usa HTTP
   #define DEVICE_KEY  "..."                  // ver abajo
   ```
   Para obtener la `DEVICE_KEY` (con el lab encendido):
   ```powershell
   ssh -i "$HOME\.ssh\iot-eval4.pem" ubuntu@54.174.193.48 "sudo grep DEVICE_KEY /etc/iot-api.env"
   ```
3. *Herramientas → Placa:* **NodeMCU 1.0 (ESP-12E Module)**. *Herramientas → Puerto:* el **COMx** del CH340.
4. Presiona **Subir** (→). Si se queda en "Connecting…", mantén apretado el botón **FLASH** del NodeMCU unos segundos.
5. Abre el **Monitor Serie** a **115200 baudios**.

---

## 7. Prueba paso a paso

**Antes:** el Learner Lab tiene que estar encendido (Start Lab).

| # | Haz esto | Debe pasar |
|---|---|---|
| 1 | Enciende el NodeMCU | Anillo 🟡 amarillo y luego 🔵 azul tenue. En el Monitor Serie: `IP: 192.168.x.x` |
| 2 | Acerca una tarjeta al RC522 | Monitor Serie: `Tarjeta: A3:1F:09:7C` → `Acceso DENEGADO`, anillo 🔴 2 s. Anota el UID |
| 3 | En la app: **Sensores → Registrar sensor** con ese UID | Mensaje "Sensor registrado" |
| 4 | Acerca la tarjeta otra vez | `Acceso PERMITIDO`: anillo 🟢, el servo sube y baja solo a los **10 s**. Aparece en el historial de la app |
| 5 | En la app, toca **Abrir barrera** | En ~1 s el servo sube y queda abierta. La app muestra 🟢 ABIERTA |
| 6 | Toca **Cerrar barrera** | El servo baja y el anillo vuelve a azul |
| 7 | En la app, marca la tarjeta como **PERDIDO** y acércala | Denegada 🔴 |

---

## 8. Problemas comunes

| Síntoma | Causa probable | Solución |
|---|---|---|
| El PC no detecta el NodeMCU | Falta el driver o el cable solo carga | Instala CH341SER; prueba otro cable USB |
| "Conectando a WiFi......" sin fin | Red de 5 GHz o clave mal escrita | Usa una red de 2.4 GHz (o el hotspot del celular en 2.4 GHz) |
| `Sin respuesta de la API: DENEGADO` | Lab apagado o sin internet | Dale Start Lab y espera 1–2 min |
| `POST /dispositivo/acceso -> 401` | `DEVICE_KEY` mal copiada | Cópiala otra vez, sin espacios |
| No lee tarjetas | Cable SPI suelto o RC522 sin 3.3 V | Revisa D5/D6/D7/D8 y el 3V3 |
| El NodeMCU no arranca con el RC522 conectado | El pin D3 (GPIO0) quedó en LOW al encender | Mueve RST a **D0** y en el sketch pon `PIN_RC522_RST = D0` |
| Anillo con colores al azar o apagado | Datos en DOUT en vez de DIN, o falta el GND común | Usa la entrada DIN; une los GND |
| Se reinicia cuando se mueve el servo | El USB no da corriente suficiente | Alimenta la placa base por el jack DC |
| El servo tiembla | Falta el GND común o el voltaje es bajo | Une los GND; servo a 5 V |

---

## 9. Antes de entregar

- [ ] **No entregues `config.h` con tu clave WiFi ni con la `DEVICE_KEY`**: vuelve a dejar los valores de ejemplo.
- [ ] Graba un video corto de la prueba completa (pasos 2 a 6), por si algo falla el día de la presentación.
