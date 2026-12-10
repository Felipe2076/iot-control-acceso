'use strict';
// API IoT condominio: control de acceso RFID (NodeMCU) + app Android.
const crypto = require('crypto');
const express = require('express');
const mysql = require('mysql2/promise');
const bcrypt = require('bcryptjs');
const jwt = require('jsonwebtoken');

const { DB_PASS, JWT_SECRET, DEVICE_KEY, PORT = 3000 } = process.env;
if (!DB_PASS || !JWT_SECRET || !DEVICE_KEY) {
  console.error('Faltan DB_PASS, JWT_SECRET o DEVICE_KEY');
  process.exit(1);
}

const db = mysql.createPool({
  host: '127.0.0.1', user: 'iot_app', password: DB_PASS, database: 'condominio',
  connectionLimit: 5, dateStrings: true,
});

// ---------- validación (todo lo que llega del cliente se valida aquí) ----------
class HttpError extends Error { constructor(status, msg) { super(msg); this.status = status; } }
const fail = (status, msg) => { throw new HttpError(status, msg); };

const str = (v, name, max) => {
  if (typeof v !== 'string' || !v.trim() || v.length > max) fail(400, `${name} inválido`);
  return v.trim();
};
const opt = (v, name, max) => (v == null || v === '' ? null : str(v, name, max));
const oneOf = (v, name, list) => (list.includes(v) ? v : fail(400, `${name} debe ser: ${list.join(', ')}`));
const idParam = (v) => {
  const n = Number(v);
  if (!Number.isInteger(n) || n < 1) fail(400, 'id inválido');
  return n;
};
const email = (v) => {
  const e = str(v, 'email', 120).toLowerCase();
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(e)) fail(400, 'email inválido');
  return e;
};
// Acepta "A31F097C", "a3 1f 09 7c" o "A3:1F:09:7C" y lo guarda como "A3:1F:09:7C".
const uid = (v) => {
  if (typeof v !== 'string' || !/^[0-9A-Fa-f:\s-]{8,40}$/.test(v)) fail(400, 'uid inválido');
  const hex = v.toUpperCase().replace(/[^0-9A-F]/g, '');
  if (hex.length < 8 || hex.length > 20 || hex.length % 2) fail(400, 'uid inválido');
  return hex.match(/../g).join(':');
};
const hash = (p) => {
  if (typeof p !== 'string' || p.length < 8 || p.length > 72) fail(400, 'password: entre 8 y 72 caracteres');
  return bcrypt.hash(p, 10);
};

const ESTADOS_SENSOR = ['ACTIVO', 'INACTIVO', 'PERDIDO', 'BLOQUEADO'];
const ESTADOS_USUARIO = ['ACTIVO', 'INACTIVO', 'BLOQUEADO'];

// ---------- autenticación ----------
const safeEq = (a, b) => {
  const A = Buffer.from(a), B = Buffer.from(b);
  return A.length === B.length && crypto.timingSafeEqual(A, B);
};

// NodeMCU: header X-Device-Key.
const dispositivo = (req, _res, next) =>
  next(safeEq(req.get('x-device-key') || '', DEVICE_KEY) ? undefined : new HttpError(401, 'Dispositivo no autorizado'));

// App: JWT. Se relee el usuario en cada request para que desactivar a alguien corte su acceso al instante.
async function auth(req, _res, next) {
  let id;
  try {
    ({ id } = jwt.verify((req.get('authorization') || '').replace(/^Bearer /, ''), JWT_SECRET, { algorithms: ['HS256'] }));
  } catch { fail(401, 'Token inválido o expirado'); }
  const [[u]] = await db.query(
    "SELECT id_usuario AS id, id_departamento AS depto, rol FROM usuarios WHERE id_usuario = ? AND estado = 'ACTIVO'", [id]);
  if (!u) fail(401, 'Usuario no activo');
  req.user = u;
  next();
}
const soloAdmin = (req, _res, next) =>
  next(req.user.rol === 'ADMIN' ? undefined : new HttpError(403, 'Solo el administrador del departamento'));

