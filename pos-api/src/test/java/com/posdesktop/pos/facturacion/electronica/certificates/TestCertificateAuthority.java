package com.posdesktop.pos.facturacion.electronica.certificates;
import java.security.*;
import java.security.cert.X509Certificate;
import java.math.BigInteger;
import java.time.*;
import java.util.*;
import java.io.*;
import org.bouncycastle.asn1.x500.*;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.asn1.x509.*;
import org.bouncycastle.cert.*;
import org.bouncycastle.cert.jcajce.*;
import org.bouncycastle.cert.ocsp.*;
import org.bouncycastle.cert.ocsp.jcajce.JcaBasicOCSPRespBuilder;
import org.bouncycastle.operator.jcajce.*;
/** Fictitious CA used only inside tests. Never installed in the application's trust settings. */
final class TestCertificateAuthority {
 static final String NIT="860324218",CRL="https://crl.example.invalid/list.crl",OCSP="https://ocsp.example.invalid/status";
 static final Instant NOW=Instant.now();
 final KeyPair rootKey=key(),issuerKey=key(),leafKey=key();
 final X509Certificate root=certificate(rootKey,"ROOT FICTICIA",null,null,true,null,NOW.minusSeconds(86400),NOW.plusSeconds(365*86400L));
 final X509Certificate issuer=certificate(issuerKey,"CA FICTICIA",root,rootKey,true,null,NOW.minusSeconds(86400),NOW.plusSeconds(300*86400L));
 final X509Certificate leaf=leaf(NIT,NOW.minusSeconds(86400),NOW.plusSeconds(90*86400L));
 static KeyPair key(){try{var g=KeyPairGenerator.getInstance("RSA");g.initialize(2048);return g.generateKeyPair();}catch(Exception e){throw new IllegalStateException(e);}}
 X509Certificate leaf(String nit,Instant start,Instant end){return certificate(leafKey,"FIRMA FICTICIA",issuer,issuerKey,false,nit,start,end);}
 static X509Certificate certificate(KeyPair pair,String common,X509Certificate ca,KeyPair caKey,boolean authority,String nit,Instant start,Instant end){try{
  var n=new X500NameBuilder(BCStyle.INSTANCE).addRDN(BCStyle.C,"CO").addRDN(BCStyle.O,"SOLO PRUEBAS POSDesktop").addRDN(BCStyle.CN,common);if(nit!=null)n.addRDN(BCStyle.SERIALNUMBER,nit);var subject=n.build();var issuer=ca==null?subject:X500Name.getInstance(ca.getSubjectX500Principal().getEncoded());
  var builder=new JcaX509v3CertificateBuilder(issuer,new BigInteger(120,new SecureRandom()),Date.from(start),Date.from(end),subject,pair.getPublic());builder.addExtension(Extension.basicConstraints,true,new BasicConstraints(authority));builder.addExtension(Extension.keyUsage,true,new KeyUsage(authority?KeyUsage.keyCertSign|KeyUsage.cRLSign:KeyUsage.digitalSignature|KeyUsage.nonRepudiation));
  if(ca!=null){var point=new DistributionPoint(new DistributionPointName(new GeneralNames(new GeneralName(GeneralName.uniformResourceIdentifier,CRL))),null,null);builder.addExtension(Extension.cRLDistributionPoints,false,new CRLDistPoint(new DistributionPoint[]{point}));builder.addExtension(Extension.authorityInfoAccess,false,new AuthorityInformationAccess(new AccessDescription(AccessDescription.id_ad_ocsp,new GeneralName(GeneralName.uniformResourceIdentifier,OCSP))));}
  return new JcaX509CertificateConverter().getCertificate(builder.build(new JcaContentSignerBuilder("SHA256withRSA").build(caKey==null?pair.getPrivate():caKey.getPrivate())));
 }catch(Exception e){throw new IllegalStateException(e);}}
 byte[] crl(X509Certificate ca,KeyPair key,X509Certificate revoked,Instant thisUpdate,Instant nextUpdate){try{var b=new X509v2CRLBuilder(X500Name.getInstance(ca.getSubjectX500Principal().getEncoded()),Date.from(thisUpdate));b.setNextUpdate(Date.from(nextUpdate));if(revoked!=null)b.addCRLEntry(revoked.getSerialNumber(),Date.from(NOW.minusSeconds(60)),CRLReason.keyCompromise);return b.build(new JcaContentSignerBuilder("SHA256withRSA").build(key.getPrivate())).getEncoded();}catch(Exception e){throw new IllegalStateException(e);}}
 byte[] goodCrl(X509Certificate ca){return crl(ca,ca.equals(root)?rootKey:issuerKey,null,NOW.minusSeconds(60),NOW.plusSeconds(3600));}
 byte[] ocsp(CertificateStatus status,Instant thisUpdate,Instant nextUpdate,X509Certificate responseIssuer,KeyPair responseKey){try{
  var digest=new JcaDigestCalculatorProviderBuilder().build().get(CertificateID.HASH_SHA1);var b=new JcaBasicOCSPRespBuilder(responseIssuer.getPublicKey(),digest);var id=new CertificateID(digest,new JcaX509CertificateHolder(issuer),leaf.getSerialNumber());b.addResponse(id,status,Date.from(thisUpdate),nextUpdate==null?null:Date.from(nextUpdate),null);var basic=b.build(new JcaContentSignerBuilder("SHA256withRSA").build(responseKey.getPrivate()),new X509CertificateHolder[]{new JcaX509CertificateHolder(responseIssuer)},Date.from(NOW));return new OCSPRespBuilder().build(OCSPRespBuilder.SUCCESSFUL,basic).getEncoded();
 }catch(Exception e){throw new IllegalStateException(e);}}
 byte[] p12(){try{var ks=KeyStore.getInstance("PKCS12");ks.load(null,null);ks.setKeyEntry("test",leafKey.getPrivate(),"only-test".toCharArray(),new java.security.cert.Certificate[]{leaf,issuer,root});var out=new ByteArrayOutputStream();ks.store(out,"only-test".toCharArray());return out.toByteArray();}catch(Exception e){throw new IllegalStateException(e);}}
}
