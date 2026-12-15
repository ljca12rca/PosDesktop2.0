package com.posdesktop.pos.facturacion.electronica.certificates;
import com.posdesktop.pos.modelo.relacional.*;
import com.posdesktop.pos.repositorio.relacional.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
public class FiscalSignedEvidenceStore {
 private final FiscalDocumentRepository documents;private final FiscalEventRepository events;
 public FiscalSignedEvidenceStore(FiscalDocumentRepository documents,FiscalEventRepository events){this.documents=documents;this.events=events;}
 @Transactional public FiscalDocumentRecord save(FiscalDocumentRecord source,FiscalDocumentRecord signed,boolean trusted){var saved=documents.saveAndFlush(signed);events.save(new FiscalEvent(source.getId(),trusted?"COPIA_FIRMADA_VERIFICADA":"COPIA_FIRMADA_LOCAL","Evidencia firmada: "+saved.getId()+". El original se conserva."));events.save(new FiscalEvent(saved.getId(),trusted?"CERTIFICADO_VALIDADO":"FIRMA_LOCAL_VALIDADA",trusted?"Cadena PKIX, identidad y revocación verificadas con la política CA aprobada. Sin envío ni aceptación DIAN.":"Integridad local verificada. No acredita confianza ni aceptación DIAN."));return saved;}
}
