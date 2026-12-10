// PRUEBA DE HARDWARE — sin WiFi ni AWS. Sirve para revisar las conexiones antes del sketch final.
// Mismos pines que nodemcu_acceso.ino. Abre el Monitor Serie a 115200.
//
// Al encender:  1) el aro recorre rojo → verde → azul   2) el servo sube a 90° y vuelve a 0°
// Después:      cada tarjeta que acerques muestra su UID y el aro parpadea verde.

#include <SPI.h>
#include <MFRC522.h>
#include <Servo.h>
#include <Adafruit_NeoPixel.h>

const uint8_t PIN_RC522_SS = D8, PIN_RC522_RST = D3, PIN_SERVO = D1, PIN_ARO = D2;
const uint8_t NUM_LEDS = 12;

MFRC522 rfid(PIN_RC522_SS, PIN_RC522_RST);
Servo barrera;
Adafruit_NeoPixel aro(NUM_LEDS, PIN_ARO, NEO_GRB + NEO_KHZ800);

void color(uint8_t r, uint8_t g, uint8_t b) { aro.fill(aro.Color(r, g, b)); aro.show(); }

void setup() {
  Serial.begin(115200);
  delay(300);
  Serial.println("\n=== PRUEBA DE HARDWARE ===");

  Serial.println("[1/3] Aro LED: rojo, verde, azul (uno por uno)...");
  aro.begin();
  aro.setBrightness(60);
  color(150, 0, 0); delay(700);
  color(0, 150, 0); delay(700);
  color(0, 0, 150); delay(700);
  for (int i = 0; i < NUM_LEDS; i++) { aro.clear(); aro.setPixelColor(i, aro.Color(150, 150, 150)); aro.show(); delay(80); }
  color(0, 0, 0);
  Serial.println("      ¿Viste los 3 colores y la vuelta completa? Si no: revisa DIN->D2, 5V->VU, GND.");

  Serial.println("[2/3] Servo: sube a 90 y baja a 0...");
  barrera.attach(PIN_SERVO, 500, 2400);
  barrera.write(0);  delay(800);
  barrera.write(90); delay(1200);
  barrera.write(0);  delay(800);
  Serial.println("      ¿Se movió? Si no: revisa naranjo->D1, rojo->VU, cafe->GND.");

  Serial.println("[3/3] RC522: buscando el lector...");
  SPI.begin();
  rfid.PCD_Init();
  byte v = rfid.PCD_ReadRegister(MFRC522::VersionReg);
  if (v == 0x00 || v == 0xFF) {
    Serial.println("      ERROR: no responde. Revisa SDA->D8 SCK->D5 MOSI->D7 MISO->D6 RST->D3 y 3.3V->3V3.");
    color(150, 0, 0);
  } else {
    Serial.printf("      OK (version 0x%02X). Acerca una tarjeta...\n", v);
    color(0, 0, 20);
  }
}

void loop() {
  if (!rfid.PICC_IsNewCardPresent() || !rfid.PICC_ReadCardSerial()) return;
  Serial.print("Tarjeta UID: ");
  for (byte i = 0; i < rfid.uid.size; i++) Serial.printf("%s%02X", i ? ":" : "", rfid.uid.uidByte[i]);
  Serial.println("   <- este es el codigo que se registra en la app");
  rfid.PICC_HaltA();
  color(0, 150, 0); delay(400); color(0, 0, 20);
}
