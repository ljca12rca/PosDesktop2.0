-- Campo opcional: conserva todos los separados y datos de contacto existentes.
ALTER TABLE separados ADD COLUMN IF NOT EXISTS correo_cliente VARCHAR(120);
