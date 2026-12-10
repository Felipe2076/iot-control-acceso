#!/usr/bin/env bash
# Prueba de humo de la API: comprueba las reglas de acceso contra el servidor real.
# Uso (desde Git Bash):  bash api/smoke.sh   [BASE=https://... KEY=~/.ssh/iot-eval4.pem]
# Crea datos de prueba (*@test.local, depto ZZ-999) y los borra al final. No toca otros datos.
# Desenchufa el NodeMCU antes: si está en línea se lleva los comandos ABRIR/CERRAR y las pruebas de sync fallan.
set -u
BASE=${BASE:-https://54-174-193-48.sslip.io}   # el NodeMCU usa http://54.174.193.48: BASE=http://54.174.193.48 bash api/smoke.sh
KEY=${KEY:-~/.ssh/iot-eval4.pem}
SSH="ssh -i $KEY -o BatchMode=yes ubuntu@54.174.193.48"
J='Content-Type: application/json'
FALLOS=0

limpiar() {
  $SSH "sudo mysql condominio -e \"
    DELETE FROM eventos_acceso WHERE codigo_leido IN ('A3:1F:09:7C','FF:FF:FF:FF','B4:2E:00:11');
    DELETE FROM usuarios WHERE email LIKE '%@test.local';
    DELETE FROM departamentos WHERE torre='ZZ' AND numero='999';
    UPDATE barrera SET comando='NINGUNO', estado='CERRADA' WHERE id=1;\"" >/dev/null
}
trap limpiar EXIT

req() { curl -s -o /tmp/smoke_r -w "%{http_code}" "$@"; }
esperar() {  # esperar "<nombre>" <código esperado> <código obtenido> [texto que debe aparecer]
  local cuerpo; cuerpo=$(cat /tmp/smoke_r 2>/dev/null)
  if [ "$2" = "$3" ] && { [ -z "${4:-}" ] || grep -q -- "$4" /tmp/smoke_r; }; then echo "ok    $1"
  else echo "FALLA $1 (esperaba $2 ${4:-}, llegó $3 $cuerpo)"; FALLOS=$((FALLOS+1)); fi
}

limpiar
TP=$(openssl rand -hex 12)
DK=$($SSH "sudo grep ^DEVICE_KEY= /etc/iot-api.env | cut -d= -f2")
$SSH "sudo -u iotapi env \$(sudo cat /etc/iot-api.env | xargs) ADMIN_PASS='$TP' node /opt/iot-api/server.js crear-admin ZZ 999 'Admin Prueba' prueba-admin@test.local" >/dev/null

esperar "salud"                      200 "$(req $BASE/salud)"
esperar "login con clave mala"       401 "$(req -X POST $BASE/login -H "$J" -d '{"email":"prueba-admin@test.local","password":"incorrecta123"}')"
TOK=$(curl -s -X POST $BASE/login -H "$J" -d "{\"email\":\"prueba-admin@test.local\",\"password\":\"$TP\"}" | sed -E 's/.*"token":"([^"]+)".*/\1/')
A="Authorization: Bearer $TOK"
esperar "sin token"                  401 "$(req $BASE/sensores)"
esperar "nodemcu sin clave"          401 "$(req -X POST $BASE/dispositivo/acceso -H "$J" -d '{"uid":"A31F097C"}')"

esperar "crear operador"             201 "$(req -X POST $BASE/usuarios -H "$A" -H "$J" -d '{"nombre":"Oper","email":"prueba-oper@test.local","password":"operador123"}')"
OP=$(sed -E 's/.*"id_usuario":([0-9]+).*/\1/' /tmp/smoke_r)
esperar "registrar sensor"           201 "$(req -X POST $BASE/sensores -H "$A" -H "$J" -d '{"codigo_sensor":"a3 1f 09 7c","tipo":"TARJETA"}')" '"A3:1F:09:7C"'
SID=$(sed -E 's/.*"id_sensor":([0-9]+).*/\1/' /tmp/smoke_r)
esperar "UID duplicado"              409 "$(req -X POST $BASE/sensores -H "$A" -H "$J" -d '{"codigo_sensor":"A31F097C","tipo":"LLAVERO"}')"
esperar "UID inválido"               400 "$(req -X POST $BASE/sensores -H "$A" -H "$J" -d '{"codigo_sensor":"zz;DROP","tipo":"TARJETA"}')"

# Login con tarjeta: la app espera y la pasada por el lector la resuelve.
ACC() { req -X POST $BASE/dispositivo/acceso -H "$J" -H "X-Device-Key: $DK" -d "{\"uid\":\"$1\"}" >/dev/null; }
ESPERA() { req -X POST $BASE/login/tarjeta -H "$J" -d "{\"email\":\"$1\"}" >/dev/null; sed -E 's/.*"id":"([0-9a-f]+)".*/\1/' /tmp/smoke_r; }
esperar "login tarjeta: abre espera" 201 "$(req -X POST $BASE/login/tarjeta -H "$J" -d '{"email":"prueba-admin@test.local"}')" '"id"'
LT=$(sed -E 's/.*"id":"([0-9a-f]+)".*/\1/' /tmp/smoke_r)
esperar "login tarjeta: esperando"   200 "$(req $BASE/login/tarjeta/$LT)" '"ESPERANDO"'
ACC A3:1F:09:7C
esperar "login tarjeta: entra"       200 "$(req $BASE/login/tarjeta/$LT)" '"estado":"OK","token"'
esperar "login tarjeta: un solo uso" 404 "$(req $BASE/login/tarjeta/$LT)"
esperar "login tarjeta: id inválido" 404 "$(req $BASE/login/tarjeta/xyz)"
req -X POST $BASE/sensores -H "$A" -H "$J" -d '{"codigo_sensor":"B4:2E:00:11","tipo":"LLAVERO"}' >/dev/null
LL=$(sed -E 's/.*"id_sensor":([0-9]+).*/\1/' /tmp/smoke_r)
req -X PUT $BASE/sensores/$LL -H "$A" -H "$J" -d '{"estado":"BLOQUEADO"}' >/dev/null
LT=$(ESPERA prueba-admin@test.local); ACC B4:2E:00:11
esperar "login llavero: denegado"    200 "$(req $BASE/login/tarjeta/$LT)" '"DENEGADO","tipo":"LLAVERO"'
LT=$(ESPERA prueba-oper@test.local); ACC A3:1F:09:7C
esperar "tarjeta ajena no da sesión" 200 "$(req $BASE/login/tarjeta/$LT)" '"ESPERANDO"'
LT=$(ESPERA nadie@test.local)
esperar "email inexistente: igual id" 200 "$(req $BASE/login/tarjeta/$LT)" '"ESPERANDO"'

esperar "tarjeta válida abre"        200 "$(req -X POST $BASE/dispositivo/acceso -H "$J" -H "X-Device-Key: $DK" -d '{"uid":"A3:1F:09:7C"}')" '"permitido":true,"tipo":"TARJETA"'
esperar "tarjeta desconocida"        200 "$(req -X POST $BASE/dispositivo/acceso -H "$J" -H "X-Device-Key: $DK" -d '{"uid":"FF:FF:FF:FF"}')" '"permitido":false'
esperar "app ve el rechazo (desde 0)" 200 "$(req "$BASE/eventos?desde_id=0" -H "$A")" '"FF:FF:FF:FF"'
esperar "desde_id inválido"          400 "$(req "$BASE/eventos?desde_id=-1" -H "$A")"
esperar "marcar perdida"             200 "$(req -X PUT $BASE/sensores/$SID -H "$A" -H "$J" -d '{"estado":"PERDIDO"}')"
esperar "tarjeta perdida no abre"    200 "$(req -X POST $BASE/dispositivo/acceso -H "$J" -H "X-Device-Key: $DK" -d '{"uid":"A3:1F:09:7C"}')" '"permitido":false'

esperar "app manda ABRIR"            202 "$(req -X POST $BASE/barrera -H "$A" -H "$J" -d '{"accion":"ABRIR"}')"
esperar "nodemcu recibe ABRIR"       200 "$(req -X POST $BASE/dispositivo/sync -H "$J" -H "X-Device-Key: $DK" -d '{"estado":"CERRADA"}')" '"ABRIR"'
esperar "comando se entrega 1 vez"   200 "$(req -X POST $BASE/dispositivo/sync -H "$J" -H "X-Device-Key: $DK" -d '{"estado":"ABIERTA"}')" '"NINGUNO"'
req -X POST $BASE/barrera -H "$A" -H "$J" -d '{"accion":"ABRIR"}' >/dev/null
$SSH "sudo mysql condominio -e \"UPDATE barrera SET actualizado = NOW(3) - INTERVAL 30 SECOND WHERE id=1\""
esperar "comando viejo se descarta"  200 "$(req -X POST $BASE/dispositivo/sync -H "$J" -H "X-Device-Key: $DK" -d '{"estado":"ABIERTA"}')" '"NINGUNO"'
req -X POST $BASE/barrera -H "$A" -H "$J" -d '{"accion":"ABRIR"}' >/dev/null
$SSH "sudo mysql condominio -e \"UPDATE barrera SET actualizado = NOW(3) - INTERVAL 30 SECOND WHERE id=1\""
req -X POST $BASE/barrera -H "$A" -H "$J" -d '{"accion":"ABRIR"}' >/dev/null   # segundo toque: renueva la hora
esperar "repetir ABRIR renueva hora" 200 "$(req -X POST $BASE/dispositivo/sync -H "$J" -H "X-Device-Key: $DK" -d '{"estado":"CERRADA"}')" '"ABRIR"'

for i in $(seq 1 10); do req -X POST $BASE/login -H "$J" -d '{"email":"bloqueo@test.local","password":"mala12345"}' >/dev/null; done
esperar "11º intento fallido bloquea" 429 "$(req -X POST $BASE/login -H "$J" -d '{"email":"bloqueo@test.local","password":"mala12345"}')"
esperar "bloqueo no afecta a otro"   200 "$(req -X POST $BASE/login -H "$J" -d "{\"email\":\"prueba-admin@test.local\",\"password\":\"$TP\"}")"

OTOK=$(curl -s -X POST $BASE/login -H "$J" -d '{"email":"prueba-oper@test.local","password":"operador123"}' | sed -E 's/.*"token":"([^"]+)".*/\1/')
esperar "operador no crea sensores"  403 "$(req -X POST $BASE/sensores -H "Authorization: Bearer $OTOK" -H "$J" -d '{"codigo_sensor":"11223344","tipo":"LLAVERO"}')"
esperar "bloquear operador"          200 "$(req -X PUT $BASE/usuarios/$OP -H "$A" -H "$J" -d '{"estado":"BLOQUEADO"}')"
esperar "bloqueado pierde acceso"    401 "$(req $BASE/barrera -H "Authorization: Bearer $OTOK")"
esperar "eliminar operador"          204 "$(req -X DELETE $BASE/usuarios/$OP -H "$A")"
ME=$(curl -s $BASE/usuarios -H "$A" | sed -E 's/^\[\{"id_usuario":([0-9]+).*/\1/')
esperar "admin no se elimina"        400 "$(req -X DELETE $BASE/usuarios/$ME -H "$A")"
esperar "JSON roto"                  400 "$(req -X POST $BASE/login -H "$J" -d '{mal')"

rm -f /tmp/smoke_r
echo; [ $FALLOS -eq 0 ] && echo "TODO OK" || echo "$FALLOS prueba(s) fallaron"
exit $FALLOS
