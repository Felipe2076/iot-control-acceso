-- Esquema BD condominio (Evaluación 3/4 - Aplicaciones Móviles para IoT)
-- Ejecutar como root de MySQL en la EC2: sudo mysql < schema.sql
USE condominio;

CREATE TABLE IF NOT EXISTS departamentos (
  id_departamento INT AUTO_INCREMENT PRIMARY KEY,
  numero          VARCHAR(10)  NOT NULL,
  torre           VARCHAR(10)  NOT NULL,
  condominio      VARCHAR(80)  NULL,
  piso            TINYINT      NULL,
  UNIQUE KEY uq_depto (torre, numero)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS usuarios (
  id_usuario      INT AUTO_INCREMENT PRIMARY KEY,
  id_departamento INT          NOT NULL,
  nombre          VARCHAR(80)  NOT NULL,
  email           VARCHAR(120) NOT NULL UNIQUE,
  password_hash   VARCHAR(255) NOT NULL,          -- bcrypt, nunca texto plano
  rol             ENUM('ADMIN','OPERADOR') NOT NULL DEFAULT 'OPERADOR',
  estado          ENUM('ACTIVO','INACTIVO','BLOQUEADO') NOT NULL DEFAULT 'ACTIVO',
  telefono        VARCHAR(20)  NULL,
  rut             VARCHAR(12)  NULL,
  -- Exactamente un ADMIN por departamento: la columna vale el depto solo si es ADMIN, y es UNIQUE.
  admin_depto     INT GENERATED ALWAYS AS (IF(rol = 'ADMIN', id_departamento, NULL)) STORED,
  UNIQUE KEY uq_un_admin_por_depto (admin_depto),
  FOREIGN KEY (id_departamento) REFERENCES departamentos(id_departamento)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS sensores (
  id_sensor       INT AUTO_INCREMENT PRIMARY KEY,
  codigo_sensor   VARCHAR(32)  NOT NULL UNIQUE,     -- UID de la tarjeta/llavero RFID, ej. "A3:1F:09:7C"
  id_departamento INT          NOT NULL,
  id_usuario      INT          NOT NULL,            -- residente dueño del sensor
  tipo            ENUM('LLAVERO','TARJETA') NOT NULL,
  estado          ENUM('ACTIVO','INACTIVO','PERDIDO','BLOQUEADO') NOT NULL DEFAULT 'ACTIVO',
  fecha_alta      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  fecha_baja      DATETIME     NULL,
  FOREIGN KEY (id_departamento) REFERENCES departamentos(id_departamento),
  FOREIGN KEY (id_usuario)      REFERENCES usuarios(id_usuario) ON DELETE CASCADE  -- si se elimina el residente, se van sus sensores
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS eventos_acceso (
  id_evento     BIGINT AUTO_INCREMENT PRIMARY KEY,
  id_sensor     INT          NULL,                  -- NULL en aperturas manuales o UID desconocido
  id_usuario    INT          NULL,                  -- quién abrió desde la app, o dueño del sensor
  codigo_leido  VARCHAR(32)  NULL,                  -- UID tal como lo leyó el NodeMCU (sirve para tarjetas no registradas)
  tipo_evento   ENUM('ACCESO_VALIDO','ACCESO_RECHAZADO','APERTURA_MANUAL','CIERRE_MANUAL') NOT NULL,
  resultado     ENUM('PERMITIDO','DENEGADO') NOT NULL,
  fecha_hora    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  KEY ix_fecha (fecha_hora),
  -- el historial se conserva aunque se borre el usuario o sensor (queda codigo_leido)
  FOREIGN KEY (id_sensor)  REFERENCES sensores(id_sensor)  ON DELETE SET NULL,
  FOREIGN KEY (id_usuario) REFERENCES usuarios(id_usuario) ON DELETE SET NULL
) ENGINE=InnoDB;

-- Una sola fila: la app escribe el comando y el NodeMCU lo lee (polling) y lo marca como NINGUNO.
CREATE TABLE IF NOT EXISTS barrera (
  id            TINYINT PRIMARY KEY DEFAULT 1,
  estado        ENUM('ABIERTA','CERRADA') NOT NULL DEFAULT 'CERRADA',
  comando       ENUM('NINGUNO','ABRIR','CERRAR') NOT NULL DEFAULT 'NINGUNO',
  actualizado   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  CHECK (id = 1)
) ENGINE=InnoDB;

INSERT IGNORE INTO barrera (id) VALUES (1);
