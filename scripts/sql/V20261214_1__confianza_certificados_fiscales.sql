BEGIN;
-- No authorities are trusted automatically. Existing certificates remain available for simulation.
CREATE TABLE IF NOT EXISTS fiscal_confianza_configuracion (
 ambiente VARCHAR(20) PRIMARY KEY CHECK(ambiente IN ('PRUEBAS','PRODUCCION')),
 datos_json TEXT, version BIGINT NOT NULL DEFAULT 0
);
INSERT INTO fiscal_confianza_configuracion(ambiente,version) VALUES('PRUEBAS',0),('PRODUCCION',0) ON CONFLICT DO NOTHING;
CREATE TABLE IF NOT EXISTS fiscal_certificado_validaciones (
 id UUID PRIMARY KEY, ambiente VARCHAR(20) NOT NULL REFERENCES fiscal_confianza_configuracion(ambiente),
 certificado_huella VARCHAR(64), emisor_nit VARCHAR(15) NOT NULL, configuracion_version BIGINT NOT NULL,
 verificado_en TIMESTAMP WITH TIME ZONE NOT NULL, vigente_hasta TIMESTAMP WITH TIME ZONE,
 aprobado BOOLEAN NOT NULL, informe_json TEXT NOT NULL,
 CHECK(NOT aprobado OR (certificado_huella IS NOT NULL AND vigente_hasta>verificado_en))
);
CREATE INDEX IF NOT EXISTS fiscal_validaciones_certificado ON fiscal_certificado_validaciones(certificado_huella,verificado_en DESC);
DROP TRIGGER IF EXISTS fiscal_validacion_inmutable ON fiscal_certificado_validaciones;
CREATE TRIGGER fiscal_validacion_inmutable BEFORE UPDATE OR DELETE ON fiscal_certificado_validaciones FOR EACH ROW EXECUTE FUNCTION proteger_evidencia_fiscal();

COMMIT;
