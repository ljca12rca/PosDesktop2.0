package com.posdesktop.pos.facturacion.electronica.certificates;
import com.posdesktop.pos.facturacion.electronica.fiscal.*;
import com.posdesktop.pos.invoicing.infrastructure.signature.CertificateTrust;
import com.posdesktop.pos.repositorio.relacional.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;
import java.net.URI;
@Service
public class FiscalTrustSettingsService {
 private final FiscalTrustSettingsRepository repository;private final FiscalJson json;
 public FiscalTrustSettingsService(FiscalTrustSettingsRepository repository,FiscalJson json){this.repository=repository;this.json=json;}
 public record Configuration(String authority,String rootBase64,String issuerBase64,String rootSha256,String issuerSha256,String onacReference,LocalDate accreditationUntil,String identityOid,String identityPrefix,String identityFormat,Set<String> revocationHosts){}
 public record Settings(Configuration configuration,long version){}
 public record Save(Configuration configuration,long version,boolean accreditationReviewed){}
 @Transactional(readOnly=true) public Settings get(String env){var row=repository.findById(FiscalSettingsService.environment(env)).orElseThrow();return new Settings(row.getData()==null?null:json.read(row.getData(),Configuration.class),row.getVersion());}
 @Transactional public Settings save(String env,Save request){env=FiscalSettingsService.environment(env);if(request==null||request.configuration()==null||!request.accreditationReviewed())throw new IllegalArgumentException("Confirma la acreditación ECD y las huellas contra sus fuentes oficiales antes de guardar.");var c=request.configuration();validate(c);
  var row=repository.lock(env).orElseThrow();if(row.getVersion()!=request.version())throw new FiscalConflictException("La confianza cambió. Recarga antes de guardar.");row.setData(json.write(c));repository.saveAndFlush(row);return new Settings(c,row.getVersion());
 }
 public static void validate(Configuration c){try{
  if(c.authority()==null||c.authority().isBlank()||c.authority().length()>200||c.rootBase64()==null||c.issuerBase64()==null||c.rootBase64().length()>100_000||c.issuerBase64().length()>100_000)throw new IllegalArgumentException("Completa la entidad y los certificados públicos raíz y emisor.");
  var root=CertificateTrust.certificate(Base64.getDecoder().decode(c.rootBase64()));var issuer=CertificateTrust.certificate(Base64.getDecoder().decode(c.issuerBase64()));
  if(root.getBasicConstraints()<0||issuer.getBasicConstraints()<0||!CertificateTrust.hash(root).equalsIgnoreCase(c.rootSha256())||!CertificateTrust.hash(issuer).equalsIgnoreCase(c.issuerSha256()))throw new IllegalArgumentException("Las huellas SHA-256 deben corresponder a los certificados CA seleccionados.");root.checkValidity();issuer.checkValidity();root.verify(root.getPublicKey());if(!root.getSubjectX500Principal().equals(root.getIssuerX500Principal()))throw new IllegalArgumentException("Selecciona una raíz autofirmada.");
  var uri=URI.create(c.onacReference());if(!"https".equals(uri.getScheme())||uri.getUserInfo()!=null||!Set.of("onac.org.co","www.onac.org.co").contains(uri.getHost()))throw new IllegalArgumentException("Registra la referencia oficial ONAC que acredita la ECD y su alcance.");
  var today=LocalDate.now(ZoneId.of("America/Bogota"));if(c.accreditationUntil()==null||c.accreditationUntil().isBefore(today)||c.accreditationUntil().isAfter(today.plusYears(1)))throw new IllegalArgumentException("La revisión de acreditación debe vencer entre hoy y un año, sin superar su vigencia oficial.");
  new org.bouncycastle.asn1.ASN1ObjectIdentifier(c.identityOid());if(!Set.of("PLAIN","HYPHEN_DV","COMPACT_DV").contains(c.identityFormat())||c.identityPrefix()==null||c.identityPrefix().length()>30)throw new IllegalArgumentException("Configura OID y formato de identificación según el perfil publicado de la ECD.");
  if(c.revocationHosts()==null||c.revocationHosts().isEmpty()||c.revocationHosts().size()>12)throw new IllegalArgumentException("Registra los dominios CRL/OCSP oficiales de la certificadora.");for(var host:c.revocationHosts())if(!host.equals(host.toLowerCase(Locale.ROOT))||host.length()>253||!host.matches("[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)+")||host.endsWith(".local")||host.matches("[0-9.]+"))throw new IllegalArgumentException("Usa dominios exactos en minúsculas, sin comodines, URL ni direcciones privadas.");
 }catch(IllegalArgumentException e){throw e;}catch(Exception e){throw new IllegalArgumentException("Revisa la cadena CA, su vigencia, huellas y referencia de acreditación.");}}
}
