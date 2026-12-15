BEGIN;
-- Additive: never rewrites sales, fiscal configuration or numbering already installed.
CREATE TABLE IF NOT EXISTS fiscal_contingencias (
 id UUID PRIMARY KEY, environment VARCHAR(20) NOT NULL CHECK(environment IN ('PRUEBAS','PRODUCCION')),
 kind VARCHAR(20) NOT NULL CHECK(kind IN ('FACTURADOR','DIAN')), emisor_nit VARCHAR(15) NOT NULL,
 inicio TIMESTAMP NOT NULL, restablecido TIMESTAMP, reference VARCHAR(1000) NOT NULL,
 declaracion_pdf BYTEA, evidencia_hash VARCHAR(64), version BIGINT NOT NULL DEFAULT 0,
 CHECK(restablecido IS NULL OR restablecido>=inicio),
 CHECK(kind<>'FACTURADOR' OR declaracion_pdf IS NOT NULL)
);
CREATE UNIQUE INDEX IF NOT EXISTS fiscal_contingencia_activa ON fiscal_contingencias(environment,emisor_nit) WHERE restablecido IS NULL;
CREATE TABLE IF NOT EXISTS fiscal_contingencia_documentos (
 documento_id UUID PRIMARY KEY REFERENCES documentos_fiscales(id),
 contingencia_id UUID NOT NULL REFERENCES fiscal_contingencias(id), venta_id UUID NOT NULL REFERENCES ventas(id),
 code VARCHAR(2) NOT NULL CHECK(code IN ('03','04')), number VARCHAR(80) NOT NULL,
 fecha_original TIMESTAMP NOT NULL, origen_documento_id UUID REFERENCES documentos_fiscales(id),
 papel_hash VARCHAR(64), papel_pdf BYTEA, solicitud_id UUID UNIQUE, solicitud_hash VARCHAR(64),
 UNIQUE(contingencia_id,venta_id), CHECK((code='03' AND solicitud_id IS NOT NULL) OR (code='04' AND origen_documento_id IS NOT NULL))
);
CREATE TABLE IF NOT EXISTS fiscal_flujo_configuracion (
 id BIGINT PRIMARY KEY CHECK(id=1), datos_json TEXT, version BIGINT NOT NULL DEFAULT 0
);
INSERT INTO fiscal_flujo_configuracion(id) VALUES(1) ON CONFLICT DO NOTHING;
CREATE TABLE IF NOT EXISTS fiscal_flujos (
 id UUID PRIMARY KEY, clave VARCHAR(180) NOT NULL UNIQUE, kind VARCHAR(12) NOT NULL CHECK(kind IN ('VENTA','AJUSTE','CONTINGENCIA')),
 referencia_id UUID NOT NULL, venta_id UUID NOT NULL REFERENCES ventas(id), cliente_id UUID REFERENCES clientes_electronicos(id),
 environment VARCHAR(20) NOT NULL CHECK(environment IN ('PRUEBAS','PRODUCCION')),
 mode VARCHAR(20) NOT NULL CHECK(mode IN ('SIMULACION','HABILITACION','PRODUCCION')),
 emisor_identidad VARCHAR(100) NOT NULL, paper VARCHAR(10) NOT NULL CHECK(paper IN ('A4','MM80','MM58')),
 recipient VARCHAR(254), correo_solicitado BOOLEAN NOT NULL, correo_solicitud_id UUID NOT NULL,
 origen_documento_id UUID REFERENCES documentos_fiscales(id), firmado_documento_id UUID REFERENCES documentos_fiscales(id), envio_id UUID REFERENCES dian_envios(id),
 phase VARCHAR(24) NOT NULL CHECK(phase IN ('RESERVAR','FIRMAR','PREPARAR','ENVIAR','CONSULTAR','ENTREGAR')),
 state VARCHAR(30) NOT NULL CHECK(state IN ('PENDIENTE','EN_CURSO','BLOQUEADO','RECHAZADO','ESPERA_RESTABLECIMIENTO','REVISAR_CORREO','COMPLETO','SIMULACION_COMPLETA')),
 message VARCHAR(1000) NOT NULL, propietario UUID, ocupado_hasta TIMESTAMP, actualizado_en TIMESTAMP NOT NULL,
 version BIGINT NOT NULL DEFAULT 0, CHECK(NOT correo_solicitado OR recipient IS NOT NULL)
);
CREATE INDEX IF NOT EXISTS fiscal_flujos_actualizado ON fiscal_flujos(actualizado_en DESC);
CREATE OR REPLACE FUNCTION proteger_contingencia() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Conserve la declaracion de contingencia.'; END IF;
 IF (NEW.id,NEW.environment,NEW.kind,NEW.emisor_nit,NEW.inicio,NEW.reference,NEW.declaracion_pdf,NEW.evidencia_hash)
 IS DISTINCT FROM (OLD.id,OLD.environment,OLD.kind,OLD.emisor_nit,OLD.inicio,OLD.reference,OLD.declaracion_pdf,OLD.evidencia_hash)
 OR (OLD.restablecido IS NOT NULL AND NEW.restablecido IS DISTINCT FROM OLD.restablecido)
 THEN RAISE EXCEPTION 'La evidencia y el restablecimiento declarado son inmutables.'; END IF;
 RETURN NEW;
