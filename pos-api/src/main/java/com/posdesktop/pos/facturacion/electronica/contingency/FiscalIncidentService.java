package com.posdesktop.pos.facturacion.electronica.contingency;

import com.posdesktop.pos.facturacion.electronica.fiscal.*;
import com.posdesktop.pos.modelo.relacional.FiscalIncident;
import com.posdesktop.pos.repositorio.relacional.*;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FiscalIncidentService {
    private final FiscalIncidentRepository incidents;private final DianSettingsRepository settings;private final FiscalJson json;
    public FiscalIncidentService(FiscalIncidentRepository incidents,DianSettingsRepository settings,FiscalJson json){this.incidents=incidents;this.settings=settings;this.json=json;}
    public record Declare(UUID requestId,String environment,String kind,LocalDateTime startedAt,String reference,String declarationPdf) { @Override public String toString(){return "DeclareIncident[evidence=REDACTED]";} }
    public record Restore(long version,LocalDateTime restoredAt) { }
    public record Summary(UUID id,String environment,String kind,String issuerNit,LocalDateTime startedAt,LocalDateTime restoredAt,LocalDateTime deadline,LocalDateTime nextCheck,String reference,String evidenceHash,long version) { }
    public static LocalDateTime now(){return LocalDateTime.now(ZoneId.of("America/Bogota"));}
    @Transactional public Summary declare(Declare r){
        String env=FiscalSettingsService.environment(r.environment());
        if(r.requestId()==null||!Set.of("FACTURADOR","DIAN").contains(Objects.toString(r.kind(),""))||r.startedAt()==null||r.startedAt().isAfter(now())||r.reference()==null||r.reference().isBlank()||r.reference().length()>1000)throw new IllegalArgumentException("Completa tipo, inicio real y referencia de la evidencia.");
        var row=settings.lockSettings(env).orElseThrow();if(row.getDatosJson()==null)throw new IllegalArgumentException("Configura primero el emisor DIAN.");var config=json.read(row.getDatosJson(),DianConfiguration.class);
        byte[] proof=pdf(r.declarationPdf());
        if("FACTURADOR".equals(r.kind())&&proof==null)throw new IllegalArgumentException("Adjunta la declaración PDF firmada por el representante legal. Conserva también el soporte de su comunicación a DIAN.");
        if("DIAN".equals(r.kind())&&proof==null&&!officialReference(r.reference()))throw new IllegalArgumentException("Registra el enlace del aviso oficial DIAN o adjunta su evidencia PDF. Un timeout no declara contingencia.");
        var previous=incidents.findById(r.requestId());if(previous.isPresent()){var old=previous.get();if(!old.getEnvironment().equals(env)||!old.getKind().equals(r.kind())||!old.getStartedAt().equals(r.startedAt())||!old.getReference().equals(r.reference())||!Objects.equals(old.getEvidenceHash(),proof==null?null:hash(proof)))throw new FiscalConflictException("La declaración ya existe con otros datos.");return summary(old);}
        if(incidents.findFirstByEnvironmentAndIssuerNitAndRestoredAtIsNull(env,config.issuer().identification()).isPresent())throw new FiscalConflictException("Ya existe una contingencia abierta para este emisor y ambiente.");
        return summary(incidents.saveAndFlush(new FiscalIncident(r.requestId(),env,r.kind(),config.issuer().identification(),r.startedAt(),r.reference().trim(),proof,proof==null?null:hash(proof))));
    }
    @Transactional public Summary restore(UUID id,Restore r){var old=incidents.lock(id).orElseThrow(()->new IllegalArgumentException("No existe la contingencia."));
        if(r==null||r.restoredAt()==null||r.restoredAt().isBefore(old.getStartedAt())||r.restoredAt().isAfter(now()))throw new IllegalArgumentException("El restablecimiento debe estar entre el inicio y la fecha actual.");
        if(old.getRestoredAt()!=null){if(!old.getRestoredAt().equals(r.restoredAt()))throw new FiscalConflictException("El restablecimiento ya está registrado y se conserva como evidencia.");return summary(old);}
        if(old.getVersion()!=r.version())throw new FiscalConflictException("La contingencia cambió. Recarga.");old.restore(r.restoredAt());return summary(incidents.saveAndFlush(old));}
    @Transactional(readOnly=true) public List<Summary> history(){return incidents.findTop100ByOrderByStartedAtDesc().stream().map(this::summary).toList();}
    @Transactional(readOnly=true) public Optional<FiscalIncident> active(String env,String nit){return incidents.findFirstByEnvironmentAndIssuerNitAndRestoredAtIsNull(env,nit);}
    public Summary summary(FiscalIncident i){return new Summary(i.getId(),i.getEnvironment(),i.getKind(),i.getIssuerNit(),i.getStartedAt(),i.getRestoredAt(),i.deadline(),i.getRestoredAt()==null?i.getStartedAt().plusMinutes(30):null,i.getReference(),i.getEvidenceHash(),i.getVersion());}
    public static byte[] pdf(String encoded){if(encoded==null||encoded.isBlank())return null;if(encoded.length()>2_800_000)throw new IllegalArgumentException("El PDF de evidencia no puede superar 2 MB.");try{byte[] bytes=Base64.getDecoder().decode(encoded);if(bytes.length>2_000_000)throw new IllegalArgumentException();try(var doc=org.apache.pdfbox.Loader.loadPDF(bytes)){if(doc.isEncrypted()||doc.getNumberOfPages()<1)throw new IllegalArgumentException();}return bytes;}catch(Exception e){throw new IllegalArgumentException("Adjunta un PDF legible, sin contraseña y de máximo 2 MB.");}}
    public static String hash(byte[] bytes){try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));}catch(Exception e){throw new IllegalStateException(e);}}
    private static boolean officialReference(String value){try{var uri=java.net.URI.create(value);String host=uri.getHost();return "https".equals(uri.getScheme())&&uri.getUserInfo()==null&&host!=null&&(host.equals("dian.gov.co")||host.endsWith(".dian.gov.co"));}catch(Exception e){return false;}}
}
