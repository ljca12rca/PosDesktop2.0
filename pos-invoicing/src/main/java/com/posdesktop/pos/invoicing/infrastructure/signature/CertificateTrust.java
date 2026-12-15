package com.posdesktop.pos.invoicing.infrastructure.signature;

import java.io.ByteArrayInputStream;
import java.security.*;
import java.security.cert.*;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.*;
import org.bouncycastle.asn1.*;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.*;
import org.bouncycastle.cert.*;
import org.bouncycastle.cert.jcajce.JcaX509CertificateHolder;
import org.bouncycastle.cert.ocsp.*;
import org.bouncycastle.operator.jcajce.*;

/** Offline PKIX and identity verification. Network and accreditation approval belong to the application. */
public final class CertificateTrust {
 public static final String VERIFIED="ONAC_CHAIN_AND_REVOCATION_VALIDATED";
 public record Identity(String oid,String prefix,String format){}
 public record Path(List<X509Certificate> certificates,X509Certificate root){public Path{certificates=List.copyOf(certificates);}}
 public static X509Certificate certificate(byte[] der){try{return (X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der));}catch(Exception e){throw invalid("El certificado CA no es X.509 legible.");}}
 public static String hash(X509Certificate cert){try{return hash(cert.getEncoded());}catch(Exception e){throw invalid("No se pudo leer la huella del certificado.");}}
 public static String hash(byte[] bytes){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(Exception e){throw new IllegalStateException(e);}}
 public Path path(List<X509Certificate> chain,X509Certificate root,X509Certificate approvedIssuer,String nit,String dv,Identity identity,Instant now){try{
  if(chain==null||chain.isEmpty()||chain.size()>8)throw invalid("La cadena del certificado está vacía o excede ocho certificados.");
  var leaf=chain.getFirst();root.checkValidity(Date.from(now));approvedIssuer.checkValidity(Date.from(now));leaf.checkValidity(Date.from(now));
  if(root.getBasicConstraints()<0||approvedIssuer.getBasicConstraints()<0||leaf.getBasicConstraints()>=0)throw invalid("Se requiere una raíz CA, una CA emisora y un certificado final de firma.");
  root.verify(root.getPublicKey());if(!root.getIssuerX500Principal().equals(root.getSubjectX500Principal()))throw invalid("La raíz de confianza debe ser autofirmada.");
  if(!(leaf.getPublicKey() instanceof RSAPublicKey key)||key.getModulus().bitLength()<2048)throw invalid("El certificado de firma requiere RSA de al menos 2048 bits.");
  boolean[] usage=leaf.getKeyUsage();if(usage==null||!usage[0]&&(usage.length<2||!usage[1]))throw invalid("El certificado no autoriza firma digital ni compromiso de contenido.");
  identity(leaf,nit,dv,identity);
  if(!leaf.getIssuerX500Principal().equals(approvedIssuer.getSubjectX500Principal()))throw invalid("La CA emisora no coincide con la entidad aprobada.");leaf.verify(approvedIssuer.getPublicKey());
  var selector=new X509CertSelector();selector.setCertificate(leaf);var params=new PKIXBuilderParameters(Set.of(new TrustAnchor(root,null)),selector);params.setDate(Date.from(now));params.setRevocationEnabled(false);params.setMaxPathLength(6);
  var candidates=new ArrayList<>(chain);candidates.add(approvedIssuer);candidates.add(root);params.addCertStore(CertStore.getInstance("Collection",new CollectionCertStoreParameters(candidates)));
  var result=(PKIXCertPathBuilderResult)CertPathBuilder.getInstance("PKIX").build(params);var path=new ArrayList<X509Certificate>();for(var c:result.getCertPath().getCertificates())path.add((X509Certificate)c);
  if(path.isEmpty()||!hash(path.size()>1?path.get(1):root).equals(hash(approvedIssuer)))throw invalid("La cadena no pasa por la CA emisora aprobada.");
  for(var c:path){c.checkValidity(Date.from(now));if(c.getSigAlgName().toUpperCase(Locale.ROOT).matches(".*(MD2|MD5|SHA1).*"))throw invalid("La cadena usa un algoritmo de firma obsoleto.");}
  return new Path(path,root);
 }catch(IllegalArgumentException e){throw e;}catch(Exception e){throw invalid("No se pudo validar la cadena PKIX: revisa vigencia, raíz, CA emisora e intermedios.");}}
 public static void identity(X509Certificate cert,String nit,String dv,Identity policy){try{
  if(policy==null||nit==null||!nit.matches("[0-9]{1,15}")||!Set.of("PLAIN","HYPHEN_DV","COMPACT_DV").contains(policy.format()))throw invalid("Configura el perfil de identificación de la certificadora.");
  var name=X500Name.getInstance(cert.getSubjectX500Principal().getEncoded());var values=name.getRDNs(new ASN1ObjectIdentifier(policy.oid()));
  String expected=Objects.toString(policy.prefix(),"")+nit+switch(policy.format()){case "HYPHEN_DV"->"-"+dv;case "COMPACT_DV"->dv;default->"";};
  if(values.length!=1||values[0].getTypesAndValues().length!=1||!(values[0].getFirst().getValue() instanceof ASN1String text)||!expected.equals(text.getString().trim()))throw invalid("El NIT del certificado no corresponde al emisor configurado. Revisa también el perfil OID/DV de la certificadora.");
 }catch(IllegalArgumentException e){throw e;}catch(Exception e){throw invalid("No se pudo identificar al titular del certificado.");}}
 public static List<String> crlUrls(X509Certificate cert){try{byte[] value=cert.getExtensionValue("2.5.29.31");if(value==null)return List.of();var points=CRLDistPoint.getInstance(ASN1OctetString.getInstance(value).getOctets());var result=new ArrayList<String>();for(var point:points.getDistributionPoints())if(point.getReasons()==null&&point.getCRLIssuer()==null&&point.getDistributionPoint()!=null&&point.getDistributionPoint().getType()==DistributionPointName.FULL_NAME)for(var n:GeneralNames.getInstance(point.getDistributionPoint().getName()).getNames())if(n.getTagNo()==GeneralName.uniformResourceIdentifier)result.add(ASN1IA5String.getInstance(n.getName()).getString());return result.stream().distinct().limit(3).toList();}catch(Exception e){throw invalid("Los puntos de distribución CRL no son válidos.");}}
 public static List<String> ocspUrls(X509Certificate cert){try{byte[] value=cert.getExtensionValue("1.3.6.1.5.5.7.1.1");if(value==null)return List.of();var result=new ArrayList<String>();for(var d:AuthorityInformationAccess.getInstance(ASN1OctetString.getInstance(value).getOctets()).getAccessDescriptions())if(d.getAccessMethod().equals(AccessDescription.id_ad_ocsp)&&d.getAccessLocation().getTagNo()==GeneralName.uniformResourceIdentifier)result.add(ASN1IA5String.getInstance(d.getAccessLocation().getName()).getString());return result.stream().distinct().limit(2).toList();}catch(Exception e){throw invalid("La dirección OCSP del certificado no es válida.");}}
 public Instant crl(X509Certificate cert,X509Certificate issuer,byte[] bytes,String url,Instant now){try{
  var crl=(X509CRL)CertificateFactory.getInstance("X.509").generateCRL(new ByteArrayInputStream(bytes));
  if(!cert.getIssuerX500Principal().equals(crl.getIssuerX500Principal())||!issuer.getSubjectX500Principal().equals(crl.getIssuerX500Principal()))throw invalid("La CRL pertenece a otra CA.");crl.verify(issuer.getPublicKey());
  var usage=issuer.getKeyUsage();if(usage==null||usage.length<7||!usage[6])throw invalid("La CA no tiene uso cRLSign.");
  if(crl.getSigAlgName().toUpperCase(Locale.ROOT).matches(".*(MD2|MD5|SHA1).*"))throw invalid("La CRL usa un algoritmo obsoleto.");
  if(crl.getThisUpdate()==null||crl.getThisUpdate().toInstant().isAfter(now)||crl.getNextUpdate()==null||!crl.getNextUpdate().toInstant().isAfter(now))throw invalid("La CRL no está vigente. No se permite omitir la revocación.");
  if(crl.getExtensionValue("2.5.29.27")!=null)throw invalid("Una delta CRL requiere su base; usa OCSP o una CRL completa.");
  if(crl.getCriticalExtensionOIDs()!=null&&!Set.of("2.5.29.28").containsAll(crl.getCriticalExtensionOIDs()))throw invalid("La CRL contiene una extensión crítica no soportada.");
  byte[] idp=crl.getExtensionValue("2.5.29.28");if(idp!=null){var scope=IssuingDistributionPoint.getInstance(ASN1OctetString.getInstance(idp).getOctets());if(scope.isIndirectCRL()||scope.getOnlySomeReasons()!=null||scope.onlyContainsAttributeCerts()||scope.onlyContainsCACerts()&&cert.getBasicConstraints()<0||scope.onlyContainsUserCerts()&&cert.getBasicConstraints()>=0)throw invalid("El alcance de la CRL no cubre este certificado.");if(scope.getDistributionPoint()!=null){if(scope.getDistributionPoint().getType()!=DistributionPointName.FULL_NAME)throw invalid("CRL de alcance relativo no soportada.");boolean matches=false;for(var n:GeneralNames.getInstance(scope.getDistributionPoint().getName()).getNames())if(n.getTagNo()==GeneralName.uniformResourceIdentifier&&url.equals(ASN1IA5String.getInstance(n.getName()).getString()))matches=true;if(!matches)throw invalid("El alcance de la CRL no coincide con su punto de distribución.");}}
  if(!crlUrls(cert).contains(url))throw invalid("La CRL no proviene de un punto declarado en el certificado.");
  var revoked=crl.getRevokedCertificate(cert);if(revoked!=null)throw new Revoked("El certificado está revocado. No se permite firmar ni enviar.");return crl.getNextUpdate().toInstant();
 }catch(IllegalArgumentException e){throw e;}catch(Exception e){throw invalid("La CRL no superó su verificación criptográfica.");}}
 public byte[] ocspRequest(X509Certificate cert,X509Certificate issuer){try{var digest=new JcaDigestCalculatorProviderBuilder().build().get(CertificateID.HASH_SHA1);return new OCSPReqBuilder().addRequest(new CertificateID(digest,new JcaX509CertificateHolder(issuer),cert.getSerialNumber())).build().getEncoded();}catch(Exception e){throw invalid("No se pudo construir la consulta OCSP.");}}
 public Instant ocsp(X509Certificate cert,X509Certificate issuer,byte[] bytes,Instant now){try{
  var outer=new OCSPResp(bytes);if(outer.getStatus()!=OCSPResp.SUCCESSFUL||!(outer.getResponseObject() instanceof BasicOCSPResp response))throw invalid("OCSP no confirmó un estado verificable.");
  if(response.getProducedAt()==null||response.getProducedAt().toInstant().isAfter(now.plusSeconds(60)))throw invalid("La respuesta OCSP tiene fecha futura.");
  if(!response.getCriticalExtensionOIDs().isEmpty())throw invalid("OCSP contiene extensiones críticas no soportadas.");
  X509Certificate signer=null;var digestProvider=new JcaDigestCalculatorProviderBuilder().build();var issuerHolder=new JcaX509CertificateHolder(issuer);var candidates=new ArrayList<X509CertificateHolder>();candidates.add(issuerHolder);candidates.addAll(Arrays.asList(response.getCerts()));
  for(var candidate:candidates){var byName=new RespID(candidate.getSubject());var byKey=new RespID(candidate.getSubjectPublicKeyInfo(),digestProvider.get(CertificateID.HASH_SHA1));if(!response.getResponderId().equals(byName)&&!response.getResponderId().equals(byKey))continue;
   var c=certificate(candidate.getEncoded());c.checkValidity(Date.from(now));if(!hash(c).equals(hash(issuer))){if(!c.getIssuerX500Principal().equals(issuer.getSubjectX500Principal())||c.getBasicConstraints()>=0||c.hasUnsupportedCriticalExtension())continue;c.verify(issuer.getPublicKey());var ku=c.getKeyUsage();if(ku==null||!ku[0]||c.getExtendedKeyUsage()==null||!c.getExtendedKeyUsage().contains("1.3.6.1.5.5.7.3.9")||c.getExtensionValue("1.3.6.1.5.5.7.48.1.5")==null)continue;}
   if(response.isSignatureValid(new JcaContentVerifierProviderBuilder().build(c.getPublicKey()))){signer=c;break;}}
  if(signer==null)throw invalid("OCSP no está firmado por la CA o un respondedor autorizado con no-check.");
  String alg=response.getSignatureAlgOID().getId();if(!Set.of("1.2.840.113549.1.1.11","1.2.840.113549.1.1.12","1.2.840.113549.1.1.13","1.2.840.10045.4.3.2","1.2.840.10045.4.3.3","1.2.840.10045.4.3.4").contains(alg))throw invalid("Algoritmo de firma OCSP no admitido.");
  SingleResp found=null;for(var r:response.getResponses())if(r.getCertID().getSerialNumber().equals(cert.getSerialNumber())&&r.getCertID().matchesIssuer(issuerHolder,digestProvider)){if(found!=null)throw invalid("OCSP devolvió resultados ambiguos.");found=r;}
  if(found==null||!found.getCriticalExtensionOIDs().isEmpty())throw invalid("OCSP no corresponde al certificado consultado.");
  if(found.getThisUpdate().toInstant().isAfter(now.plusSeconds(60))||found.getThisUpdate().toInstant().isBefore(now.minusSeconds(86400)))throw invalid("La respuesta OCSP está vencida o es futura.");
  if(response.getProducedAt().toInstant().isBefore(found.getThisUpdate().toInstant().minusSeconds(60)))throw invalid("Las fechas de producción y estado OCSP son inconsistentes.");
  Instant expiry=found.getNextUpdate()==null?found.getThisUpdate().toInstant().plusSeconds(3600):found.getNextUpdate().toInstant();if(!expiry.isAfter(now))throw invalid("La respuesta OCSP está vencida.");
  if(found.getCertStatus() instanceof RevokedStatus)throw new Revoked("OCSP confirmó que el certificado está revocado.");if(found.getCertStatus()!=CertificateStatus.GOOD)throw invalid("OCSP devolvió estado desconocido.");return expiry;
 }catch(IllegalArgumentException e){throw e;}catch(Exception e){throw invalid("La respuesta OCSP no superó su validación.");}}
 public static class Revoked extends IllegalArgumentException{public Revoked(String message){super(message);}}
 private static IllegalArgumentException invalid(String message){return new IllegalArgumentException(message);}
}
