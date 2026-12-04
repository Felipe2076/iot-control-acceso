// Plantilla: copia este archivo como "config.h" (en esta misma carpeta) y completa tus datos.
// config.h está en .gitignore: tu clave WiFi y la DEVICE_KEY nunca se suben a GitHub.
#pragma once

#define WIFI_SSID   "TU_RED_WIFI"        // solo redes de 2.4 GHz
#define WIFI_PASS   "TU_CLAVE_WIFI"

#define API_BASE    "http://54.174.193.48"
// Valor de DEVICE_KEY en /etc/iot-api.env de la EC2:
//   ssh -i ~/.ssh/iot-eval4.pem ubuntu@54.174.193.48 "sudo grep DEVICE_KEY /etc/iot-api.env"
#define DEVICE_KEY  "PEGA_AQUI_LA_DEVICE_KEY"