// shortcut: contador en memoria, se reinicia al reiniciar la API; basta para una sola instancia.
const intentos = new Map();
function limitarLogin(req, _res, next) {
  const now = Date.now();
  // Por IP + email: en una red compartida (universidad) un compañero no bloquea a los demás.
  // Email ya validado (máx. 120 caracteres) y tope de entradas: un atacante no puede llenar la memoria.
  const clave = `${req.ip}|${email(req.body?.email)}`;
  if (intentos.size > 10000) intentos.clear();
  const r = intentos.get(clave) || { n: 0, t: now };
  if (now - r.t > 15 * 60e3) { r.n = 0; r.t = now; }
  intentos.set(clave, r);
  next(++r.n > 10 ? new HttpError(429, 'Demasiados intentos, espera 15 minutos') : undefined);
}

// ---------- rutas ----------
const app = express();
app.disable('x-powered-by');
app.set('trust proxy', 'loopback');  // detrás de Caddy: req.ip es la IP real del cliente, no 127.0.0.1
app.use(express.json({ limit: '10kb' }));

app.get('/salud', (_req, res) => res.json({ ok: true }));

app.post('/login', limitarLogin, async (req, res) => {
  const correo = email(req.body?.email);
  const pass = req.body?.password;
  if (typeof pass !== 'string' || pass.length > 72) fail(400, 'password inválido');
  const [[u]] = await db.query(
    'SELECT id_usuario, id_departamento, nombre, password_hash, rol, estado FROM usuarios WHERE email = ?', [correo]);
  if (!u || !(await bcrypt.compare(pass, u.password_hash))) fail(401, 'Email o contraseña incorrectos');
  if (u.estado !== 'ACTIVO') fail(403, `Usuario ${u.estado.toLowerCase()}`);
  intentos.delete(`${req.ip}|${correo}`);
  res.json(sesion(u));
});

const sesion = (u) => ({
  token: jwt.sign({ id: u.id_usuario }, JWT_SECRET, { expiresIn: '8h' }),
  usuario: { id: u.id_usuario, nombre: u.nombre, rol: u.rol, id_departamento: u.id_departamento },
});

// --- Login con tarjeta en el lector ---
// La app abre una espera para su email; la siguiente pasada por el lector de un sensor de ESE usuario la resuelve:
// sensor ACTIVO (tarjeta) -> sesión; sensor bloqueado (llavero) -> denegado. Atar la espera al dueño del sensor
// impide que alguien abra una espera y se quede con la sesión de otra persona que pasa su tarjeta.
// shortcut: esperas en memoria (se pierden al reiniciar la API); basta para una sola instancia.
const esperas = new Map();  // id -> { idUsuario, clave, vence, estado, tipo, uid }
const T_ESPERA = 60e3;

app.post('/login/tarjeta', limitarLogin, async (req, res) => {
  const correo = email(req.body?.email);
  const [[u]] = await db.query("SELECT id_usuario FROM usuarios WHERE email = ? AND estado = 'ACTIVO'", [correo]);
  const now = Date.now();
  for (const [k, e] of esperas) {
    // Solo la espera más nueva de cada usuario recibe la tarjeta.
    if (e.vence < now || (u && e.idUsuario === u.id_usuario)) esperas.delete(k);
  }
  if (esperas.size > 1000) fail(503, 'Demasiadas esperas, intenta en un minuto');
  // Si el email no existe igual se entrega un id (que nunca se resuelve): así no se puede averiguar qué emails existen.
  const id = crypto.randomBytes(16).toString('hex');
  esperas.set(id, { idUsuario: u?.id_usuario ?? null, clave: `${req.ip}|${correo}`, vence: now + T_ESPERA, estado: 'ESPERANDO' });
  res.status(201).json({ id, segundos: T_ESPERA / 1000 });
});

