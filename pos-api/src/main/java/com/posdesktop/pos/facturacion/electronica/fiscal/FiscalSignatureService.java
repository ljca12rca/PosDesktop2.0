package com.posdesktop.pos.facturacion.electronica.fiscal;

import com.posdesktop.pos.invoicing.infrastructure.signature.*;
import com.posdesktop.pos.modelo.relacional.*;
import com.posdesktop.pos.repositorio.relacional.*;
import com.posdesktop.pos.shared.exception.ResourceNotFoundException;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Evidencia local adicional e inmutable: no reserva numeros, no emite y no llama a proveedores. */
@Service
public class FiscalSignatureService {
    public static final String FORMAT="DIAN_SIGNED_LOCAL_V1";
    private final FiscalDocumentRepository documents;
    private final FiscalEventRepository events;
    private final DianSettingsRepository settings;
    private final FiscalSecretVault vault;
    private final FiscalJson json;
    private final DianNumberReservationRepository reservations;
    private com.posdesktop.pos.facturacion.electronica.certificates.FiscalCertificateTrustService trust;
    private com.posdesktop.pos.facturacion.electronica.certificates.FiscalSignedEvidenceStore evidenceStore;
    private DianTransportSettingsRepository transportSettings;
    @org.springframework.beans.factory.annotation.Autowired
    public void certificatePolicy(com.posdesktop.pos.facturacion.electronica.certificates.FiscalCertificateTrustService trust,com.posdesktop.pos.facturacion.electronica.certificates.FiscalSignedEvidenceStore evidenceStore,DianTransportSettingsRepository transportSettings){this.trust=trust;this.evidenceStore=evidenceStore;this.transportSettings=transportSettings;}
    private final DianXadesSignature signer=new DianXadesSignature();
    public FiscalSignatureService(FiscalDocumentRepository documents,FiscalEventRepository events,DianSettingsRepository settings,FiscalSecretVault vault,FiscalJson json){
        this(documents,events,settings,vault,json,null);
    }
    @org.springframework.beans.factory.annotation.Autowired
    public FiscalSignatureService(FiscalDocumentRepository documents,FiscalEventRepository events,DianSettingsRepository settings,FiscalSecretVault vault,FiscalJson json,DianNumberReservationRepository reservations){
        this.documents=documents;this.events=events;this.settings=settings;this.vault=vault;this.json=json;
        this.reservations=reservations;
    }
    public record SignedSnapshot(int schemaVersion,UUID sourceDocumentId,String sourceHash,String sourceSnapshot,
            String certificateSha256,String verificationScope,UUID trustCheckId) {
        public SignedSnapshot(int schemaVersion,UUID sourceDocumentId,String sourceHash,String sourceSnapshot,String certificateSha256,String verificationScope){this(schemaVersion,sourceDocumentId,sourceHash,sourceSnapshot,certificateSha256,verificationScope,null);}
    }
    public record Result(UUID id,String number,String state,boolean signatureValid,boolean trustVerified,boolean readyToTransmit) { }
    public Result sign(UUID id) {
        var source=document(id);
        if(!"DIAN_DIRECT".equals(source.getProveedor())||!"BORRADOR".equals(source.getProposito())||!Set.of("DIAN_INVOICE_V1","DIAN_CREDIT_NOTE_V1","DIAN_DEBIT_NOTE_V1","DIAN_TRANSCRIPTION_V1","DIAN_CONTINGENCY_V1").contains(source.getFormato()))
            throw new IllegalArgumentException("Selecciona un borrador DIAN sin firma.");
        if(!Set.of("PRUEBAS","PRODUCCION").contains(source.getAmbiente()))throw new IllegalArgumentException("Ambiente fiscal inválido.");
        if("PRODUCCION".equals(source.getAmbiente())&&(reservations==null||!reservations.isCurrentProductionDocument(id)))throw new IllegalArgumentException("La firma de producción requiere un número reservado para emisión; no firmes una previsualización.");
        checkHash(source);
        var row=settings.findById(source.getAmbiente()).orElseThrow();
        var secrets=vault.decrypt(row.getSecretosCifrados(),source.getAmbiente());
        if(secrets.certificateBase64()==null||secrets.certificatePassword()==null)
            throw new IllegalArgumentException("Carga el certificado .p12 y su contraseña en Configuración electrónica, ambiente "+source.getAmbiente()+".");
        byte[] bytes=null;char[] password=secrets.certificatePassword().toCharArray();
        String xml;Instant now=Instant.now();com.posdesktop.pos.facturacion.electronica.certificates.FiscalCertificateTrustService.Report proof=null;
        try {
            bytes=Base64.getDecoder().decode(secrets.certificateBase64());
            var material=Pkcs12SigningKey.load(bytes,password,now);
            boolean real=transportSettings!=null&&!"SIMULACION".equals(transportSettings.findById(1L).orElseThrow().getMode());
            if(real){if(trust==null)throw new IllegalArgumentException("El validador de confianza no está disponible.");proof=trust.require(material.chain(),source.getAmbiente(),source.getCuenta());}
            xml=signer.sign(source.getXml(),material,Instant.now());
        } finally {if(bytes!=null)Arrays.fill(bytes,(byte)0);Arrays.fill(password,'\0');}
        var validation=signer.verify(xml,now);
        if(!validation.valid())throw new IllegalArgumentException("La firma no supero la validacion local.");
        String snapshot=json.write(new SignedSnapshot(1,source.getId(),source.getHuella(),source.getSnapshotJson(),validation.certificateSha256(),proof==null?"LOCAL_CRYPTOGRAPHIC_ONLY":CertificateTrust.VERIFIED,proof==null?null:proof.id()));
        var pending=new FiscalDocumentRecord(source.getVentaId(),source.getClienteId(),"BORRADOR","DIAN_DIRECT",source.getAmbiente(),
                source.getCuenta(),source.getNumero(),FORMAT,snapshot,xml,json.hash(snapshot+"\n"+xml),source.getClienteNombre(),source.getTotal());
        if(evidenceStore!=null){var signed=evidenceStore.save(source,pending,proof!=null);return new Result(signed.getId(),signed.getNumero(),proof==null?"FIRMADO_LOCAL":"FIRMADO_VERIFICADO",true,proof!=null,proof!=null);}
        var signed=documents.saveAndFlush(pending);
        events.save(new FiscalEvent(source.getId(),"COPIA_FIRMADA_LOCAL", "Evidencia firmada: "+signed.getId()+". El borrador original se conserva."));
        events.save(new FiscalEvent(signed.getId(),"FIRMA_LOCAL_VALIDADA","Integridad XAdES verificada. Sin verificacion de confianza ONAC o revocacion; sin envio ni aceptacion DIAN."));
        return new Result(signed.getId(),signed.getNumero(),"FIRMADO_LOCAL",true,false,false);
    }
    @Transactional(readOnly=true)
    public DianXadesSignature.Validation verify(UUID id) {
        var document=document(id);
        if(!FORMAT.equals(document.getFormato()))throw new IllegalArgumentException("Selecciona una evidencia con firma local.");
        checkHash(document);return signer.verify(document.getXml(),Instant.now());
    }
    private FiscalDocumentRecord document(UUID id){return documents.findById(id).orElseThrow(()->new ResourceNotFoundException("No existe el documento fiscal."));}
    private void checkHash(FiscalDocumentRecord doc){if(doc.getXml()==null||!json.hash(doc.getSnapshotJson()+"\n"+doc.getXml()).equals(doc.getHuella()))throw new IllegalArgumentException("La evidencia fiscal no coincide con su huella de integridad.");}
}
