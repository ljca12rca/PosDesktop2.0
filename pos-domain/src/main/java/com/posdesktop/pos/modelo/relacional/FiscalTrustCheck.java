package com.posdesktop.pos.modelo.relacional;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
@Entity @Table(name="fiscal_certificado_validaciones")
public class FiscalTrustCheck {
 @Id private UUID id;
 @Column(name="ambiente",nullable=false,length=20) private String environment;
 @Column(name="certificado_huella",length=64) private String certificateHash;
 @Column(name="emisor_nit",nullable=false,length=15) private String issuerNit;
 @Column(name="configuracion_version",nullable=false) private long policyVersion;
 @Column(name="verificado_en",nullable=false) private Instant checkedAt;
 @Column(name="vigente_hasta") private Instant validUntil;
 @Column(name="aprobado",nullable=false) private boolean passed;
 @Column(name="informe_json",nullable=false,columnDefinition="text") private String report;
 protected FiscalTrustCheck(){}
 public FiscalTrustCheck(UUID id,String env,String hash,String nit,long version,Instant at,Instant until,boolean passed,String report){this.id=id;environment=env;certificateHash=hash;issuerNit=nit;policyVersion=version;checkedAt=at;validUntil=until;this.passed=passed;this.report=report;}
 public UUID getId(){return id;}public String getEnvironment(){return environment;}public String getReport(){return report;}public boolean isPassed(){return passed;}public String getCertificateHash(){return certificateHash;}public long getPolicyVersion(){return policyVersion;}public Instant getValidUntil(){return validUntil;}
}
