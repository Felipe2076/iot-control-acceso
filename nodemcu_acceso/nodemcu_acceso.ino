// Control de acceso RFID - NodeMCU V3 (ESP8266)
// Lector RC522 + aro de 12 LEDs WS2812 + servo (barrera), conectado a la API en AWS.
//
// Librerías (Gestor de librerías del Arduino IDE): "MFRC522" (GithubCommunity) y "Adafruit NeoPixel".
// Placa: "NodeMCU 1.0 (ESP-12E Module)" del paquete esp8266.
//
// Conexiones:
//   RC522  SDA->D8  SCK->D5  MOSI->D7  MISO->D6  RST->D3  3.3V->3V3  GND->GND
//   Aro    DIN->D2  5V->VIN  GND->GND
//   Servo  señal->D1  5V->VIN  GND->GND        (servo y aro a 5 V, nunca a 3.3 V; GND común)

#include <ESP8266WiFi.h>
#include <ESP8266HTTPClient.h>
#include <SPI.h>
#include <MFRC522.h>
#include <Servo.h>
#include <Adafruit_NeoPixel.h>
#include "config.h"

const uint8_t PIN_RC522_SS = D8, PIN_RC522_RST = D3, PIN_SERVO = D1, PIN_ARO = D2;
const uint8_t NUM_LEDS = 12;
const int ANG_CERRADA = 0, ANG_ABIERTA = 90;
const unsigned long T_AUTOCIERRE = 10000;  // el PDF pide bajar la barrera a los 10 s
const unsigned long T_SYNC = 1000;         // cada cuánto se consulta la API por comandos de la app
const unsigned long T_ROJO = 2000;         // cuánto dura el rojo de acceso denegado

MFRC522 rfid(PIN_RC522_SS, PIN_RC522_RST);
Servo barrera;
Adafruit_NeoPixel aro(NUM_LEDS, PIN_ARO, NEO_GRB + NEO_KHZ800);
WiFiClient wifi;

bool abierta = false;
unsigned long cerrarEn = 0;     // 0 = no cerrar sola (apertura manual desde la app)
unsigned long rojoHasta = 0;
unsigned long ultimoSync = 0;
String ultimoUid;
unsigned long ultimoUidEn = 0;

void color(uint8_t r, uint8_t g, uint8_t b) {
  aro.fill(aro.Color(r, g, b));
  aro.show();
}
void colorReposo() { abierta ? color(0, 150, 0) : color(0, 0, 20); }  // verde si abierta, azul tenue si cerrada

void abrir(bool autoCierre) {
  barrera.write(ANG_ABIERTA);
  abierta = true;
  cerrarEn = autoCierre ? millis() + T_AUTOCIERRE : 0;
  rojoHasta = 0;
  color(0, 150, 0);
}

void cerrar() {
  barrera.write(ANG_CERRADA);
  abierta = false;
  cerrarEn = 0;
  colorReposo();
}

void denegar() {
  color(150, 0, 0);
  rojoHasta = millis() + T_ROJO;
}

// POST JSON a la API. Devuelve el cuerpo de la respuesta, o "" si falló (sin red, timeout, error HTTP).
String post(const char* ruta, const String& json) {
  if (WiFi.status() != WL_CONNECTED) return "";
  HTTPClient http;
  http.setTimeout(3000);
  if (!http.begin(wifi, String(API_BASE) + ruta)) return "";
  http.addHeader("Content-Type", "application/json");
  http.addHeader("X-Device-Key", DEVICE_KEY);
  int code = http.POST(json);
  String body = code == 200 ? http.getString() : "";
  if (code != 200) Serial.printf("POST %s -> %d\n", ruta, code);
  http.end();
  return body;
}

String leerUid() {
  String uid;
  for (byte i = 0; i < rfid.uid.size; i++) {
    if (i) uid += ':';
    if (rfid.uid.uidByte[i] < 0x10) uid += '0';
    uid += String(rfid.uid.uidByte[i], HEX);
  }
  uid.toUpperCase();
  return uid;
}

void revisarTarjeta() {
  if (!rfid.PICC_IsNewCardPresent() || !rfid.PICC_ReadCardSerial()) return;
  String uid = leerUid();
  rfid.PICC_HaltA();
  // Evita mandar la misma tarjeta 10 veces si la dejan apoyada.
  if (uid == ultimoUid && millis() - ultimoUidEn < 3000) return;
  ultimoUid = uid;
  ultimoUidEn = millis();

  String r = post("/dispositivo/acceso", "{\"uid\":\"" + uid + "\"}");
  // El lector no distingue tarjeta de llavero: el tipo lo dice la base de datos (null = no registrado).
  String tipo = r.indexOf("\"tipo\":\"LLAVERO\"") >= 0 ? "Llavero"
              : r.indexOf("\"tipo\":\"TARJETA\"") >= 0 ? "Tarjeta"
              : "Sensor no registrado";
  // Si la API no responde se niega el acceso (falla cerrada).
  if (r.indexOf("\"permitido\":true") >= 0) {
    Serial.println(tipo + " " + uid + " -> Acceso PERMITIDO");
    abrir(true);
  } else {
    Serial.println(r.length() ? tipo + " " + uid + " -> Acceso DENEGADO" : "Sensor " + uid + " -> Sin respuesta de la API: DENEGADO");
    denegar();
  }
}

// Informa el estado real de la barrera y ejecuta el comando pendiente de la app (Abrir/Cerrar barrera, Permitir acceso).
void sincronizar() {
  String r = post("/dispositivo/sync", abierta ? "{\"estado\":\"ABIERTA\"}" : "{\"estado\":\"CERRADA\"}");
  if (r.indexOf("\"comando\":\"ABRIR\"") >= 0) {
    Serial.println("App: ABRIR");
    abrir(false);
  } else if (r.indexOf("\"comando\":\"CERRAR\"") >= 0) {
    Serial.println("App: CERRAR");
    cerrar();
  }
}

void setup() {
  Serial.begin(115200);
  aro.begin();
  aro.setBrightness(80);
  color(20, 20, 0);  // amarillo: conectando
  barrera.attach(PIN_SERVO, 500, 2400);
  barrera.write(ANG_CERRADA);
  SPI.begin();
  rfid.PCD_Init();

  WiFi.mode(WIFI_STA);
  WiFi.setAutoReconnect(true);
  WiFi.begin(WIFI_SSID, WIFI_PASS);
  Serial.print("Conectando a WiFi");
  while (WiFi.status() != WL_CONNECTED) { delay(300); Serial.print('.'); }
  Serial.println("\nIP: " + WiFi.localIP().toString());
  cerrar();
}

void loop() {
  unsigned long ahora = millis();
  revisarTarjeta();
  if (abierta && cerrarEn && (long)(ahora - cerrarEn) >= 0) cerrar();
  if (rojoHasta && (long)(ahora - rojoHasta) >= 0) { rojoHasta = 0; colorReposo(); }
  if (ahora - ultimoSync >= T_SYNC) { ultimoSync = ahora; sincronizar(); }
}
