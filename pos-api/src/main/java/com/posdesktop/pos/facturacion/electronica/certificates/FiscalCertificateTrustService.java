package com.posdesktop.pos.facturacion.electronica.certificates;

import com.posdesktop.pos.facturacion.electronica.fiscal.*;
import com.posdesktop.pos.invoicing.infrastructure.signature.*;
import com.posdesktop.pos.modelo.relacional.FiscalTrustCheck;
import com.posdesktop.pos.repositorio.relacional.*;
import org.springframework.stereotype.Service;
import java.net.URI;
import java.security.cert.X509Certificate;
import java.time.*;
import java.util.*;

/** No network IO runs inside a database transaction. Each check records its evidence and policy version. */
@Service
public class FiscalCertificateTrustService {
 private final FiscalTrustSettingsService settings;private final RevocationGateway gateway;private final FiscalTrustCheckRepository checks;private final FiscalTrustSettingsRepository policies;private final FiscalJson json;
 private final CertificateTrust verifier=new CertificateTrust();
 public FiscalCertificateTrustService(FiscalTrustSettingsService settings,RevocationGateway gateway,FiscalTrustCheckRepository checks,FiscalTrustSettingsRepository policies,FiscalJson json){this.settings=settings;this.gateway=gateway;this.checks=checks;this.policies=policies;this.json=json;}
 public record Evidence(String method,String uri,String hash,String base64){}
 public record Report(UUID id,boolean passed,String certificateHash,String issuerNit,long policyVersion,Instant checkedAt,Instant validUntil,String authority,List<String> chain,List<String> revocationEvidence,List<String> issues){}
 public record Stored(Report report,List<Evidence> evidence,FiscalTrustSettingsService.Configuration policy){}
 public Report validate(List<X509Certificate> chain,String env,String nit){
  env=FiscalSettingsService.environment(env);var policy=settings.get(env);Instant now=Instant.now(),expiry=now;UUID id=UUID.randomUUID();var evidence=new ArrayList<Evidence>();var hashes=new ArrayList<String>();var pathHashes=new ArrayList<String>();var issues=new ArrayList<String>();String authority="",hash=chain==null||chain.isEmpty()?null:CertificateTrust.hash(chain.getFirst());
  try{
   var c=policy.configuration();if(c==null)throw new IllegalArgumentException("Configura primero las autoridades de confianza y el perfil de identificación en Configuración electrónica.");FiscalTrustSettingsService.validate(c);authority=c.authority();
   var root=CertificateTrust.certificate(Base64.getDecoder().decode(c.rootBase64()));var issuer=CertificateTrust.certificate(Base64.getDecoder().decode(c.issuerBase64()));
   var path=verifier.path(chain,root,issuer,nit,dv(nit),new CertificateTrust.Identity(c.identityOid(),c.identityPrefix(),c.identityFormat()),now);
   expiry=c.accreditationUntil().plusDays(1).atStartOfDay(ZoneId.of("America/Bogota")).toInstant();expiry=minimum(expiry,root.getNotAfter().toInstant());
   long deadline=System.nanoTime()+Duration.ofSeconds(30).toNanos();int total=0;
   for(int i=0;i<path.certificates().size();i++){
    var cert=path.certificates().get(i);var parent=i+1<path.certificates().size()?path.certificates().get(i+1):root;expiry=minimum(expiry,cert.getNotAfter().toInstant());pathHashes.add(CertificateTrust.hash(cert));
    Evidence checked=null;Instant until=null;String last="El certificado no publica un punto CRL u OCSP compatible.";
    for(var url:CertificateTrust.crlUrls(cert)){try{budget(deadline);var bytes=gateway.fetch(URI.create(url),c.revocationHosts(),null);total+=bytes.length;if(total>20_000_000)throw new IllegalArgumentException("La evidencia de revocación supera 20 MB.");until=verifier.crl(cert,parent,bytes,url,now);checked=new Evidence("CRL",url,CertificateTrust.hash(bytes),Base64.getEncoder().encodeToString(bytes));break;}catch(CertificateTrust.Revoked e){throw e;}catch(IllegalArgumentException e){last=e.getMessage();}}
    if(checked==null)for(var url:CertificateTrust.ocspUrls(cert)){try{budget(deadline);var bytes=gateway.fetch(URI.create(url),c.revocationHosts(),verifier.ocspRequest(cert,parent));total+=bytes.length;if(total>20_000_000)throw new IllegalArgumentException("La evidencia de revocación supera 20 MB.");until=verifier.ocsp(cert,parent,bytes,now);checked=new Evidence("OCSP",url,CertificateTrust.hash(bytes),Base64.getEncoder().encodeToString(bytes));break;}catch(CertificateTrust.Revoked e){throw e;}catch(IllegalArgumentException e){last=e.getMessage();}}
    if(checked==null)throw new IllegalArgumentException("No se pudo confirmar la revocación de "+(i==0?"la firma":"un certificado intermedio")+": "+last);expiry=minimum(expiry,until);evidence.add(checked);hashes.add(checked.method()+" "+checked.hash());
   }
   budget(deadline);pathHashes.add(CertificateTrust.hash(root));if(policies.findById(env).orElseThrow().getVersion()!=policy.version())throw new FiscalConflictException("La confianza cambió durante la validación. Repite la consulta.");
  }catch(RuntimeException e){issues.add(Objects.toString(e.getMessage(),"No se pudo validar el certificado."));}
  boolean passed=issues.isEmpty();var report=new Report(id,passed,hash,nit,policy.version(),now,passed?minimum(expiry,now.plusSeconds(300)):null,authority,List.copyOf(pathHashes),List.copyOf(hashes),List.copyOf(issues));
  // Retain the exact public chain and signed status responses; never retain the private key or password.
  if(chain!=null)for(var c:chain)try{evidence.add(new Evidence("CERTIFICATE","",CertificateTrust.hash(c),Base64.getEncoder().encodeToString(c.getEncoded())));}catch(Exception ignored){}
  checks.saveAndFlush(new FiscalTrustCheck(id,env,hash,nit,policy.version(),now,report.validUntil(),passed,json.write(new Stored(report,evidence,policy.configuration()))));return report;
 }
 public Report require(List<X509Certificate> chain,String env,String nit){var report=validate(chain,env,nit);if(!report.passed())throw new IllegalArgumentException(String.join(" ",report.issues()));return report;}
 public Report report(UUID id){return json.read(checks.findById(id).orElseThrow(()->new IllegalArgumentException("No existe la validación del certificado.")).getReport(),Stored.class).report();}
 public boolean current(UUID id,String env,String nit,String hash){if(id==null)return false;return checks.findById(id).map(row->{var report=json.read(row.getReport(),Stored.class).report();return env.equals(row.getEnvironment())&&report.passed()&&Objects.equals(nit,report.issuerNit())&&Objects.equals(hash,report.certificateHash())&&report.validUntil()!=null&&report.validUntil().isAfter(Instant.now())&&policies.findById(env).map(p->p.getVersion()==report.policyVersion()).orElse(false);}).orElse(false);}
 public static List<X509Certificate> xmlChain(String xml){try{var doc=com.posdesktop.pos.invoicing.infrastructure.xml.DianInvoiceDraftGenerator.parse(xml);var signatures=doc.getElementsByTagNameNS(javax.xml.crypto.dsig.XMLSignature.XMLNS,"Signature");if(signatures.getLength()!=1)throw new IllegalArgumentException();var values=((org.w3c.dom.Element)signatures.item(0)).getElementsByTagNameNS(javax.xml.crypto.dsig.XMLSignature.XMLNS,"X509Certificate");var result=new ArrayList<X509Certificate>();if(values.getLength()>8)throw new IllegalArgumentException();for(int i=0;i<values.getLength();i++)result.add(CertificateTrust.certificate(Base64.getMimeDecoder().decode(values.item(i).getTextContent())));return result;}catch(Exception e){throw new IllegalArgumentException("No se pudo leer la cadena del XML firmado.");}}
 private static Instant minimum(Instant a,Instant b){return a.isBefore(b)?a:b;}
 private static void budget(long deadline){if(System.nanoTime()>deadline)throw new IllegalArgumentException("La validación superó 30 segundos. Reintenta cuando el servicio de la CA esté disponible.");}
 public static String dv(String nit){return com.posdesktop.pos.invoicing.domain.dian.NitCheckDigit.calculate(nit);}
}
