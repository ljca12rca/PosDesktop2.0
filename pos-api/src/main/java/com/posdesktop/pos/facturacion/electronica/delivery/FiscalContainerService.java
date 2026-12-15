package com.posdesktop.pos.facturacion.electronica.delivery;
import com.posdesktop.pos.facturacion.electronica.fiscal.*;
import com.posdesktop.pos.invoicing.infrastructure.signature.*;
import com.posdesktop.pos.invoicing.infrastructure.xml.*;
import com.posdesktop.pos.repositorio.relacional.DianSettingsRepository;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class FiscalContainerService {
 private final DianSettingsRepository settings;private final FiscalSecretVault vault;
 private final FiscalDeliverySettingsService delivery;
 public FiscalContainerService(DianSettingsRepository settings,FiscalSecretVault vault,FiscalDeliverySettingsService delivery){this.settings=settings;this.vault=vault;this.delivery=delivery;}
 private com.posdesktop.pos.facturacion.electronica.certificates.FiscalCertificateTrustService trust;
 @org.springframework.beans.factory.annotation.Autowired public void certificatePolicy(com.posdesktop.pos.facturacion.electronica.certificates.FiscalCertificateTrustService trust){this.trust=trust;}
 public String createContingency(String document){return create(document,null);}
 public String create(String document,String response){String environment="1".equals(com.posdesktop.pos.invoicing.infrastructure.transport.DianDocumentIdentity.read(document).environment())?"PRODUCCION":"PRUEBAS";var secrets=vault.decrypt(settings.findById(environment).orElseThrow().getSecretosCifrados(),environment);if(secrets.certificateBase64()==null||secrets.certificatePassword()==null)throw new IllegalArgumentException("Carga el certificado local para firmar el contenedor de prueba.");byte[] bytes=Base64.getDecoder().decode(secrets.certificateBase64());char[] password=secrets.certificatePassword().toCharArray();try{var now=Instant.now();var key=Pkcs12SigningKey.load(bytes,password,now);
 if("PRODUCCION".equals(environment)&&trust!=null)trust.require(key.chain(),environment,com.posdesktop.pos.invoicing.infrastructure.transport.DianDocumentIdentity.read(document).issuerNit());var generator=new DianAttachedDocumentGenerator();String container=response==null?generator.generateContingency(document,UUID.randomUUID(),now):"PRODUCCION".equals(environment)?generator.generateOfficial(document,response,UUID.randomUUID(),now,delivery.get().configuration().responseCertificateFingerprints()):generator.generate(document,response,UUID.randomUUID(),now);var signed=new DianXadesSignature().sign(container,key,now);var validation=OfflineUblValidator.dian19Container().validate(signed);if(!validation.structurallyValid())throw new IllegalArgumentException("El contenedor no supero la validacion XSD local.");return signed;}finally{Arrays.fill(bytes,(byte)0);Arrays.fill(password,'\0');}}
}