app.get('/login/tarjeta/:id', async (req, res) => {
  const id = String(req.params.id);
  const e = /^[0-9a-f]{32}$/.test(id) ? esperas.get(id) : undefined;
  if (!e || (e.estado === 'ESPERANDO' && e.vence < Date.now())) {
    esperas.delete(id);
    fail(404, 'No se pasó ninguna tarjeta a tiempo, intenta de nuevo');
  }
  if (e.estado === 'ESPERANDO') return res.json({ estado: 'ESPERANDO' });
  esperas.delete(id);  // un solo uso
  if (e.estado === 'DENEGADO') return res.json({ estado: 'DENEGADO', tipo: e.tipo, uid: e.uid });
  const [[u]] = await db.query(
    "SELECT id_usuario, id_departamento, nombre, rol FROM usuarios WHERE id_usuario = ? AND estado = 'ACTIVO'", [e.idUsuario]);
  if (!u) fail(403, 'Usuario no activo');
  intentos.delete(e.clave);
  res.json({ estado: 'OK', ...sesion(u) });
});

function resolverEspera(s, permitido, codigo) {
  if (!s) return;  // UID no registrado: no tiene dueño, no resuelve ninguna espera
  const now = Date.now();
  for (const e of esperas.values()) {
    if (e.idUsuario === s.id_usuario && e.estado === 'ESPERANDO' && e.vence >= now) {
      Object.assign(e, { estado: permitido ? 'OK' : 'DENEGADO', tipo: s.tipo, uid: codigo });
    }
  }
}

// --- NodeMCU ---
app.post('/dispositivo/acceso', dispositivo, async (req, res) => {
  const codigo = uid(req.body?.uid);
  const [[s]] = await db.query(
    `SELECT s.id_sensor, s.id_usuario, s.estado, s.tipo, u.estado AS estado_usuario, u.nombre
       FROM sensores s JOIN usuarios u ON u.id_usuario = s.id_usuario WHERE s.codigo_sensor = ?`, [codigo]);
  const permitido = !!s && s.estado === 'ACTIVO' && s.estado_usuario === 'ACTIVO';
  await db.query(
    'INSERT INTO eventos_acceso (id_sensor, id_usuario, codigo_leido, tipo_evento, resultado) VALUES (?,?,?,?,?)',
    [s?.id_sensor ?? null, s?.id_usuario ?? null, codigo,
      permitido ? 'ACCESO_VALIDO' : 'ACCESO_RECHAZADO', permitido ? 'PERMITIDO' : 'DENEGADO']);
  resolverEspera(s, permitido, codigo);
  // tipo: TARJETA / LLAVERO, o null si el UID no está registrado (el NodeMCU lo muestra en el Monitor Serie).
  res.json({ permitido, tipo: s?.tipo ?? null, nombre: s?.nombre ?? null });
});

// El NodeMCU llama cada ~1 s: informa el estado real de la barrera y recibe el comando pendiente (una sola vez).
app.post('/dispositivo/sync', dispositivo, async (req, res) => {
  const estado = oneOf(req.body?.estado, 'estado', ['ABIERTA', 'CERRADA']);
  const conn = await db.getConnection();
  try {
    await conn.beginTransaction();
    // Un comando de más de 10 s se descarta: si el NodeMCU estuvo apagado, no debe abrir la barrera al volver.
    const [[b]] = await conn.query(
      "SELECT IF(actualizado < NOW(3) - INTERVAL 10 SECOND, 'NINGUNO', comando) AS comando FROM barrera WHERE id = 1 FOR UPDATE");
    await conn.query("UPDATE barrera SET estado = ?, comando = 'NINGUNO' WHERE id = 1", [estado]);
    await conn.commit();
    res.json({ comando: b.comando });
  } catch (e) {
    await conn.rollback();
    throw e;
  } finally {
    conn.release();
  }
});

// --- App: barrera ---
app.get('/barrera', auth, async (_req, res) => {
  const [[b]] = await db.query('SELECT estado, comando, actualizado FROM barrera WHERE id = 1');
  res.json(b);
});

app.post('/barrera', auth, async (req, res) => {
  const accion = oneOf(req.body?.accion, 'accion', ['ABRIR', 'CERRAR']);
  // actualizado explícito: tocar "Abrir" dos veces debe renovar la hora aunque el comando sea el mismo.
  await db.query('UPDATE barrera SET comando = ?, actualizado = NOW(3) WHERE id = 1', [accion]);
  await db.query("INSERT INTO eventos_acceso (id_usuario, tipo_evento, resultado) VALUES (?, ?, 'PERMITIDO')",
    [req.user.id, accion === 'ABRIR' ? 'APERTURA_MANUAL' : 'CIERRE_MANUAL']);
  res.status(202).json({ comando: accion });
});