END; $$;
DROP TRIGGER IF EXISTS fiscal_contingencia_inmutable ON fiscal_contingencias;
CREATE TRIGGER fiscal_contingencia_inmutable BEFORE UPDATE OR DELETE ON fiscal_contingencias FOR EACH ROW EXECUTE FUNCTION proteger_contingencia();
DROP TRIGGER IF EXISTS fiscal_transcripcion_inmutable ON fiscal_contingencia_documentos;
CREATE TRIGGER fiscal_transcripcion_inmutable BEFORE UPDATE OR DELETE ON fiscal_contingencia_documentos FOR EACH ROW EXECUTE FUNCTION proteger_evidencia_fiscal();
CREATE OR REPLACE FUNCTION proteger_flujo_fiscal() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Conserve el seguimiento fiscal.'; END IF;
 IF (NEW.id,NEW.clave,NEW.kind,NEW.referencia_id,NEW.venta_id,NEW.cliente_id,NEW.environment,NEW.mode,NEW.emisor_identidad,NEW.paper,NEW.recipient,NEW.correo_solicitado,NEW.correo_solicitud_id)
 IS DISTINCT FROM (OLD.id,OLD.clave,OLD.kind,OLD.referencia_id,OLD.venta_id,OLD.cliente_id,OLD.environment,OLD.mode,OLD.emisor_identidad,OLD.paper,OLD.recipient,OLD.correo_solicitado,OLD.correo_solicitud_id)
 THEN RAISE EXCEPTION 'El seguimiento conserva su identidad y destinatario originales.'; END IF;
 RETURN NEW;
END; $$;
DROP TRIGGER IF EXISTS fiscal_flujo_identidad ON fiscal_flujos;
CREATE TRIGGER fiscal_flujo_identidad BEFORE UPDATE OR DELETE ON fiscal_flujos FOR EACH ROW EXECUTE FUNCTION proteger_flujo_fiscal();
ALTER TABLE dian_envios ADD COLUMN IF NOT EXISTS codigo_tipo VARCHAR(2) NOT NULL DEFAULT '01';
-- Backfill old note packets before extending their immutable identity.
ALTER TABLE dian_envios DISABLE TRIGGER dian_paquete_inmutable;
UPDATE dian_envios SET codigo_tipo=CASE tipo_xml WHEN 'CreditNote' THEN '91' WHEN 'DebitNote' THEN '92' ELSE codigo_tipo END WHERE codigo_tipo='01';
ALTER TABLE dian_envios ENABLE TRIGGER dian_paquete_inmutable;
ALTER TABLE dian_envios DROP CONSTRAINT IF EXISTS dian_envios_codigo_tipo_check;
ALTER TABLE dian_envios ADD CONSTRAINT dian_envios_codigo_tipo_check CHECK(codigo_tipo IN ('01','03','04','91','92'));
ALTER TABLE dian_envios DROP CONSTRAINT IF EXISTS dian_envios_ambiente_check;
ALTER TABLE dian_envios ADD CONSTRAINT dian_envios_ambiente_check CHECK(ambiente IN ('PRUEBAS','PRODUCCION') AND
 (modo<>'HABILITACION' OR ambiente='PRUEBAS') AND (modo<>'PRODUCCION' OR ambiente='PRODUCCION') AND
 (ambiente<>'PRUEBAS' OR test_set_id IS NOT NULL OR codigo_tipo IN ('03','04')));
CREATE OR REPLACE FUNCTION proteger_paquete_dian() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Conserve los paquetes DIAN y su trazabilidad.'; END IF;
 IF (NEW.id,NEW.documento_id,NEW.origen_documento_id,NEW.clave_logica,NEW.modo,NEW.ambiente,NEW.emisor_nit,NEW.numero,NEW.tipo_xml,NEW.codigo_tipo,NEW.cufe_cude,NEW.test_set_id,NEW.archivo_zip,NEW.archivo_xml,NEW.contenido_zip,NEW.huella_zip,NEW.certificado_huella,NEW.alcance_firma,NEW.creado_en)
 IS DISTINCT FROM (OLD.id,OLD.documento_id,OLD.origen_documento_id,OLD.clave_logica,OLD.modo,OLD.ambiente,OLD.emisor_nit,OLD.numero,OLD.tipo_xml,OLD.codigo_tipo,OLD.cufe_cude,OLD.test_set_id,OLD.archivo_zip,OLD.archivo_xml,OLD.contenido_zip,OLD.huella_zip,OLD.certificado_huella,OLD.alcance_firma,OLD.creado_en)
 THEN RAISE EXCEPTION 'El paquete DIAN y su destino son inmutables.'; END IF;
 RETURN NEW;
END; $$;

COMMIT;
