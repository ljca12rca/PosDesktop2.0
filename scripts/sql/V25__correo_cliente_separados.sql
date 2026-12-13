-- Instalaciones manuales con Flyway deshabilitado: ejecutar antes de abrir la API actualizada.
ALTER TABLE separados ADD COLUMN IF NOT EXISTS correo_cliente VARCHAR(120);