// --- App: historial (la app hace polling con ?desde_id=<último id visto>) ---
app.get('/eventos', auth, async (req, res) => {
  // 0 = "desde el principio" (es lo que manda la app en su primera carga); idParam no sirve porque exige >= 1.
  const desde = Number(req.query.desde_id ?? 0);
  if (!Number.isInteger(desde) || desde < 0) fail(400, 'desde_id inválido');
  const [rows] = await db.query(
    `SELECT e.id_evento, e.fecha_hora, e.tipo_evento, e.resultado, e.codigo_leido,
            u.nombre AS usuario, s.tipo AS tipo_sensor
       FROM eventos_acceso e
       LEFT JOIN usuarios u ON u.id_usuario = e.id_usuario
       LEFT JOIN sensores s ON s.id_sensor = e.id_sensor
      WHERE e.id_evento > ?
        AND (u.id_departamento = ? OR s.id_departamento = ? OR (e.id_sensor IS NULL AND e.id_usuario IS NULL AND e.tipo_evento = 'ACCESO_RECHAZADO'))
      ORDER BY e.id_evento DESC LIMIT 50`, [desde, req.user.depto, req.user.depto]);
  res.json(rows);
});

// --- App: sensores ---
app.get('/sensores', auth, async (req, res) => {
  const [rows] = await db.query(
    `SELECT s.id_sensor, s.codigo_sensor, s.tipo, s.estado, s.fecha_alta, s.fecha_baja, s.id_usuario, u.nombre AS usuario
       FROM sensores s JOIN usuarios u ON u.id_usuario = s.id_usuario
      WHERE s.id_departamento = ? ORDER BY s.id_sensor`, [req.user.depto]);
  res.json(rows);
});

app.post('/sensores', auth, soloAdmin, async (req, res) => {
  const b = req.body ?? {};
  const codigo = uid(b.codigo_sensor);
  const tipo = oneOf(b.tipo, 'tipo', ['LLAVERO', 'TARJETA']);
  const estado = oneOf(b.estado ?? 'ACTIVO', 'estado', ESTADOS_SENSOR);
  const idUsuario = b.id_usuario == null ? req.user.id : idParam(b.id_usuario);
  const [[u]] = await db.query('SELECT 1 FROM usuarios WHERE id_usuario = ? AND id_departamento = ?', [idUsuario, req.user.depto]);
  if (!u) fail(400, 'El usuario no pertenece a tu departamento');
  const [r] = await db.query(
    'INSERT INTO sensores (codigo_sensor, id_departamento, id_usuario, tipo, estado) VALUES (?,?,?,?,?)',
    [codigo, req.user.depto, idUsuario, tipo, estado]);
  res.status(201).json({ id_sensor: r.insertId, codigo_sensor: codigo });
});

app.put('/sensores/:id', auth, soloAdmin, async (req, res) => {
  const id = idParam(req.params.id);
  const estado = oneOf(req.body?.estado, 'estado', ESTADOS_SENSOR);
  const [r] = await db.query(
    "UPDATE sensores SET estado = ?, fecha_baja = IF(? = 'ACTIVO', NULL, COALESCE(fecha_baja, NOW())) WHERE id_sensor = ? AND id_departamento = ?",
    [estado, estado, id, req.user.depto]);
  if (!r.affectedRows) fail(404, 'Sensor no encontrado');
  res.json({ id_sensor: id, estado });
});

// --- App: usuarios (los nuevos siempre son OPERADOR: solo hay un ADMIN por depto) ---
app.get('/usuarios', auth, async (req, res) => {
  const [rows] = await db.query(
    'SELECT id_usuario, nombre, email, rol, estado, telefono, rut FROM usuarios WHERE id_departamento = ? ORDER BY id_usuario',
    [req.user.depto]);
  res.json(rows);
});

