BEGIN;

-- Additive. Existing sales/customers remain unclassified: never infer tax treatment from zero amounts.
ALTER TABLE detalle_venta ADD COLUMN IF NOT EXISTS tributos_json TEXT;
ALTER TABLE clientes_electronicos ADD COLUMN IF NOT EXISTS responsabilidades_fiscales VARCHAR(250);
ALTER TABLE clientes_electronicos ADD COLUMN IF NOT EXISTS regimen_tributario VARCHAR(4);
CREATE TABLE IF NOT EXISTS dian_numeracion (
    id VARCHAR(180) PRIMARY KEY,
    siguiente BIGINT NOT NULL CHECK(siguiente>0),
    version BIGINT NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS dian_reservas (
    id VARCHAR(80) PRIMARY KEY,
    contexto VARCHAR(180) NOT NULL REFERENCES dian_numeracion(id),
    numero BIGINT NOT NULL CHECK(numero>0),
    documento_id UUID NOT NULL REFERENCES documentos_fiscales(id),
    UNIQUE(contexto,numero)
);
CREATE INDEX IF NOT EXISTS idx_dian_reservas_documento ON dian_reservas(documento_id);
CREATE OR REPLACE FUNCTION proteger_numeracion_dian() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='DELETE' THEN RAISE EXCEPTION 'No elimine numeraciones fiscales.'; END IF;
    IF NEW.id<>OLD.id OR NEW.siguiente<OLD.siguiente THEN RAISE EXCEPTION 'No retroceda ni cambie una numeracion fiscal.'; END IF;
    RETURN NEW;
END; $$;
DROP TRIGGER IF EXISTS dian_numeracion_monotona ON dian_numeracion;
CREATE TRIGGER dian_numeracion_monotona BEFORE UPDATE OR DELETE ON dian_numeracion FOR EACH ROW EXECUTE FUNCTION proteger_numeracion_dian();
DROP TRIGGER IF EXISTS dian_reserva_inmutable ON dian_reservas;
CREATE TRIGGER dian_reserva_inmutable BEFORE UPDATE OR DELETE ON dian_reservas FOR EACH ROW EXECUTE FUNCTION proteger_evidencia_fiscal();
ALTER TABLE dian_envios ALTER COLUMN test_set_id DROP NOT NULL;
ALTER TABLE dian_envios DROP CONSTRAINT IF EXISTS dian_envios_modo_check;
ALTER TABLE dian_envios DROP CONSTRAINT IF EXISTS dian_envios_ambiente_check;
ALTER TABLE dian_transporte_configuracion DROP CONSTRAINT IF EXISTS dian_transporte_configuracion_modo_check;
ALTER TABLE dian_envios ADD CONSTRAINT dian_envios_modo_check CHECK(modo IN ('SIMULACION','HABILITACION','PRODUCCION'));
ALTER TABLE dian_envios ADD CONSTRAINT dian_envios_ambiente_check CHECK(ambiente IN ('PRUEBAS','PRODUCCION') AND
    (modo<>'HABILITACION' OR ambiente='PRUEBAS') AND (modo<>'PRODUCCION' OR ambiente='PRODUCCION') AND
    (ambiente<>'PRUEBAS' OR test_set_id IS NOT NULL));
ALTER TABLE dian_transporte_configuracion ADD CONSTRAINT dian_transporte_configuracion_modo_check CHECK(modo IN ('SIMULACION','HABILITACION','PRODUCCION'));
ALTER TABLE facturacion_operaciones DROP CONSTRAINT IF EXISTS facturacion_operaciones_estado_check;
ALTER TABLE facturacion_operaciones ADD CONSTRAINT facturacion_operaciones_estado_check CHECK(estado IN ('EN_CURSO','CONFIRMADO','INCIERTO','ERROR_SEGURO','RESERVADO'));

COMMIT;