app.post('/usuarios', auth, soloAdmin, async (req, res) => {
  const b = req.body ?? {};
  const [r] = await db.query(
    'INSERT INTO usuarios (id_departamento, nombre, email, password_hash, telefono, rut) VALUES (?,?,?,?,?,?)',
    [req.user.depto, str(b.nombre, 'nombre', 80), email(b.email), await hash(b.password),
      opt(b.telefono, 'telefono', 20), opt(b.rut, 'rut', 12)]);
  res.status(201).json({ id_usuario: r.insertId });
});

app.put('/usuarios/:id', auth, soloAdmin, async (req, res) => {
  const id = idParam(req.params.id);
  const b = req.body ?? {};
  const set = {};
  if (b.nombre !== undefined) set.nombre = str(b.nombre, 'nombre', 80);
  if (b.email !== undefined) set.email = email(b.email);
  if (b.telefono !== undefined) set.telefono = opt(b.telefono, 'telefono', 20);
  if (b.rut !== undefined) set.rut = opt(b.rut, 'rut', 12);
  if (b.estado !== undefined) set.estado = oneOf(b.estado, 'estado', ESTADOS_USUARIO);
  if (b.password !== undefined) set.password_hash = await hash(b.password);
  if (!Object.keys(set).length) fail(400, 'Nada que modificar');
  if (id === req.user.id && set.estado && set.estado !== 'ACTIVO') fail(400, 'No puedes desactivarte a ti mismo');
  const [r] = await db.query('UPDATE usuarios SET ? WHERE id_usuario = ? AND id_departamento = ?', [set, id, req.user.depto]);
  if (!r.affectedRows) fail(404, 'Usuario no encontrado');
  res.json({ id_usuario: id });
});

app.delete('/usuarios/:id', auth, soloAdmin, async (req, res) => {
  const id = idParam(req.params.id);
  if (id === req.user.id) fail(400, 'No puedes eliminarte a ti mismo');
  const [r] = await db.query('DELETE FROM usuarios WHERE id_usuario = ? AND id_departamento = ?', [id, req.user.depto]);
  if (!r.affectedRows) fail(404, 'Usuario no encontrado');
  res.status(204).end();
});

// ---------- errores ----------
app.use((_req, _res, next) => next(new HttpError(404, 'Ruta no encontrada')));
app.use((err, _req, res, _next) => {
  if (err.code === 'ER_DUP_ENTRY') return res.status(409).json({ error: 'Ya existe (email o código duplicado)' });
  if (err.type === 'entity.parse.failed') return res.status(400).json({ error: 'JSON inválido' });
  if (!err.status) console.error(err);
  res.status(err.status || 500).json({ error: err.status ? err.message : 'Error interno' });
});

// ---------- arranque / CLI ----------
// Primer admin (no hay endpoint público para esto):
//   ADMIN_PASS='...' node server.js crear-admin <torre> <numero> "<nombre>" <email>
async function crearAdmin([torre, numero, nombre, correo]) {
  const [d] = await db.query(
    'INSERT INTO departamentos (torre, numero) VALUES (?, ?) ON DUPLICATE KEY UPDATE id_departamento = LAST_INSERT_ID(id_departamento)',
    [str(torre, 'torre', 10), str(numero, 'numero', 10)]);
  const [u] = await db.query(
    "INSERT INTO usuarios (id_departamento, nombre, email, password_hash, rol) VALUES (?,?,?,?,'ADMIN')",
    [d.insertId, str(nombre, 'nombre', 80), email(correo), await hash(process.env.ADMIN_PASS)]);
  console.log(`Admin creado: id_usuario=${u.insertId}, id_departamento=${d.insertId}`);
}

if (process.argv[2] === 'crear-admin') {
  crearAdmin(process.argv.slice(3))
    .catch((e) => { console.error(e.message); process.exitCode = 1; })
    .finally(() => db.end());
} else {
  // Solo local: desde internet se entra por Caddy (HTTPS en 443, HTTP en 80 para el NodeMCU).
  app.listen(PORT, '127.0.0.1', () => console.log(`API IoT escuchando en 127.0.0.1:${PORT}`));
}
